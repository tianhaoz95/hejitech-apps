package com.hejitech.kiln.broker

import com.hejitech.kiln.core.acp.KilnJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

@Serializable
data class AuditEntry(
    val at: Long,
    /** "agent" or "plugin:<id>@v<n>". */
    val caller: String,
    val action: String,
    val grant: String,
    /** allowed | asked-allowed | asked-denied | denied | failed */
    val outcome: String,
    val summary: String,
)

/**
 * Every broker call, kept on the phone (the newest 2,000). The Activity tab shows it, and the
 * system strip at the top of the screen shows medium- and high-risk use from the last seconds.
 */
class Audit(private val file: File) {
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    private fun load(): List<AuditEntry> = runCatching {
        KilnJson.decodeFromString(ListSerializer(AuditEntry.serializer()), file.readText())
    }.getOrDefault(emptyList())

    @Synchronized
    fun record(e: AuditEntry) {
        val next = (listOf(e) + _entries.value).take(2000)
        _entries.value = next
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(KilnJson.encodeToString(ListSerializer(AuditEntry.serializer()), next))
            tmp.renameTo(file)
        }
    }
}
