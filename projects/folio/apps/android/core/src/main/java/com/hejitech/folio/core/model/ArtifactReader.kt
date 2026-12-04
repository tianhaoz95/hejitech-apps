package com.hejitech.folio.core.model

/**
 * A watch-friendly structured representation of an artifact's entry file for Reader Mode.
 */
data class ReaderDocument(
    val title: String? = null,
    val blocks: List<ReaderBlock>
)

sealed interface ReaderBlock {
    val id: Int

    data class Heading(override val id: Int, val level: Int, val text: String) : ReaderBlock
    data class Paragraph(override val id: Int, val text: String) : ReaderBlock
    data class ListItem(override val id: Int, val text: String) : ReaderBlock
    data class Quote(override val id: Int, val text: String) : ReaderBlock
    data class Code(override val id: Int, val text: String) : ReaderBlock
    data class Row(override val id: Int, val cells: List<String>) : ReaderBlock
}

/**
 * Converts an artifact's HTML, Markdown, or plain-text entry file into clean Reader Mode blocks
 * suitable for native Wear Compose rendering on Wear OS.
 */
object ArtifactReader {

    fun entryFile(files: List<FileView>): FileView? {
        files.firstOrNull {
            val lower = it.path.lowercase()
            lower == "index.html" || lower == "index.htm"
        }?.let { return it }

        files.firstOrNull {
            val ext = extensionOf(it.path)
            ext == "html" || ext == "htm"
        }?.let { return it }

        files.firstOrNull {
            val lower = it.path.lowercase()
            lower == "readme.md" || lower.endsWith(".md") || lower.endsWith(".markdown")
        }?.let { return it }

        return files.firstOrNull { it.text == true } ?: files.firstOrNull()
    }

    fun parse(content: String, path: String): ReaderDocument {
        val ext = extensionOf(path)
        val lower = content.lowercase()
        if (ext == "html" || ext == "htm" || lower.contains("<html") || lower.contains("<body")) {
            return parseHtml(content)
        }
        if (ext == "md" || ext == "markdown") {
            return parseMarkdown(content)
        }
        return parsePlainText(content)
    }

