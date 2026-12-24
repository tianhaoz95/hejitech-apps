package com.hejitech.kiln.core.voice

/**
 * A reply as it should sound when read aloud (decision #52): Markdown's marks dropped, links read
 * by their words, code blocks named rather than spelled out, and split into pieces no longer than
 * the speech engine takes at once (Android's limit is 4000 characters), at sentence ends.
 */
object Spoken {
    fun text(markdown: String): String {
        var s = markdown.replace("\r", "")
        s = Regex("```[\\s\\S]*?(```|$)").replace(s) { "\n(code)\n" }
        s = Regex("!\\[([^\\]]*)]\\([^)]*\\)").replace(s) { it.groupValues[1] }
        s = Regex("\\[([^\\]]+)]\\([^)]*\\)").replace(s) { it.groupValues[1] }
        s = Regex("https?://\\S+").replace(s) { "a link" }
        s = Regex("`([^`]*)`").replace(s) { it.groupValues[1] }
        s = s.lines().joinToString("\n") { line ->
            line.replace(Regex("^\\s{0,3}#{1,6}\\s+"), "")
                .replace(Regex("^\\s*>\\s?"), "")
                .replace(Regex("^\\s*([-*+]|\\d+[.)])\\s+(\\[[ xX]]\\s+)?"), "")
                .replace(Regex("^\\s*([-*_]\\s*){3,}$"), "")
                .replace(Regex("^\\s*\\|?\\s*:?-{3,}.*$"), "")
                .replace(Regex("\\s*\\|\\s*"), ", ")
        }
        s = s.replace(Regex("(\\*\\*|__|~~)"), "").replace(Regex("(?<![\\w*])[*_](?=\\S)|(?<=\\S)[*_](?![\\w*])"), "")
        return s.lines().map { it.trim().trim(',').trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun pieces(text: String, max: Int = 3900): List<String> {
        if (text.length <= max) return listOf(text).filter { it.isNotBlank() }
        val out = mutableListOf<String>()
        var rest = text
        while (rest.length > max) {
            val window = rest.substring(0, max)
            val cut = maxOf(window.lastIndexOf(". "), window.lastIndexOf('\n'), window.lastIndexOf("? "), window.lastIndexOf("! "))
                .takeIf { it > max / 2 }?.plus(1) ?: window.lastIndexOf(' ').takeIf { it > 0 } ?: max
            out += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotBlank()) out += rest
        return out
    }
}
