package com.hejitech.kiln.core.timeline

/**
 * A thought's one-line preview in the conversation (#140). Models open their thinking by restating
 * the request ("Okay, the user is asking, 'How's my battery?'"), so its first line says nothing; the
 * last real sentence is usually what it decided ("I'll read the device status"). Filler openers
 * ("So,", "Okay,") are dropped; second thoughts ("Wait, …") and restatements are skipped.
 */
object ThoughtGist {
    private val TOOL = Regex("""`?\bmcp__[A-Za-z0-9-]+__(?:phone_)?([A-Za-z0-9_]+)`?""")
    private val SENTENCE_END = Regex("""(?<=[.!?])\s+""")
    private val OPENER = Regex("""^(so|okay|ok|alright|all right|well|hmm+|right|now|then|first|finally|in that case)\b[,:]?\s*""", RegexOption.IGNORE_CASE)
    private val SKIP = Regex("""^(wait|but wait|hold on|actually,? wait)\b|\bthe user('s)? (is asking|asked|wants|said|says|is)\b""", RegexOption.IGNORE_CASE)

    fun of(text: String, max: Int = 140): String {
        // Tool ids read as words: "mcp__kiln__phone_device_status" → "device status".
        val flat = text.replace(TOOL) { it.groupValues[1].replace('_', ' ') }.replace(Regex("\\s+"), " ").trim()
        if (flat.isEmpty()) return ""
        val pick = flat.split(SENTENCE_END).asReversed().asSequence()
            .map { it.trim() }
            .map { s -> var t = s; repeat(2) { t = t.replace(OPENER, "") }; t.trim() }
            .firstOrNull { it.split(' ').size >= 3 && !SKIP.containsMatchIn(it) }
            ?.replaceFirstChar { it.uppercase() }
            ?: flat
        return if (pick.length > max) pick.take(max - 1).trimEnd() + "…" else pick
    }
}
