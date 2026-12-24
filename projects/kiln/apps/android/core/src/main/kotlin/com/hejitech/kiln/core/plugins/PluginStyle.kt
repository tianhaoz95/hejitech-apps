package com.hejitech.kiln.core.plugins

/**
 * Plugins are part of Origami (decision #45): their colours come from the kit's variables, which
 * follow the OS theme live. This finds what would break that, in a plugin's CSS only (.css files,
 * <style> blocks, style="" attributes): hard-coded colours and prefers-color-scheme. SVG fills and
 * scripts are left alone (a canvas reads kiln.color()).
 */
object PluginStyle {
    private val styleBlock = Regex("<style[^>]*>([\\s\\S]*?)</style>", RegexOption.IGNORE_CASE)
    private val styleAttr = Regex("\\sstyle\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
    private val comment = Regex("/\\*[\\s\\S]*?\\*/")
    private val colour = Regex("(#[0-9a-fA-F]{3,8})(?![0-9a-zA-Z_-])|\\b(rgba?|hsla?|hwb|lab|lch|oklch|oklab)\\s*\\(", RegexOption.IGNORE_CASE)
    private val scheme = Regex("prefers-color-scheme", RegexOption.IGNORE_CASE)

    /** [files]: relative path → text. Returns one line per problem (empty = fine). */
    fun check(files: Map<String, String>): List<String> {
        val problems = mutableListOf<String>()
        for ((path, text) in files.toSortedMap()) {
            val css: List<String> = when (path.substringAfterLast('.').lowercase()) {
                "css" -> listOf(text)
                "html", "htm" -> styleBlock.findAll(text).map { it.groupValues[1] }.toList() +
                    styleAttr.findAll(text).map { it.groupValues[2].ifEmpty { it.groupValues[3] } }.toList()
                else -> continue
            }
            val found = linkedSetOf<String>()
            var usesScheme = false
            css.forEach { block ->
                val c = comment.replace(block, "")
                colour.findAll(c).forEach { found += it.groupValues[1].ifEmpty { it.groupValues[2] + "()" } }
                if (scheme.containsMatchIn(c)) usesScheme = true
            }
            if (found.isNotEmpty()) problems += "$path: hard-coded colour ${found.take(4).joinToString(", ")}: use the kit's var(--o-…) instead (see AGENTS.md, Design)"
            if (usesScheme) problems += "$path: prefers-color-scheme: Origami sets the theme itself; use var(--o-…), which follows it"
        }
        return problems
    }
}
