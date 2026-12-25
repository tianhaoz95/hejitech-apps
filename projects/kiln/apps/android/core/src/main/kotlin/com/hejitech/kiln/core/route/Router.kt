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
        """\b(build|create|make|write|design|code|develop|generate|fix|change|update|edit|improve|redesign|add|rename|remove|move|rearrange|replace|restyle|recolou?r|resize|tweak|adjust|rewrite|translate|debug)\b""" +
            """.{0,60}?\b(plugins?|apps?|timer|tracker|list|widget|page|game|calculator|dashboard|counter|screen|view|tool|ui|it|that|this)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MENTIONS_PLUGIN = Regex("""\b(plugins?|apps?)\b""", RegexOption.IGNORE_CASE)
    /** The web is the main agent's (the phone's model only guesses URLs). */
    private val WEB = Regex("""\b(online|web|internet|search|google|look\s+(it\s+)?up|news|weather|website|url|https?://)""", RegexOption.IGNORE_CASE)

    /**
     * "Call the clinic and move my appointment": a call with a job to do is a conversation Origami
     * holds (decision #95), the main agent's. "Call mom" stays a quick dial.
     */
    private val CALL_TASK = Regex(
        """\b(call|phone|ring|dial)\b.{0,80}?\b(and|to|so)\b.{0,40}?\b(move|book|reschedule|cancel|ask|schedule|confirm|change|order|make|check|find|tell|arrange|set up|get)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Connectors (the person's MCP servers) are only the main agent's; naming one, or them, goes there. */
    private val CONNECTOR = Regex("""\b(connectors?|mcp)\b""", RegexOption.IGNORE_CASE)

    /**
     * Right after the main agent changed a plugin, "add a white tea preset too", "make the text
     * bigger" are about that plugin (decision #69). Not the quick verbs (turn on, set, call).
     */
    private val FOLLOW_UP = Regex(
        """^\s*(please\s+)?(also\s+|and\s+|now\s+)?(add|remove|delete|drop|change|make|put|use|move|rename|replace|swap|give|include|allow|support|let|also)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Knowledge: explaining, defining, comparing, and what/who/why/how questions about the world
     * (#133). The phone's 2B model answers them from memory and makes things up ("a GSI is a
     * German standard for mechanical fasteners"). Questions about the phone itself stay quick:
     * [ABOUT_PHONE] and sums ("what's 17 times 23?").
     */
    private val KNOWLEDGE = Regex(
        """^\s*(please\s+|can you\s+|could you\s+)?(explain|define|describe|summari[sz]e|compare|tell me (about|what|who|why|how)|what('s| is| are| was| were| does| do)|who('s| is| are| was| were)|why|how (does|do|did|is|are|was|were|can|could|would)|when (was|were|did|is)|where (is|are|was|were|did|do)|which)\b""" +
            """|\b(difference between|meaning of|history of|in one sentence|in simple terms)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val ABOUT_PHONE = Regex(
        """\b(my|i|mine|battery|charg\w*|alarms?|timers?|torch|flashlight|wi-?fi|bluetooth|volume|brightness|time|date|today|tonight|tomorrow|calendar|reminders?|storage|screen|phone|device|ringer|silent|text(s|ed)?|messages?|calls?|missed)\b""" +
            """|\d+\s*(times|plus|minus|divided|over|x|\*|\+|-|/|%|percent)\s*\d""",
        RegexOption.IGNORE_CASE,
    )

    /** "open my tea timer", "show the habit tracker": the phone's model opens a plugin by itself. */
    private val OPEN = Regex("""^\s*(please\s+)?(open|show|launch|start)\b""", RegexOption.IGNORE_CASE)

    /**
     * [connectors]: the names of the person's enabled connectors (decision #31). [plugins]: the
     * installed plugins' names and ids. A request naming one, other than opening it, goes to the
     * main agent: it can change the plugin and read its data (decision #62). [afterBuild]: the
     * conversation's last turn wrote or installed a plugin.
     */
    fun lane(
        text: String, phoneModel: Boolean, mainModel: Boolean,
        connectors: Collection<String> = emptyList(), plugins: Collection<String> = emptyList(),
        afterBuild: Boolean = false,
    ): Lane {
        if (!phoneModel) return Lane.Main
        if (!mainModel) return Lane.Phone
        val t = text.trim()
        return when {
            t.startsWith("[") -> Lane.Main            // kiln.agent(...) from a plugin: "[Tea Timer] …"
            t.length > 280 -> Lane.Main
            CALL_TASK.containsMatchIn(t) -> Lane.Main
            BUILD.containsMatchIn(t) -> Lane.Main
            afterBuild && FOLLOW_UP.containsMatchIn(t) -> Lane.Main
            WEB.containsMatchIn(t) -> Lane.Main
            CONNECTOR.containsMatchIn(t) -> Lane.Main
            KNOWLEDGE.containsMatchIn(t) && !ABOUT_PHONE.containsMatchIn(t) -> Lane.Main
            connectors.any { n -> n.isNotBlank() && Regex("""\b${Regex.escape(n)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) } -> Lane.Main
            MENTIONS_PLUGIN.containsMatchIn(t) && !OPEN.containsMatchIn(t) -> Lane.Main
            !OPEN.containsMatchIn(t) && plugins.any { names(it).any { n -> Regex("""\b${Regex.escape(n)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) } } -> Lane.Main
            else -> Lane.Phone
        }
    }

    /** "habit-tracker" → "habit-tracker", "habit tracker"; names under 4 letters are ignored. */
    private val OPEN_WHOLE = Regex("""^\s*(please\s+)?(open|show|launch|start)\s+(me\s+)?(up\s+)?(my\s+|the\s+)?(.+?)(\s+(app|plugin))?(\s+please)?\s*[.!?]*\s*$""", RegexOption.IGNORE_CASE)

    /**
     * "open the shopping list": the id of the one plugin ([plugins]: id to name) the request opens,
     * or null when it names none or several (#79). The phone's 2B model didn't know which plugins
     * there are ("I don't have a shopping list"), so this needs no model at all.
     */
    fun opens(text: String, plugins: Map<String, String>): String? {
        val what = OPEN_WHOLE.matchEntire(text)?.groupValues?.get(6)?.let(::plain) ?: return null
        val hits = plugins.filter { (id, name) -> (names(id) + names(name)).any { plain(it) == what } }.keys
        return hits.singleOrNull()
    }

    private fun plain(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun names(n: String): List<String> = listOf(n.trim(), n.trim().replace(Regex("[-_]+"), " ")).distinct().filter { it.length >= 4 }
}
