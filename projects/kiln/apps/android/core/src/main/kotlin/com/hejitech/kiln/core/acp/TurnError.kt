package com.hejitech.kiln.core.acp

/**
 * A failed turn in words the person can act on (decision #72). dsh reports provider failures as
 * "Internal error: turn failed: Connection error.: other side closed (UND_ERR_SOCKET)"; the
 * conversation shows what happened and what to do, with the technical cause in brackets.
 * [model]: the main model's name; [where]: where it runs ("DeepSeek", "127.0.0.1:11434").
 */
object TurnError {
    private val UNREACHABLE = Regex("""connection error|UND_ERR|ECONNREFUSED|ECONNRESET|ENOTFOUND|EHOSTUNREACH|ETIMEDOUT|fetch failed|other side closed|socket hang up""", RegexOption.IGNORE_CASE)
    private val KEY = Regex("""\b401\b|unauthori[sz]ed|invalid api key|incorrect api key|authentication""", RegexOption.IGNORE_CASE)
    private val BUSY = Regex("""\b429\b|rate.?limit|too many requests|overloaded|\b529\b|\b503\b""", RegexOption.IGNORE_CASE)
    private val TOO_LONG = Regex("""context length|context window|maximum context|too many tokens|prompt is too long""", RegexOption.IGNORE_CASE)
    private val MISSING = Regex("""model .{0,40}not found|\b404\b""", RegexOption.IGNORE_CASE)
    private val PREFIX = Regex("""^(internal error:\s*)?(turn failed:\s*)?""", RegexOption.IGNORE_CASE)

    fun explain(message: String?, model: String?, where: String?): String {
        val raw = PREFIX.replace(message?.trim().orEmpty(), "").trim().ifEmpty { "the request failed" }
        val name = model?.takeIf { it.isNotBlank() } ?: "The main model"
        val at = where?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val plain = when {
            UNREACHABLE.containsMatchIn(raw) -> "Couldn't reach $name$at. Check that it's running and this phone can reach it, then send again."
            KEY.containsMatchIn(raw) -> "$name$at didn't accept the key. Check it in Settings → Main model."
            BUSY.containsMatchIn(raw) -> "$name$at is busy right now. Wait a moment and send again."
            TOO_LONG.containsMatchIn(raw) -> "This conversation is too long for $name. Start a new one with New."
            MISSING.containsMatchIn(raw) -> "$name isn't on$at. Pick another model."
            else -> return raw.replaceFirstChar { it.uppercase() }
        }
        return "$plain (${raw.trimEnd('.')})"
    }
}
