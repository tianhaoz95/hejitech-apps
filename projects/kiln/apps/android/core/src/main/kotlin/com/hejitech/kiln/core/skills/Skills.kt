package com.hejitech.kiln.core.skills

import java.io.File

/** A skill dsh can load (`<root>/<name>/SKILL.md`), as Settings → Skills lists it. */
data class Skill(val name: String, val description: String, val dir: File)

/**
 * The skills in dsh's folders on the phone. dsh reads them itself (its skill tools); Origami only
 * lists them and lets the person remove one. Each SKILL.md starts with YAML front matter holding
 * at least `name` and `description`.
 */
object Skills {
    fun list(roots: List<File>): List<Skill> = roots.flatMap { root ->
        (root.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: emptyArray()).mapNotNull { dir ->
            val md = File(dir, "SKILL.md").takeIf { it.isFile } ?: return@mapNotNull null
            val meta = frontMatter(runCatching { md.readText() }.getOrDefault(""))
            Skill(meta["name"] ?: dir.name, meta["description"].orEmpty(), dir)
        }
    }.distinctBy { it.name }.sortedBy { it.name.lowercase() }

    /** The simple `key: value` lines of a front matter block (quotes and folded `>` values handled). */
    fun frontMatter(text: String): Map<String, String> {
        val lines = text.lines()
        if (lines.firstOrNull()?.trim() != "---") return emptyMap()
        val out = linkedMapOf<String, String>()
        var key: String? = null
        for (line in lines.drop(1)) {
            if (line.trim() == "---") break
            val m = Regex("^([A-Za-z0-9_-]+):\\s*(.*)$").matchEntire(line)
            if (m != null) {
                key = m.groupValues[1]
                val v = m.groupValues[2].trim()
                out[key] = if (v == ">" || v == "|" || v == ">-" || v == "|-") "" else v.removeSurrounding("\"").removeSurrounding("'")
            } else if (key != null && line.startsWith(" ")) {
                out[key] = (out[key].orEmpty() + " " + line.trim()).trim()
            }
        }
        return out
    }
}
