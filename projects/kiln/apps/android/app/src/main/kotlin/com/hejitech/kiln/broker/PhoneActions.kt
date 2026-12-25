package com.hejitech.kiln.broker

import android.Manifest
import com.hejitech.kiln.calendar.OrigamiCalendar
import com.hejitech.kiln.core.calendar.EventTime
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.StatFs
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.ContactsContract
import android.provider.Telephony
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.lifecycle.ProcessLifecycleOwner
import com.hejitech.kiln.R
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.data.DataStore
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.mcp.str
import com.hejitech.kiln.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private fun JsonObject.int(k: String) = this[k]?.jsonPrimitive?.intOrNull
private fun JsonObject.long(k: String) = this[k]?.jsonPrimitive?.longOrNull
private fun JsonObject.bool(k: String) = this[k]?.jsonPrimitive?.booleanOrNull
private fun JsonObject.need(k: String) = str(k)?.takeIf { it.isNotBlank() } ?: throw BrokerException("missing \"$k\"")
private fun obj(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
    pairs.forEach { (k, v) ->
        when (v) {
            null -> put(k, JsonNull)
            is JsonElement -> put(k, v)
            is Number -> put(k, v)
            is Boolean -> put(k, v)
            else -> put(k, v.toString())
        }
    }
}

@Serializable
data class AlarmEntry(val id: Int, val at: Long, val label: String, val by: String)

/**
 * Everything the phone can do, as broker [Action]s. Each one is small and direct: Kiln has no
 * apps to delegate to, so the clock, camera, messages and contacts live here.
 */