    fun parseHtml(raw: String): ReaderDocument {
        val title = extractTitle(raw)
        var html = raw.replace(Regex("<!--[\\s\\S]*?-->"), "")
        for (tag in listOf("script", "style", "noscript", "svg", "template", "head")) {
            html = html.replace(Regex("<$tag\\b[^>]*>[\\s\\S]*?</$tag>", RegexOption.IGNORE_CASE), "")
        }
        html = html.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")

        val blockRegex = Regex("<(h[1-6]|p|li|blockquote|pre|tr)\\b[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
        val blocks = mutableListOf<ReaderBlock>()
        var nextId = 0

        for (m in blockRegex.findAll(html)) {
            val tag = m.groupValues[1].lowercase()
            val inner = m.groupValues[2]

            if (tag == "tr") {
                val cells = extractTableCells(inner)
                if (cells.isNotEmpty()) {
                    blocks += ReaderBlock.Row(nextId++, cells)
                }
                continue
            }

            if (tag == "pre") {
                val codeText = decodeEntities(stripAllTags(inner)).trim()
                if (codeText.isNotEmpty()) {
                    blocks += ReaderBlock.Code(nextId++, codeText)
                }
                continue
            }

            val text = cleanInline(inner)
            if (text.isEmpty()) continue

            when {
                tag.startsWith("h") -> {
                    val level = tag.drop(1).toIntOrNull() ?: 2
                    blocks += ReaderBlock.Heading(nextId++, level, text)
                }
                tag == "li" -> blocks += ReaderBlock.ListItem(nextId++, text)
                tag == "blockquote" -> blocks += ReaderBlock.Quote(nextId++, text)
                else -> blocks += ReaderBlock.Paragraph(nextId++, text)
            }
        }

        if (blocks.isEmpty()) {
            val separated = html.replace(
                Regex("</?(div|section|article|header|footer|main|aside|hr)[^>]*>", RegexOption.IGNORE_CASE),
                "\n\n"
            )
            val plain = decodeEntities(stripAllTags(separated))
            for (chunk in plain.split("\n\n")) {
                val cleaned = collapseWhitespace(chunk)
                if (cleaned.isNotEmpty()) {
                    blocks += ReaderBlock.Paragraph(nextId++, cleaned)
                }
            }
        }

        return ReaderDocument(title = title, blocks = blocks)
    }

    fun parseMarkdown(raw: String): ReaderDocument {
        val blocks = mutableListOf<ReaderBlock>()
        var nextId = 0
        var title: String? = null
        val paragraphLines = mutableListOf<String>()
        var inCode = false
        val codeLines = mutableListOf<String>()

        fun flushParagraph() {
            val joined = collapseWhitespace(paragraphLines.joinToString(" "))
            paragraphLines.clear()
            if (joined.isNotEmpty()) {
                blocks += ReaderBlock.Paragraph(nextId++, stripMarkdownInline(joined))
            }
        }

        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (inCode) {
                    val code = codeLines.joinToString("\n").trim()
                    codeLines.clear()
                    if (code.isNotEmpty()) {
                        blocks += ReaderBlock.Code(nextId++, code)
                    }
                    inCode = false
                } else {
                    flushParagraph()
                    inCode = true
                }
                continue
            }
            if (inCode) {
                codeLines += line
                continue
            }
            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }
            when {
                trimmed.startsWith("#") -> {
                    flushParagraph()
                    val hashes = trimmed.takeWhile { it == '#' }.length
                    val level = hashes.coerceAtMost(6)
                    val text = stripMarkdownInline(trimmed.drop(hashes).trim())
                    if (text.isNotEmpty()) {
                        if (title == null && level == 1) title = text
                        blocks += ReaderBlock.Heading(nextId++, level, text)
                    }
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    flushParagraph()
                    val text = stripMarkdownInline(trimmed.drop(2).trim())
                    if (text.isNotEmpty()) blocks += ReaderBlock.ListItem(nextId++, text)
                }
                trimmed.startsWith("> ") -> {
                    flushParagraph()
                    val text = stripMarkdownInline(trimmed.drop(2).trim())
                    if (text.isNotEmpty()) blocks += ReaderBlock.Quote(nextId++, text)
                }
                else -> paragraphLines += trimmed
            }
        }
        flushParagraph()
        return ReaderDocument(title = title, blocks = blocks)
    }

    fun parsePlainText(raw: String): ReaderDocument {
        val blocks = mutableListOf<ReaderBlock>()
        var nextId = 0
        for (chunk in raw.split("\n\n")) {
            val cleaned = collapseWhitespace(chunk)
            if (cleaned.isNotEmpty()) blocks += ReaderBlock.Paragraph(nextId++, cleaned)
        }
        return ReaderDocument(title = null, blocks = blocks)
    }

    private fun extensionOf(path: String): String {
        val dot = path.lastIndexOf('.')
        return if (dot >= 0 && dot < path.length - 1) path.substring(dot + 1).lowercase() else ""
    }

    private fun extractTitle(html: String): String? {
        val match = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE).find(html) ?: return null
        val t = cleanInline(match.groupValues[1])
        return t.ifEmpty { null }
    }

    private fun extractTableCells(rowHtml: String): List<String> {
        val regex = Regex("<(td|th)\\b[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
        return regex.findAll(rowHtml).mapNotNull { m ->
            val text = cleanInline(m.groupValues[2])
            text.ifEmpty { null }
        }.toList()
    }

    private fun stripAllTags(s: String): String = s.replace(Regex("<[^>]+>"), "")

    private fun cleanInline(s: String): String = collapseWhitespace(decodeEntities(stripAllTags(s)))

    private fun collapseWhitespace(s: String): String = s.trim().replace(Regex("\\s+"), " ")

    private fun stripMarkdownInline(s: String): String = s
        .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
        .replace("**", "")
        .replace("__", "")
        .replace("`", "")

    internal fun decodeEntities(s: String): String {
        var out = s
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")

        out = Regex("&#(x?[0-9a-fA-F]+);").replace(out) { m ->
            val raw = m.groupValues[1]
            val cp = if (raw.startsWith("x", ignoreCase = true)) {
                raw.drop(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (cp != null && Character.isValidCodePoint(cp)) {
                String(Character.toChars(cp))
            } else {
                m.value
            }
        }
        return out
    }
}
