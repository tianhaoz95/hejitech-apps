package com.hejitech.kiln.core.plugins

import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.caps.Manifests
import com.hejitech.kiln.core.caps.PluginManifest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

/** One installed version of a plugin: an immutable copy of its files. */
@Serializable
data class PluginVersion(
    val version: Int,
    val createdAt: Long,
    val manifest: PluginManifest,
    /** Grants the person approved for this version; empty until approved. */
    val approved: List<String> = emptyList(),
    val testReport: String = "",
)

@Serializable
data class PluginState(
    val id: String,
    val current: Int? = null,
    val versions: List<PluginVersion> = emptyList(),
) {
    val currentVersion get() = versions.firstOrNull { it.version == current }
}

class PluginException(message: String) : Exception(message)

/**
 * The plugin store. The agent writes a plugin's source with its file tools in
 * `<workspace>/plugins/<id>/` (kiln.json + files); [snapshot] validates it and copies it into an
 * immutable version `<root>/<id>/v<N>/`; [approve] makes a tested, approved version the current one.
 * Old versions stay for [rollback]. Running code is only ever an approved snapshot, never the
 * workspace copy the agent can still change.
 */
class PluginStore(private val root: File, private val now: () -> Long = System::currentTimeMillis) {
    private val maxFiles = 200
    private val maxBytes = 8L * 1024 * 1024

    init { root.mkdirs() }

    private val _changes = MutableStateFlow(0)
    /** Bumps on every install, approval, rollback, removal and glance: Home redraws from it. */
    val changes: StateFlow<Int> = _changes.asStateFlow()
    private fun changed() { _changes.value += 1 }

    /** The plugin's glance for Home (see [Glance]), kept across restarts; null when it has none. */
    fun glance(id: String): Glance? {
        if (!Manifests.ID.matches(id)) return null
        val f = File(root, "$id/glance.json")
        return if (f.isFile) runCatching { KilnJson.decodeFromString<Glance>(f.readText()) }.getOrNull() else null
    }

    fun setGlance(id: String, g: Glance?) {
        if (state(id) == null) throw PluginException("no plugin named $id")
        val f = File(root, "$id/glance.json")
        if (g == null) f.delete() else File(root, "$id/glance.json.tmp").apply { writeText(KilnJson.encodeToString(g)) }.renameTo(f)
        changed()
    }

    fun list(): List<PluginState> = root.listFiles { f -> f.isDirectory }.orEmpty()
        .mapNotNull { state(it.name) }
        .sortedBy { it.currentVersion?.manifest?.name ?: it.id }

    fun state(id: String): PluginState? {
        if (!Manifests.ID.matches(id)) return null
        val f = File(root, "$id/state.json")
        if (!f.exists()) return null
        return runCatching { KilnJson.decodeFromString<PluginState>(f.readText()) }.getOrNull()
    }

    private fun save(s: PluginState) {
        val dir = File(root, s.id).apply { mkdirs() }
        val tmp = File(dir, "state.json.tmp")
        tmp.writeText(KilnJson.encodeToString(s))
        if (!tmp.renameTo(File(dir, "state.json"))) throw PluginException("could not save ${s.id}")
    }

    fun versionDir(id: String, version: Int) = File(root, "$id/v$version")

    /** Validates `<source>` (a folder with kiln.json) and stores it as the next version, unapproved. */
    fun snapshot(source: File): PluginVersion {
        val manifestFile = File(source, "kiln.json")
        if (!manifestFile.isFile) throw PluginException("${source.name}/kiln.json is missing")
        val files = source.walkTopDown().filter { it.isFile }.toList()
        if (files.size > maxFiles) throw PluginException("a plugin may have at most $maxFiles files")
        if (files.sumOf { it.length() } > maxBytes) throw PluginException("a plugin may be at most 8 MB")
        val rel = files.map { it.relativeTo(source).invariantSeparatorsPath }.toSet()
        val check = Manifests.parse(manifestFile.readText(), rel)
        if (!check.ok) throw PluginException("kiln.json: " + check.problems.joinToString("; "))
        val m = check.manifest!!
        if (m.id != source.name) throw PluginException("kiln.json id \"${m.id}\" must match the folder name \"${source.name}\"")
        val old = state(m.id) ?: PluginState(m.id)
        val n = (old.versions.maxOfOrNull { it.version } ?: 0) + 1
        val dest = versionDir(m.id, n)
        dest.deleteRecursively()
        files.forEach { f ->
            val r = f.relativeTo(source)
            File(dest, r.path).apply { parentFile.mkdirs() }.let { f.copyTo(it, overwrite = true) }
        }
        val v = PluginVersion(n, now(), m)
        save(old.copy(versions = old.versions + v))
        return v
    }

    fun recordTest(id: String, version: Int, report: String) = update(id) { s ->
        s.copy(versions = s.versions.map { if (it.version == version) it.copy(testReport = report) else it })
    }

    /** The person approved [grants] for [version]: it becomes the version that runs. */
    fun approve(id: String, version: Int, grants: List<String>): PluginState = update(id) { s ->
        val v = s.versions.firstOrNull { it.version == version } ?: throw PluginException("$id has no version $version")
        if (!v.manifest.capabilities.containsAll(grants)) throw PluginException("grants beyond the manifest")
        s.copy(current = version, versions = s.versions.map { if (it.version == version) it.copy(approved = grants) else it })
    }

    fun rollback(id: String, version: Int): PluginState = update(id) { s ->
        val v = s.versions.firstOrNull { it.version == version } ?: throw PluginException("$id has no version $version")
        if (v.approved.toSet() != v.manifest.capabilities.toSet()) throw PluginException("version $version was never approved")
        s.copy(current = version)
    }

    fun remove(id: String) {
        if (!Manifests.ID.matches(id)) throw PluginException("bad id")
        File(root, id).deleteRecursively()
        changed()
    }

    /** Drops unapproved versions older than the newest one, so failed attempts don't pile up. */
    fun prune(id: String) = update(id) { s ->
        val newest = s.versions.maxOfOrNull { it.version }
        val keep = s.versions.filter { it.version == newest || it.version == s.current || it.approved.isNotEmpty() }
        (s.versions - keep.toSet()).forEach { versionDir(id, it.version).deleteRecursively() }
        s.copy(versions = keep)
    }

    private fun update(id: String, f: (PluginState) -> PluginState): PluginState {
        val s = state(id) ?: throw PluginException("no plugin named $id")
        return f(s).also(::save).also { changed() }
    }
}
