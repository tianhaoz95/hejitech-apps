package com.hejitech.kiln.core.platform

/**
 * One Origami everywhere (decision #98): the same code runs as an app from the Play Store and as the
 * system on Origami's own image. Features follow what this phone lets Origami do, read at run time,
 * never which build it is: the default-app roles the person gave it (Home, phone, messages,
 * assistant) and the privileged grants only Origami's image gives.
 *
 * On the image Origami holds every role from the first boot (the image names it the default), so
 * the role code paths are the same ones a Play install takes once the person picks Origami.
 */
data class Powers(
    val edition: Edition = Edition.OS,
    /** Installed in the system image (/system/priv-app). */
    val systemApp: Boolean = false,
    /** A phone line Android can place and receive calls on (a SIM, not a Wi-Fi tablet). */
    val phoneLine: Boolean = false,
    /** A line that can send and receive texts. */
    val textLine: Boolean = false,
    /** Android's calling system, for calls Origami holds itself (a self-managed ConnectionService). */
    val telecom: Boolean = false,
    /** The default-app roles Origami holds. */
    val roles: Set<Role> = emptySet(),
    /** The roles this device offers at all (no phone line: no phone or messages role). */
    val offered: Set<Role> = emptySet(),
    /** CAPTURE_AUDIO_OUTPUT: hear and speak on a cellular call (image only, decision #91). */
    val callAudio: Boolean = false,
    /** CAPTURE_AUDIO_HOTWORD: "hey Ori" without the microphone indicator (image only, decision #44). */
    val hotwordSource: Boolean = false,
    /** Origami's colours and Light/Dark on the whole OS (image only, decision #49). */
    val systemLook: Boolean = false,
    /** Bring the approval sheet up over any app (image only). */
    val backgroundStart: Boolean = false,
) {
    fun holds(r: Role) = r in roles

    /**
     * Why the broker action [action] can't run on this phone, in words for the agent and the person,
     * or null when it can. Actions this doesn't name always can.
     */
    fun unavailable(action: String): String? = when (action) {
        "call.audio" -> if (callAudio) null
            else "Hearing a cellular call needs Origami's own system image: Android lets no app hear calls. " +
                "Calls Origami places itself over the internet (phone_call_dial) work on any phone."
        "phone.call" -> if (!phoneLine) "This device has no phone line. phone_call_dial calls over the internet instead." else null
        "sms.send", "sms.read" -> when {
            !textLine -> "This device has no phone line for texts."
            // Play allows the SMS permissions only to the default SMS app; on Origami's image it is the default.
            edition == Edition.PLAY && !holds(Role.SMS) -> "Texts need Origami as the default messages app: the person turns it on in Settings → This phone → Messages."
            else -> null
        }
        "calls.recent" -> when {
            !phoneLine -> "This device has no phone line."
            edition == Edition.PLAY && !holds(Role.DIALER) -> "Call history needs Origami as the default phone app: the person turns it on in Settings → This phone → Phone."
            else -> null
        }
        // Android lets only the default phone or messages app write its blocked numbers.
        "calls.block" -> if (holds(Role.DIALER) || holds(Role.SMS)) null
            else "Blocking numbers needs Origami as the default phone app: the person turns it on in Settings → This phone → Phone."
        else -> null
    }

    /** What this phone lets Origami do, for the agent (phone_device and the session's first look). */
    fun summary(): List<String> = buildList {
        add(if (edition == Edition.OS) "Origami is this phone's system (Origami's own image)." else "Origami is an app on this phone (from the Play Store), not its system.")
        val held = Role.entries.filter { holds(it) }.map { it.label }
        val notHeld = Role.entries.filter { it in offered && !holds(it) }.map { it.label }
        if (held.isNotEmpty()) add("Default for: ${held.joinToString(", ")}.")
        if (notHeld.isNotEmpty()) add("Not the default for: ${notHeld.joinToString(", ")} (the person can change this in Settings → This phone).")
        if (!phoneLine) add("No phone line (a Wi-Fi device): calls go over the internet with phone_call_dial.")
        if (!callAudio) add("Can't hear or speak on cellular calls (only Origami's image can); calls Origami places itself over the internet it can hold.")
    }
}

enum class Edition { OS, PLAY;
    companion object { fun of(name: String) = if (name.equals("play", true)) PLAY else OS }
}

/** Android's default-app roles Origami can hold. */
enum class Role(val android: String, val label: String) {
    HOME("android.app.role.HOME", "Home screen"),
    DIALER("android.app.role.DIALER", "Phone"),
    SMS("android.app.role.SMS", "Messages"),
    ASSISTANT("android.app.role.ASSISTANT", "Digital assistant"),
}
