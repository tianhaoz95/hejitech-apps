package com.hejitech.kiln.core.route

/** Which model takes a request: the one bundled on the phone, or the main one (dsh). */
enum class Lane { Phone, Main }

/**
 * Picks the lane for a request. The phone's model takes quick actions (turn on the torch, set an
 * alarm, what's my battery); building or changing plugins, long requests and requests from
 * plugins go to the main model. The phone lane can still hand a request over (its `hand_off`
 * tool) when it turns out to need more, so this only has to catch the obvious ones.
 */
object Router {
    private val BUILD = Regex(
        """\b(build|create|make|write|design|code|develop|generate|fix|change|update|edit|improve|redesign|add)\b""" +
            """.{0,60}?\b(plugins?|apps?|timer|tracker|list|widget|page|game|calculator|dashboard|counter|screen|view|tool|ui|it|that|this)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MENTIONS_PLUGIN = Regex("""\b(plugins?|apps?)\b""", RegexOption.IGNORE_CASE)
    /** The web is the main agent's (the phone's model only guesses URLs). */
    private val WEB = Regex("""\b(online|web|internet|search|google|look\s+(it\s+)?up|news|weather|website|url|https?://)""", RegexOption.IGNORE_CASE)

    /** Connectors (the person's MCP servers) are only the main agent's; naming one, or them, goes there. */
    private val CONNECTOR = Regex("""\b(connectors?|mcp)\b""", RegexOption.IGNORE_CASE)

    /** [connectors]: the names of the person's enabled connectors (decision #31). */
    fun lane(text: String, phoneModel: Boolean, mainModel: Boolean, connectors: Collection<String> = emptyList()): Lane {
        if (!phoneModel) return Lane.Main
        if (!mainModel) return Lane.Phone
        val t = text.trim()
        return when {
            t.startsWith("[") -> Lane.Main            // kiln.agent(...) from a plugin: "[Tea Timer] …"
            t.length > 280 -> Lane.Main
            BUILD.containsMatchIn(t) -> Lane.Main
            WEB.containsMatchIn(t) -> Lane.Main
            CONNECTOR.containsMatchIn(t) -> Lane.Main
            connectors.any { n -> n.isNotBlank() && Regex("""\b${Regex.escape(n)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) } -> Lane.Main
            MENTIONS_PLUGIN.containsMatchIn(t) && !t.startsWith("open", ignoreCase = true) -> Lane.Main
            else -> Lane.Phone
        }
    }
}
