package com.hejitech.kiln.core.caps

/**
 * How much harm a capability can do if the code using it is wrong or hostile. The policy turns
 * risk into allow / ask / deny ([Policy]); plain-language text is what the approval sheet shows.
 */
enum class Risk { LOW, MEDIUM, HIGH }

/**
 * A capability: one kind of access to the phone. Scoped capabilities carry a scope after a colon:
 * `data:<collection>` (one collection of the person's shared data) and `net:<host>` (fetching from
 * one host). Plugins name capabilities in their manifest; the agent's tools each need one.
 */
data class Capability(
    val id: String,
    val title: String,
    val risk: Risk,
    /** "Can …" sentence shown when a plugin asks for it. */
    val grantText: String,
    val scoped: Boolean = false,
    /** Only the agent the person is talking to may use it: no plugin can ask for it (call audio, #91). */
    val agentOnly: Boolean = false,
    /**
     * Only Origami's own plugin with this id may hold it, and not the agent, which has its own tools
     * for the same thing (the Terminal and Browser plugins, #147). The terminal reaches any host on
     * the internet: no plugin the agent writes should be able to ask for that.
     */
    val onlyFor: String? = null,
)

object Capabilities {
    val all: List<Capability> = listOf(
        Capability("device", "Device status", Risk.LOW, "See the battery, network, time and phone model"),
        Capability("vibrate", "Vibrate", Risk.LOW, "Vibrate the phone"),
        Capability("torch", "Flashlight", Risk.LOW, "Turn the flashlight on and off"),
        Capability("volume", "Volume", Risk.LOW, "See and change the phone's volume"),
        Capability("brightness", "Brightness", Risk.LOW, "See and change the screen's brightness"),
        Capability("speak", "Speak", Risk.LOW, "Read text aloud"),
        Capability("sensors", "Motion and light sensors", Risk.LOW, "Read the motion, light and pressure sensors"),
        Capability("clipboard.write", "Copy to clipboard", Risk.LOW, "Put text on the clipboard"),
        Capability("notify", "Notifications", Risk.MEDIUM, "Show notifications"),
        Capability("alarm", "Alarms", Risk.MEDIUM, "See, set, change and stop your alarm clocks"),
        Capability("browser", "Browser", Risk.MEDIUM, "Open and read web pages in Origami's browser, where you can watch", agentOnly = true),
        Capability("browser.act", "Use web pages", Risk.MEDIUM, "Click and type on web pages for you (never passwords, cards or sending a sign-in or payment)", agentOnly = true),
        Capability("terminal", "Terminal", Risk.MEDIUM, "Run commands in your Linux terminal (its own sandbox, which can reach the internet)", onlyFor = "terminal"),
        Capability("browser.tabs", "Browser tabs", Risk.MEDIUM, "See your browser's open tabs, and open and close pages on the browser screen", onlyFor = "browser"),
        Capability("reminders", "Reminders", Risk.MEDIUM, "Read your reminders"),
        Capability("reminders.write", "Edit reminders", Risk.MEDIUM, "Add, change, tick off and remove your reminders"),
        Capability("location", "Location", Risk.MEDIUM, "See where the phone is"),
        Capability("camera", "Camera", Risk.MEDIUM, "Take photos"),
        Capability("contacts", "Contacts", Risk.MEDIUM, "Read your contacts"),
        Capability("calendar", "Calendar", Risk.MEDIUM, "Read the events on your calendars"),
        Capability("calendar.write", "Edit calendar", Risk.MEDIUM, "Add, move and remove events on your calendars"),
        Capability("wifi", "Wi-Fi", Risk.MEDIUM, "Turn Wi-Fi on and off"),
        Capability("clipboard.read", "Read clipboard", Risk.MEDIUM, "Read what is on the clipboard"),
        Capability("data", "Your data", Risk.MEDIUM, "Read and change your data in", scoped = true),
        Capability("net", "Internet", Risk.MEDIUM, "Fetch from", scoped = true),
        Capability("sms.send", "Send texts", Risk.HIGH, "Send text messages (you confirm each one)"),
        Capability("sms.read", "Read texts", Risk.HIGH, "Read your text messages, including codes (you confirm each time)"),
        Capability("phone.call", "Phone calls", Risk.HIGH, "Place phone calls (you confirm each one)"),
        Capability("call.audio", "Call audio", Risk.HIGH, "Hear the call in progress and write down what's said (you confirm each call)", agentOnly = true),
        Capability("calls.recent", "Call history", Risk.MEDIUM, "See who called you and whom you called"),
        Capability("calls.block", "Block numbers", Risk.MEDIUM, "Block a number from calling and texting you"),
        Capability("call.talk", "Calls by Origami", Risk.HIGH, "Call over the internet and talk with whoever answers, for you (you confirm each call)", agentOnly = true),
    )

    private val byId = all.associateBy { it.id }

    /** The catalog entry for a grant like `location` or `data:groceries`. */
    fun of(grant: String): Capability? = byId[grant.substringBefore(':')]?.takeIf { cap ->
        val scope = grant.substringAfter(':', "")
        if (cap.scoped) scope.isNotEmpty() && isValidScope(cap.id, scope) else scope.isEmpty()
    }

    fun isValidScope(capId: String, scope: String): Boolean = when (capId) {
        "data" -> DATA_SCOPE.matches(scope)
        "net" -> HOST.matches(scope)
        else -> false
    }

    /** "Can read and change your data in groceries" for the approval sheet. */
    fun describe(grant: String): String {
        val cap = of(grant) ?: return grant
        val scope = grant.substringAfter(':', "")
        return if (cap.scoped) "${cap.grantText} $scope" else cap.grantText
    }

    /** A grant's short name for a plugin's header (#85): "Vibrate", "Your data (groceries)", "Internet (api.example.com)". */
    fun label(grant: String): String {
        val cap = of(grant) ?: return grant
        val scope = grant.substringAfter(':', "")
        return if (cap.scoped) "${cap.title} ($scope)" else cap.title
    }

    val DATA_SCOPE = Regex("^[a-z][a-z0-9-]{0,39}$")
    val HOST = Regex("^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$")
}