class PhoneActions(
    private val context: Context,
    private val perms: AndroidPermissions,
    private val data: DataStore,
    private val mediaDir: File,
    private val cal: com.hejitech.kiln.calendar.OrigamiCalendar,
    /** What this phone lets Origami do (decision #98). */
    private val powers: () -> com.hejitech.kiln.core.platform.Powers = { com.hejitech.kiln.core.platform.Powers() },
) {
    private val io = Dispatchers.IO

    fun all(): Map<String, Action> = listOf(
        device(), vibrate(), torch(), volume(), brightness(), wifi(), calendar(), calendarAdd(), calendarChange(), calendarRemove(), calendarList(), calendarDefault(), speak(), sensors(), clipboardWrite(), clipboardRead(), notify(),
        alarmSet(), alarmList(), alarmCancel(), location(), camera(), contacts(), smsSend(), smsRead(),
        call(), callsRecent(), callsBlock(), dataGet(), dataList(), dataPut(), dataDelete(), netFetch(),
    ).associateBy { it.name }

    // --- low risk ---

    private fun device() = Action(
        "device.status", "The battery, network, storage, time and phone model.",
        Schema.obj(props = emptyMap()), { "device" }, { "Read device status" },
    ) {
        val bm = context.getSystemService(BatteryManager::class.java)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val net = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> "other"
        }
        val stat = StatFs(context.filesDir.path)
        obj(
            "batteryPercent" to bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            "charging" to bm.isCharging,
            "network" to net,
            "freeStorageMb" to stat.availableBytes / 1_000_000,
            // Spoken form first: the phone's model read the ISO string out ("12:52 PM (2026-12-24T12:52:32.75)").
            "time" to LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("h:mm a, EEEE, MMMM d", java.util.Locale.US)),
            "localTime" to LocalDateTime.now().withNano(0).toString(),
            "timeZone" to ZoneId.systemDefault().id,
            "model" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "android" to Build.VERSION.RELEASE,
            "origami" to buildJsonArray { powers().summary().forEach { add(JsonPrimitive(it)) } },
        )
    }

    private fun vibrate() = Action(
        "vibrate", "Vibrate the phone.",
        Schema.obj(props = mapOf("ms" to Schema.int("How long, 10-3000 ms (default 300)"))),
        { "vibrate" }, { "Vibrate" },
    ) { a ->
        val ms = (a.int("ms") ?: 300).coerceIn(10, 3000).toLong()
        context.getSystemService(VibratorManager::class.java).defaultVibrator
            .vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        obj("ok" to true)
    }

    private fun torch() = Action(
        "torch", "Turn the flashlight on or off.",
        Schema.obj(listOf("on"), mapOf("on" to Schema.bool("true for on"))),
        { "torch" }, { a -> if (a.bool("on") == true) "Turn the flashlight on" else "Turn the flashlight off" },
    ) { a ->
        val cm = context.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: throw BrokerException("this phone has no flashlight")
        cm.setTorchMode(id, a.bool("on") == true)
        obj("on" to (a.bool("on") == true))
    }

    private val streams = mapOf(
        "media" to android.media.AudioManager.STREAM_MUSIC, "ring" to android.media.AudioManager.STREAM_RING,
        "alarm" to android.media.AudioManager.STREAM_ALARM, "notification" to android.media.AudioManager.STREAM_NOTIFICATION,
    )

    /** #81: the phone's 2B model, without this, "turned the volume down" by vibrating. */
    private fun volume() = Action(
        "volume", "Turn a volume up or down with step, or set it with level only when the person says a number. Neither: reads it.",
        Schema.obj(props = mapOf(
            "step" to Schema.enum("\"turn it down\" is down, \"louder\" is up, \"mute\" is mute", listOf("up", "down", "mute")),
            "level" to Schema.int("Only when the person names a level: 0-100 percent"),
            "stream" to Schema.enum("Which volume (default media)", streams.keys.toList()),
        )),
        { "volume" },
        { a ->
            val which = a.str("stream") ?: "media"
            when {
                a.int("level") != null -> "Set the $which volume to ${a.int("level")!!.coerceIn(0, 100)}%"
                a.str("step") == "mute" -> "Mute the $which volume"
                a.str("step") != null -> "Turn the $which volume ${a.str("step")}"
                else -> "Read the $which volume"
            }
        },
    ) { a ->
        val am = context.getSystemService(android.media.AudioManager::class.java)
        val which = a.str("stream") ?: "media"
        val stream = streams[which] ?: throw BrokerException("no volume named $which; use ${streams.keys.joinToString()}")
        val max = am.getStreamMaxVolume(stream)
        val min = am.getStreamMinVolume(stream)
        val was = am.getStreamVolume(stream)
        val target = when {
            a.int("level") != null -> (a.int("level")!!.coerceIn(0, 100) * max + 50) / 100
            a.str("step") == "up" -> was + maxOf(1, max / 7)
            a.str("step") == "down" -> was - maxOf(1, max / 7)
            a.str("step") == "mute" -> 0
            else -> was
        }.coerceIn(min, max)
        if (target != was) runCatching { am.setStreamVolume(stream, target, 0) }
            .onFailure { throw BrokerException("Android didn't allow changing the $which volume (Do Not Disturb?)") }
        val now = am.getStreamVolume(stream)
        val pct = { v: Int -> if (max == 0) 0 else v * 100 / max }
        obj("stream" to which, "level" to pct(now), "was" to pct(was),
            "say" to if (now == was) "The $which volume is at ${pct(now)}%." else "The $which volume is now ${pct(now)}% (was ${pct(was)}%).")
    }

    /** #82: the screen's brightness; Android's own curve is 0-255 behind the percent. */
    private fun brightness() = Action(
        "brightness", "Turn the screen's brightness up or down with step, set it with level only when the person says a number, or auto. Neither: reads it.",
        Schema.obj(props = mapOf(
            "step" to Schema.enum("\"dimmer\" is down, \"brighter\" is up", listOf("up", "down")),
            "level" to Schema.int("Only when the person names a level: 0-100 percent"),
            "auto" to Schema.bool("true: let the light sensor set it; false: manual"),
        )),
        { "brightness" },
        { a ->
            when {
                a.bool("auto") == true -> "Let the phone set the brightness"
                a.int("level") != null -> "Set the brightness to ${a.int("level")!!.coerceIn(0, 100)}%"
                a.str("step") != null -> "Turn the brightness ${a.str("step")}"
                else -> "Read the brightness"
            }
        },
    ) { a ->
        val cr = context.contentResolver
        if ((a.int("level") != null || a.str("step") != null || a.bool("auto") != null) && !android.provider.Settings.System.canWrite(context))
            throw BrokerException("Origami can't change system settings on this phone (it can on the Origami image)")
        val was = android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128)
        a.bool("auto")?.let { auto ->
            android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (auto) android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        }
        val target = when {
            a.int("level") != null -> (a.int("level")!!.coerceIn(0, 100) * 255 + 50) / 100
            a.str("step") == "up" -> was + 40
            a.str("step") == "down" -> was - 40
            else -> null
        }?.coerceIn(1, 255)
        if (target != null) {
            // A set level means manual: auto would move it again at once.
            android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            android.provider.Settings.System.putInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, target)
        }
        val now = android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, was)
        val auto = android.provider.Settings.System.getInt(cr, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        val pct = { v: Int -> v * 100 / 255 }
        obj("level" to pct(now), "was" to pct(was), "auto" to auto,
            "say" to when {
                a.bool("auto") == true -> "The phone sets the brightness now."
                now != was -> "The brightness is now ${pct(now)}% (was ${pct(was)}%)."
                else -> "The brightness is at ${pct(now)}%" + if (auto) ", set by the phone." else "."
            })
    }

    /** #82: Wi-Fi on or off; Android lets only system apps do this (the Origami image). */
    @Suppress("DEPRECATION")
    private fun wifi() = Action(
        "wifi", "Wi-Fi: turn it on, off, or (status) just say whether it's on.",
        Schema.obj(listOf("turn"), mapOf("turn" to Schema.enum("\"is wifi on?\" is status, \"turn off wifi\" is off", listOf("status", "on", "off")))),
        // Reading it is like device.status (which already says the network); changing it asks.
        { a -> if (a.str("turn") in setOf("on", "off")) "wifi" else "device" },
        { a -> when (a.str("turn")) { "on" -> "Turn Wi-Fi on"; "off" -> "Turn Wi-Fi off (the main model may be out of reach until it's back)"; else -> "See whether Wi-Fi is on" } },
    ) { a ->
        val wm = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val want = when (a.str("turn")) { "on" -> true; "off" -> false; else -> null }
        if (want != null && want != wm.isWifiEnabled && !wm.setWifiEnabled(want))
            throw BrokerException("Android didn't let Origami turn Wi-Fi ${if (want) "on" else "off"} (only the Origami image can)")
        val on = want ?: wm.isWifiEnabled
        obj("on" to on, "say" to if (want == null) "Wi-Fi is ${if (on) "on" else "off"}." else "Wi-Fi is turning ${if (on) "on" else "off"}.")
    }

    /** #81: today's (or the next days') events; Home showed them, the agent couldn't read them. With ids since #96. */
    private fun calendar() = Action(
        "calendar.events", "Events on the phone's calendars (Origami's own and any synced ones), from the start of today (or " +
            "`from`) for this many days, each with its `id` (to change or remove it) and `when` in the form the calendar tools take.",
        Schema.obj(props = mapOf(
            "days" to Schema.int("1 = today (default), 2 = today and tomorrow, up to 62"),
            "from" to Schema.str("Optional first day, like 2026-12-01 (default today)"),
        )),
        { "calendar" }, { a -> (a.int("days") ?: 1).coerceIn(1, 62).let { if (it == 1) "Read today's calendar" else "Read your calendar for $it days" } },
    ) { a ->
        if (!perms.ensure(Manifest.permission.READ_CALENDAR)) throw BrokerException("calendar permission is off for Origami")
        val days = (a.int("days") ?: 1).coerceIn(1, 62)
        val first = a.str("from")?.takeIf { it.isNotBlank() }?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrElse { throw BrokerException("from looks like 2026-12-01") } }
        val start = (first ?: java.time.LocalDate.now()).atStartOfDay(ZoneId.systemDefault())
        val from = start.toInstant().toEpochMilli(); val to = start.plusDays(days.toLong()).toInstant().toEpochMilli()
        val f = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US)
        val d = java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d", java.util.Locale.US)
        withContext(io) {
            val names = cal.calendars().associate { it.id to it.name }
            val list = buildJsonArray {
                cal.events(from, to, limit = 1000).forEach { e ->
                    val b = if (e.allDay) Instant.ofEpochMilli(e.begin).atZone(ZoneId.of("UTC")) else Instant.ofEpochMilli(e.begin).atZone(ZoneId.systemDefault())
                    add(obj("id" to e.id, "title" to e.title, "day" to b.format(d),
                        "start" to if (e.allDay) "all day" else b.format(f),
                        "end" to if (e.allDay) "" else Instant.ofEpochMilli(e.end).atZone(ZoneId.systemDefault()).format(f),
                        "when" to EventTime.iso(e.begin, e.allDay), "until" to EventTime.iso(if (e.allDay) e.end - 86_400_000L else e.end, e.allDay),
                        "allDay" to e.allDay, "minutes" to ((e.end - e.begin) / 60_000),
                        "location" to e.location, "notes" to e.notes, "calendar" to names[e.calendarId].orEmpty(), "calendarId" to e.calendarId,
                        "color" to "#%06x".format(e.color and 0xFFFFFF)))
                }
            }
            obj("events" to list, "from" to start.format(d), "days" to days,
                "say" to if (list.isEmpty()) (if (days == 1) "Nothing on your calendar today." else "Nothing on your calendar in the next $days days.") else "")
        }
    }

    /** #96: the calendars in the store and which one takes new events. */
    private fun calendarList() = Action(
        "calendar.calendars", "The calendars on the phone (Origami's own and any synced ones), and which one takes new events.",
        Schema.obj(props = emptyMap()), { "calendar" }, { "See which calendars you have" },
    ) {
        if (!perms.ensure(Manifest.permission.READ_CALENDAR)) throw BrokerException("calendar permission is off for Origami")
        withContext(io) {
            val def = runCatching { cal.defaultCalendar().id }.getOrDefault(-1L)
            obj("calendars" to buildJsonArray {
                cal.calendars().forEach { c ->
                    add(obj("id" to c.id, "name" to c.name, "account" to if (c.local) "On this device only" else c.account, "local" to c.local,
                        "writable" to c.writable, "default" to (c.id == def), "color" to "#%06x".format(c.color and 0xFFFFFF)))
                }
            })
        }
    }

    private fun calendarDefault() = Action(
        "calendar.default", "Choose the calendar new events go to (an id from calendar.calendars).",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("The calendar's id"))), { "calendar.write" },
        { a -> "Put new events in ${a.long("id")?.let { id -> cal.calendars().firstOrNull { it.id == id }?.name } ?: "another calendar"}" },
    ) { a ->
        writable()
        val id = a.long("id") ?: throw BrokerException("missing \"id\"")
        withContext(io) {
            val c = cal.calendars().firstOrNull { it.id == id && it.writable } ?: throw BrokerException("no calendar $id that takes events")
            cal.setDefault(id)
            obj("default" to c.name, "say" to "New events go to ${c.name}.")
        }
    }

    private fun JsonObject.eventTime(): EventTime? {
        val s = str("start")?.takeIf { it.isNotBlank() } ?: return null
        return runCatching { EventTime.parse(s, str("end"), int("minutes")) }.getOrElse { throw BrokerException(it.message ?: "bad time") }
    }

    private suspend fun writable() { if (!perms.ensure(Manifest.permission.WRITE_CALENDAR)) throw BrokerException("calendar permission is off for Origami") }

    private fun eventObj(e: OrigamiCalendar.Event) = obj("id" to e.id, "title" to e.title, "when" to EventTime.iso(e.begin, e.allDay),
        "minutes" to ((e.end - e.begin) / 60_000), "spoken" to EventTime.spoken(e.begin, e.allDay), "location" to e.location,
        "calendar" to cal.calendars().firstOrNull { it.id == e.calendarId }?.name.orEmpty())

    private val timeProps = mapOf(
        "start" to Schema.str("Local time like 2026-12-29T14:30, or a date 2026-12-29 for all day"),
        "end" to Schema.str("Same form as start; or give minutes"),
        "minutes" to Schema.int("Length when there's no end (default 60)"),
    )

    /** #96: Origami's own calendar (and any synced one that takes events). */
    private fun calendarAdd() = Action(
        "calendar.add", "Add an event to the person's calendar (Origami's own calendar unless they picked another).",
        Schema.obj(listOf("title", "start"), mapOf("title" to Schema.str("e.g. Dentist")) + timeProps +
            mapOf("location" to Schema.str("Where"), "notes" to Schema.str("Anything to remember"), "calendar" to Schema.int("Optional calendar id (default: the default calendar)"))),
        { "calendar.write" },
        { a -> "Add \"${a.str("title").orEmpty()}\" to your calendar on " + (runCatching { a.eventTime()?.let { EventTime.spoken(it.start, it.allDay) } }.getOrNull() ?: a.str("start").orEmpty()) },
    ) { a ->
        writable()
        val t = a.eventTime() ?: throw BrokerException("missing \"start\"")
        withContext(io) {
            val e = runCatching { cal.add(a.need("title"), t, a.str("location").orEmpty(), a.str("notes").orEmpty(), a.long("calendar")) }.getOrElse { throw BrokerException(it.message ?: "couldn't add it") }
            obj("added" to eventObj(e), "say" to "Added ${e.title} on ${cal.spoken(e)}.")
        }
    }

    private fun calendarChange() = Action(
        "calendar.change", "Change an event (from calendar.events' `id`): move it with start (and end or minutes), rename it, or change where. Only what's given changes.",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("The event's id"), "title" to Schema.str("New title")) + timeProps +
            mapOf("location" to Schema.str("New place"), "notes" to Schema.str("New notes"))),
        { "calendar.write" },
        { a ->
            val e = a.long("id")?.let { cal.event(it) }
            val to = runCatching { a.eventTime()?.let { EventTime.spoken(it.start, it.allDay) } }.getOrNull()
            when {
                e == null -> "Change an event on your calendar"
                to != null -> "Move \"${e.title}\" from ${cal.spoken(e)} to $to"
                else -> "Change \"${e.title}\" on ${cal.spoken(e)}"
            }
        },
    ) { a ->
        writable()
        val id = a.long("id") ?: throw BrokerException("missing \"id\"")
        val before = cal.event(id) ?: throw BrokerException("no event with id $id: read calendar.events for ids")
        // A new start without an end keeps the event's length.
        val t = a.str("start")?.takeIf { it.isNotBlank() }?.let {
            runCatching { EventTime.parse(it, a.str("end"), a.int("minutes") ?: ((before.end - before.begin) / 60_000).toInt()) }
                .getOrElse { e -> throw BrokerException(e.message ?: "bad time") }
        }
        withContext(io) {
            val e = runCatching { cal.change(id, a.str("title"), t, a.str("location"), a.str("notes")) }.getOrElse { throw BrokerException(it.message ?: "couldn't change it") }
            obj("changed" to eventObj(e), "was" to cal.spoken(before), "say" to "${e.title} is now on ${cal.spoken(e)}.")
        }
    }

    private fun calendarRemove() = Action(
        "calendar.remove", "Remove an event (from calendar.events' `id`) from the person's calendar.",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("The event's id"))),
        { "calendar.write" },
        { a -> a.long("id")?.let { cal.event(it) }?.let { "Remove \"${it.title}\" on ${cal.spoken(it)} from your calendar" } ?: "Remove an event from your calendar" },
    ) { a ->
        writable()
        val id = a.long("id") ?: throw BrokerException("missing \"id\"")
        withContext(io) {
            val e = runCatching { cal.remove(id) }.getOrElse { throw BrokerException(it.message ?: "couldn't remove it") }
            obj("removed" to eventObj(e), "say" to "Removed ${e.title} on ${cal.spoken(e)}.")
        }
    }

    private var tts: TextToSpeech? = null
    private suspend fun ttsReady(): TextToSpeech = tts ?: suspendCancellableCoroutine { c ->
        var engine: TextToSpeech? = null
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) { tts = engine; c.resume(engine!!) }
            else c.resumeWithException(BrokerException("text to speech is not available"))
        }
        // Origami's own voice when the app has it (decision #59).
        engine = if (com.hejitech.kiln.voice.Kokoro.available(context)) TextToSpeech(context, listener, context.packageName)
            else TextToSpeech(context, listener)
    }

    private fun speak() = Action(
        "speak", "Read text aloud.",
        Schema.obj(listOf("text"), mapOf("text" to Schema.str("What to say (up to 2,000 characters)"))),
        { "speak" }, { a -> "Say \"${a.str("text")?.take(60)}\"" },
    ) { a ->
        val t = ttsReady()
        t.speak(a.need("text").take(2000), TextToSpeech.QUEUE_ADD, null, "kiln-${System.nanoTime()}")
        obj("ok" to true)
    }

    private fun sensors() = Action(
        "sensors.read", "One reading of a sensor: motion (accelerometer, m/s²), light (lux) or pressure (hPa).",
        Schema.obj(listOf("sensor"), mapOf("sensor" to Schema.enum("Which sensor", listOf("motion", "light", "pressure")))),
        { "sensors" }, { a -> "Read the ${a.str("sensor")} sensor" },
    ) { a ->
        val type = when (a.need("sensor")) {
            "motion" -> Sensor.TYPE_ACCELEROMETER
            "light" -> Sensor.TYPE_LIGHT
            "pressure" -> Sensor.TYPE_PRESSURE
            else -> throw BrokerException("unknown sensor")
        }
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm.getDefaultSensor(type) ?: throw BrokerException("this phone has no ${a.str("sensor")} sensor")
        val values = withTimeout(5000) {
            suspendCancellableCoroutine { c ->
                val l = object : SensorEventListener {
                    override fun onSensorChanged(e: SensorEvent) { sm.unregisterListener(this); if (c.isActive) c.resume(e.values.toList()) }
                    override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
                }
                sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                c.invokeOnCancellation { sm.unregisterListener(l) }
            }
        }
        obj("sensor" to a.str("sensor"), "values" to buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })
    }

    private fun clipboardWrite() = Action(
        "clipboard.write", "Put text on the clipboard.",
        Schema.obj(listOf("text"), mapOf("text" to Schema.str("Text to copy"))),
        { "clipboard.write" }, { "Copy text to the clipboard" },
    ) { a ->
        withContext(Dispatchers.Main) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Origami", a.need("text")))
        }
        obj("ok" to true)
    }

    private fun clipboardRead() = Action(
        "clipboard.read", "Read the text on the clipboard (only works while Origami is on screen).",
        Schema.obj(props = emptyMap()), { "clipboard.read" }, { "Read the clipboard" },
    ) {
        val text = withContext(Dispatchers.Main) {
            context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        }
        obj("text" to text)
    }

    // --- medium risk ---

    private fun notify() = Action(
        "notify", "Show a notification.",
        Schema.obj(listOf("title"), mapOf("title" to Schema.str("Title"), "text" to Schema.str("Body"))),
        { "notify" }, { a -> "Show a notification: \"${a.str("title")}\"" },
    ) { a ->
        if (!perms.ensure(Manifest.permission.POST_NOTIFICATIONS)) throw BrokerException("notifications are turned off for Origami")
        val nm = context.getSystemService(NotificationManager::class.java)
        ensureChannels(context)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        nm.notify(
            id,
            NotificationCompat.Builder(context, CHANNEL_KILN)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(a.need("title").take(100))
                .setContentText(a.str("text")?.take(500))
                .setStyle(NotificationCompat.BigTextStyle().bigText(a.str("text")?.take(500)))
                .setContentIntent(openKiln(context))
                .setAutoCancel(true)
                .build(),
        )
        obj("id" to id)
    }

    private val alarmPrefs get() = context.getSharedPreferences("kiln-alarms", Context.MODE_PRIVATE)
    private fun loadAlarms(): List<AlarmEntry> = runCatching {
        KilnJson.decodeFromString(ListSerializer(AlarmEntry.serializer()), alarmPrefs.getString("alarms", "[]")!!)
    }.getOrDefault(emptyList())
    private fun saveAlarms(list: List<AlarmEntry>) =
        alarmPrefs.edit().putString("alarms", KilnJson.encodeToString(ListSerializer(AlarmEntry.serializer()), list)).apply()

    private fun parseWhen(a: JsonObject): Long {
        a.long("inMinutes")?.let { return System.currentTimeMillis() + it * 60_000 }
        a.int("inSeconds")?.let { return System.currentTimeMillis() + it * 1000L }
        val at = a.need("at")
        return runCatching { Instant.parse(at).toEpochMilli() }.getOrElse {
            runCatching { LocalDateTime.parse(at).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
                .getOrElse { throw BrokerException("\"at\" must be an ISO time like 2026-12-22T07:30") }
        }
    }

    /** "in 2 minutes", "in 90 seconds", "in 1 hour 30 minutes" for a relative time, else null. */
    private fun relative(a: JsonObject): String? {
        a.long("inMinutes")?.let { m ->
            val h = m / 60; val r = m % 60
            fun unit(n: Long, w: String) = "$n $w${if (n == 1L) "" else "s"}"
            return "in " + listOfNotNull(unit(h, "hour").takeIf { h > 0 }, unit(r, "minute").takeIf { r > 0 || h == 0L }).joinToString(" ")
        }
        a.int("inSeconds")?.let { return "in $it second${if (it == 1) "" else "s"}" }
        return null
    }

    private fun alarmSet() = Action(
        "alarm.set", "Set an alarm or reminder that rings and notifies at a time, even if the phone sleeps. Give \"at\" (local ISO time like 2026-12-22T07:30), \"inMinutes\" or \"inSeconds\".",
        Schema.obj(
            listOf("label"),
            mapOf(
                "label" to Schema.str("What it is for"),
                "at" to Schema.str("Local time, ISO 8601"),
                "inMinutes" to Schema.int("Minutes from now"),
                "inSeconds" to Schema.int("Seconds from now"),
            ),
        ),
        { "alarm" },
        // A relative time counts from when the person approves, so the sheet says "in 2 minutes" (#70).
        { a -> "Set an alarm \"${a.str("label")}\" " + (relative(a) ?: "for ${runCatching { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(parseWhen(a))) }.getOrDefault("?")}") },
    ) { a ->
        val at = parseWhen(a)
        if (at < System.currentTimeMillis() - 60_000) throw BrokerException("that time is in the past")
        val list = loadAlarms()
        val entry = AlarmEntry((list.maxOfOrNull { it.id } ?: 0) + 1, at, a.need("label").take(100), "kiln")
        saveAlarms(list + entry)
        schedule(context, entry)
        val local = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime()
        obj(
            "id" to entry.id, "ringsAt" to local.toString(),
            "say" to "It rings at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))}" + (relative(a)?.let { ", $it" } ?: "") + ".",
        )
    }

    private fun alarmList() = Action(
        "alarm.list", "The alarms that are set.", Schema.obj(props = emptyMap()), { "alarm" }, { "List alarms" },
    ) {
        val now = System.currentTimeMillis()
        val live = loadAlarms().filter { it.at > now - 60_000 }
        saveAlarms(live)
        buildJsonArray {
            live.forEach { add(obj("id" to it.id, "label" to it.label, "at" to Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDateTime().toString())) }
        }
    }

    private fun alarmCancel() = Action(
        "alarm.cancel", "Cancel an alarm by id.",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("Alarm id from alarm.set or alarm.list"))),
        { "alarm" }, { a -> "Cancel alarm ${a.int("id")}" },
    ) { a ->
        val id = a.int("id") ?: throw BrokerException("missing \"id\"")
        val list = loadAlarms()
        val entry = list.firstOrNull { it.id == id } ?: throw BrokerException("no alarm $id")
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context, entry))
        saveAlarms(list - entry)
        obj("cancelled" to id)
    }

    @SuppressLint("MissingPermission")
    private fun location() = Action(
        "location.get", "Where the phone is now (latitude, longitude, accuracy in meters).",
        Schema.obj(props = mapOf("precise" to Schema.bool("Precise (GPS) instead of approximate"))),
        { "location" }, { a -> if (a.bool("precise") == true) "Get your precise location" else "Get your approximate location" },
    ) { a ->
        val precise = a.bool("precise") == true
        val perm = if (precise) Manifest.permission.ACCESS_FINE_LOCATION else Manifest.permission.ACCESS_COARSE_LOCATION
        if (!perms.ensure(perm)) throw BrokerException("location permission is off for Origami")
        val lm = context.getSystemService(LocationManager::class.java)
        val provider = when {
            Build.VERSION.SDK_INT >= 31 && lm.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            precise && lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> LocationManager.NETWORK_PROVIDER
        }
        val loc = withTimeout(20_000) {
            suspendCancellableCoroutine { c ->
                val cancel = CancellationSignal()
                lm.getCurrentLocation(provider, cancel, Executors.newSingleThreadExecutor()) { l -> if (c.isActive) c.resume(l) }
                c.invokeOnCancellation { cancel.cancel() }
            }
        } ?: lm.getLastKnownLocation(provider) ?: throw BrokerException("no location fix")
        obj(
            "latitude" to loc.latitude, "longitude" to loc.longitude, "accuracyMeters" to loc.accuracy,
            "at" to Instant.ofEpochMilli(loc.time).toString(),
        )
    }

    private fun camera() = Action(
        "camera.photo", "Take a photo with the back (or front) camera. Returns its file path and the URL a plugin can show it at. Origami must be on screen.",
        Schema.obj(props = mapOf("front" to Schema.bool("Use the front camera"))),
        { "camera" }, { a -> if (a.bool("front") == true) "Take a photo with the front camera" else "Take a photo" },
    ) { a ->
        if (!perms.ensure(Manifest.permission.CAMERA)) throw BrokerException("camera permission is off for Origami")
        mediaDir.mkdirs()
        val file = File(mediaDir, "photo-${System.currentTimeMillis()}.jpg")
        val provider = suspendCancellableCoroutine<ProcessCameraProvider> { c ->
            val f = ProcessCameraProvider.getInstance(context)
            f.addListener({ runCatching { f.get() }.onSuccess { c.resume(it) }.onFailure { c.resumeWithException(it) } }, Executors.newSingleThreadExecutor())
        }
        val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
        val selector = if (a.bool("front") == true) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        withContext(Dispatchers.Main) {
            provider.unbindAll()
            provider.bindToLifecycle(ProcessLifecycleOwner.get(), selector, capture)
        }
        try {
            withTimeout(15_000) {
                suspendCancellableCoroutine { c ->
                    capture.takePicture(
                        ImageCapture.OutputFileOptions.Builder(file).build(), Executors.newSingleThreadExecutor(),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(r: ImageCapture.OutputFileResults) { c.resume(Unit) }
                            override fun onError(e: ImageCaptureException) { c.resumeWithException(BrokerException("camera: ${e.message}")) }
                        },
                    )
                }
            }
        } finally {
            withContext(Dispatchers.Main) { provider.unbindAll() }
        }
        obj("path" to file.absolutePath, "url" to "https://kiln.local/media/${file.name}", "bytes" to file.length())
    }

    private fun contacts() = Action(
        "contacts.search", "Find contacts by name; returns names and phone numbers.",
        Schema.obj(listOf("query"), mapOf("query" to Schema.str("Part of a name"), "limit" to Schema.int("At most this many (default 10)"))),
        { "contacts" }, { a -> "Look up \"${a.str("query")}\" in your contacts" },
    ) { a ->
        if (!perms.ensure(Manifest.permission.READ_CONTACTS)) throw BrokerException("contacts permission is off for Origami")
        val limit = (a.int("limit") ?: 10).coerceIn(1, 50)
        withContext(io) {
            buildJsonArray {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.TYPE),
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%${a.need("query")}%"),
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                )?.use { c ->
                    var n = 0
                    while (c.moveToNext() && n++ < limit) {
                        add(obj("name" to c.getString(0), "number" to c.getString(1),
                            "type" to ContactsContract.CommonDataKinds.Phone.getTypeLabel(context.resources, c.getInt(2), "").toString()))
                    }
                }
            }
        }
    }

    // --- high risk: the person confirms every call ---

    private fun smsSend() = Action(
        "sms.send", "Send a text message. The person confirms every message on the system sheet.",
        Schema.obj(listOf("to", "text"), mapOf("to" to Schema.str("Phone number"), "text" to Schema.str("Message"))),
        { "sms.send" }, { a -> "Text ${a.str("to")}: \"${a.str("text")?.take(160)}\"" },
    ) { a ->
        if (!perms.ensure(Manifest.permission.SEND_SMS)) throw BrokerException("SMS permission is off for Origami")
        // As the default messages app Origami also keeps it in the Sent box (decision #98).
        obj("sent" to true, "parts" to com.hejitech.kiln.messages.Sms.send(context, a.need("to"), a.need("text")))
    }

    private fun smsRead() = Action(
        "sms.read", "Read recent text messages (newest first). The person confirms every time: texts hold sign-in codes.",
        Schema.obj(props = mapOf("from" to Schema.str("Only from this number or name"), "limit" to Schema.int("At most this many (default 10)"))),
        { "sms.read" }, { a -> "Read your ${a.int("limit") ?: 10} latest texts" + (a.str("from")?.let { " from $it" } ?: "") },
    ) { a ->
        if (!perms.ensure(Manifest.permission.READ_SMS)) throw BrokerException("SMS permission is off for Origami")
        val limit = (a.int("limit") ?: 10).coerceIn(1, 50)
        val from = a.str("from")
        withContext(io) {
            buildJsonArray {
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                    from?.let { "${Telephony.Sms.ADDRESS} LIKE ?" }, from?.let { arrayOf("%$it%") }, "${Telephony.Sms.DATE} DESC",
                )?.use { c ->
                    var n = 0
                    while (c.moveToNext() && n++ < limit) {
                        add(obj("from" to c.getString(0), "text" to c.getString(1), "at" to Instant.ofEpochMilli(c.getLong(2)).toString()))
                    }
                }
            }
        }
    }

    private fun call() = Action(
        "phone.call", "Place a phone call. The person confirms every call.",
        Schema.obj(listOf("number"), mapOf("number" to Schema.str("Phone number"))),
        { "phone.call" }, { a -> "Call ${a.str("number")}" },
    ) { a ->
        val number = a.need("number")
        if (!Regex("^[+0-9 ()*#.-]{2,32}$").matches(number)) throw BrokerException("not a phone number")
        if (!perms.ensure(Manifest.permission.CALL_PHONE)) throw BrokerException("phone permission is off for Origami")
        // Through Android's calling system: Origami's own call screen when it's the default phone app (decision #98).
        context.getSystemService(android.telecom.TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), null)
        obj("calling" to number)
    }

    private fun callsRecent() = Action(
        "calls.recent", "Recent calls, newest first: who called, whom the person called, missed calls.",
        Schema.obj(props = mapOf("limit" to Schema.int("At most this many (default 10)"), "missed" to Schema.bool("Only missed calls"))),
        { "calls.recent" }, { a -> "Read your ${a.int("limit") ?: 10} latest ${if (a.bool("missed") == true) "missed calls" else "calls"}" },
    ) { a ->
        if (!perms.ensure(Manifest.permission.READ_CALL_LOG)) throw BrokerException("call history permission is off for Origami")
        val limit = (a.int("limit") ?: 10).coerceIn(1, 50)
        val missed = a.bool("missed") == true
        withContext(io) {
            buildJsonArray {
                context.contentResolver.query(
                    android.provider.CallLog.Calls.CONTENT_URI,
                    arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME, android.provider.CallLog.Calls.TYPE,
                        android.provider.CallLog.Calls.DATE, android.provider.CallLog.Calls.DURATION),
                    if (missed) "${android.provider.CallLog.Calls.TYPE} = ${android.provider.CallLog.Calls.MISSED_TYPE}" else null, null,
                    "${android.provider.CallLog.Calls.DATE} DESC",
                )?.use { c ->
                    var n = 0
                    while (c.moveToNext() && n++ < limit) {
                        val type = when (c.getInt(2)) {
                            android.provider.CallLog.Calls.INCOMING_TYPE -> "incoming"; android.provider.CallLog.Calls.OUTGOING_TYPE -> "outgoing"
                            android.provider.CallLog.Calls.MISSED_TYPE -> "missed"; android.provider.CallLog.Calls.REJECTED_TYPE -> "declined"
                            android.provider.CallLog.Calls.BLOCKED_TYPE -> "blocked"; else -> "other"
                        }
                        add(obj("number" to c.getString(0), "name" to c.getString(1), "type" to type,
                            "at" to Instant.ofEpochMilli(c.getLong(3)).toString(), "seconds" to c.getLong(4)))
                    }
                }
            }
        }
    }

    private fun callsBlock() = Action(
        "calls.block", "Block a number from calling and texting the person (or unblock it with block: false).",
        Schema.obj(listOf("number"), mapOf("number" to Schema.str("Phone number"), "block" to Schema.bool("false to unblock (default true)"))),
        { "calls.block" }, { a -> (if (a.bool("block") == false) "Unblock " else "Block ") + a.str("number") },
    ) { a ->
        val number = a.need("number")
        val r = context.contentResolver
        if (a.bool("block") == false) {
            val n = r.delete(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                "${android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER} = ?", arrayOf(number))
            obj("unblocked" to (n > 0), "number" to number)
        } else {
            r.insert(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                android.content.ContentValues().apply { put(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) })
            obj("blocked" to true, "number" to number)
        }
    }

    // --- the person's data ---

    private fun coll(a: JsonObject) = a.need("collection")

    private fun dataGet() = Action(
        "data.get", "One record from a collection of the person's data.",
        Schema.obj(listOf("collection", "key"), mapOf("collection" to Schema.str("Collection name"), "key" to Schema.str("Record key"))),
        { a -> "data:${coll(a)}" }, { a -> "Read ${a.str("key")} in ${a.str("collection")}" },
    ) { a -> data.get(coll(a), a.need("key")) ?: JsonNull }

    private fun dataList() = Action(
        "data.list", "Every record in a collection (an object of key → value). Without a collection: the collection names.",
        Schema.obj(props = mapOf("collection" to Schema.str("Collection name"))),
        { a -> a.str("collection")?.let { "data:$it" } ?: "device" }, { a -> a.str("collection")?.let { "Read $it" } ?: "List your data collections" },
    ) { a ->
        val c = a.str("collection")
        if (c == null) buildJsonArray { data.collections().forEach { add(JsonPrimitive(it)) } } else JsonObject(data.list(c))
    }

    private fun dataPut() = Action(
        "data.put", "Create or replace a record (any JSON value) in a collection of the person's data.",
        Schema.obj(listOf("collection", "key", "value"), mapOf("collection" to Schema.str("Collection name"), "key" to Schema.str("Record key"), "value" to Schema.any("Any JSON value"))),
        { a -> "data:${coll(a)}" }, { a -> "Save ${a.str("key")} in ${a.str("collection")}" },
    ) { a ->
        data.put(coll(a), a.need("key"), a["value"] ?: JsonNull)
        obj("ok" to true)
    }

    private fun dataDelete() = Action(
        "data.delete", "Delete a record.",
        Schema.obj(listOf("collection", "key"), mapOf("collection" to Schema.str("Collection name"), "key" to Schema.str("Record key"))),
        { a -> "data:${coll(a)}" }, { a -> "Delete ${a.str("key")} from ${a.str("collection")}" },
    ) { a -> obj("deleted" to data.delete(coll(a), a.need("key"))) }

    private fun netFetch() = Action(
        "net.fetch", "Fetch an https URL (for plugins; the agent has its own web tools). Responses are cut at 1 MB.",
        Schema.obj(
            listOf("url"),
            mapOf("url" to Schema.str("https URL"), "method" to Schema.enum("HTTP method", listOf("GET", "POST", "PUT", "DELETE")),
                "body" to Schema.str("Request body"), "contentType" to Schema.str("Request content type")),
        ),
        { a -> "net:" + hostOf(a.need("url")) }, { a -> "Fetch ${a.str("url")?.take(120)}" },
    ) { a ->
        val url = URL(a.need("url"))
        if (url.protocol != "https") throw BrokerException("only https URLs")
        withContext(io) {
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = a.str("method") ?: "GET"
            conn.connectTimeout = 15_000; conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "Kiln/0.1")
            a.str("body")?.let { body ->
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", a.str("contentType") ?: "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val bytes = stream?.use { s -> s.readNBytes(1_000_000) } ?: ByteArray(0)
            obj("status" to status, "contentType" to conn.contentType, "body" to String(bytes))
        }
    }

    private fun hostOf(u: String): String = runCatching { URL(u).host.lowercase(Locale.ROOT) }.getOrElse { throw BrokerException("bad URL") }

    companion object {
        const val CHANNEL_KILN = "kiln"
        const val CHANNEL_ALARM = "alarms"
        const val CHANNEL_ASK = "approvals"

        fun ensureChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_KILN, "From the agent and plugins", NotificationManager.IMPORTANCE_DEFAULT))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ASK, "Questions that need you", NotificationManager.IMPORTANCE_HIGH))
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ALARM, "Alarms", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                    )
                    enableVibration(true)
                },
            )
        }

        fun openKiln(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )

        fun alarmIntent(context: Context, e: AlarmEntry): PendingIntent = PendingIntent.getBroadcast(
            context, e.id,
            Intent(context, AlarmReceiver::class.java).putExtra("id", e.id).putExtra("label", e.label),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun schedule(context: Context, e: AlarmEntry) {
            val am = context.getSystemService(AlarmManager::class.java)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(e.at, openKiln(context)), alarmIntent(context, e))
        }

        fun rescheduleAll(context: Context) {
            val prefs = context.getSharedPreferences("kiln-alarms", Context.MODE_PRIVATE)
            val list = runCatching {
                KilnJson.decodeFromString(ListSerializer(AlarmEntry.serializer()), prefs.getString("alarms", "[]")!!)
            }.getOrDefault(emptyList())
            list.filter { it.at > System.currentTimeMillis() }.forEach { schedule(context, it) }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PhoneActions.ensureChannels(context)
        val label = intent.getStringExtra("label") ?: "Alarm"
        context.getSystemService(NotificationManager::class.java).notify(
            10_000 + intent.getIntExtra("id", 0),
            NotificationCompat.Builder(context, PhoneActions.CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(label)
                .setContentText("Origami alarm")
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setContentIntent(PhoneActions.openKiln(context))
                .setAutoCancel(true)
                .build(),
        )
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) PhoneActions.rescheduleAll(context)
    }
}
