package com.hejitech.kiln.home

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Telephony
import com.hejitech.kiln.broker.Audit
import com.hejitech.kiln.broker.AuditEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One phone widget's content, or why it has none. */
sealed interface Fact {
    data class Shown(val label: String, val value: String, val sub: String = "", val more: String = "", val tap: Intent? = null) : Fact
    /** Android hasn't given Kiln the permission yet: the card asks for it when tapped. */
    data class NeedsPermission(val label: String, val permission: String, val ask: String) : Fact
    data class Empty(val label: String, val text: String) : Fact
}

data class Facts(
    val event: Fact? = null,
    val weather: Fact? = null,
    val messages: Fact? = null,
    val battery: Fact? = null,
    /** "6:30" when an alarm is set in the next 24 hours. */
    val alarm: String? = null,
)

/**
 * The fixed set at the top of Home: read on the phone by Kiln itself, never handed to the agent or
 * plugins (they still go through the broker for the same data). Weather is the one network call:
 * the rough location to api.open-meteo.com at most once an hour, written to the audit log as "kiln".
 */
class PhoneFacts(private val context: Context, private val settings: HomeSettings, private val audit: Audit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _facts = MutableStateFlow(Facts())
    val facts: StateFlow<Facts> = _facts.asStateFlow()

    fun refresh() {
        scope.launch {
            mutex.withLock {
                val f = settings.choices.value.fixed
                _facts.value = Facts(
                    event = if (Fixed.Event in f) safe("Next") { event() } else null,
                    weather = if (Fixed.Weather in f) safe("Weather") { weather() } else null,
                    messages = if (Fixed.Messages in f) safe("Messages") { messages() } else null,
                    battery = if (Fixed.Battery in f) safe("Battery") { battery() } else null,
                    alarm = runCatching { alarm() }.getOrNull(),
                )
            }
        }
    }

    private inline fun safe(label: String, f: () -> Fact): Fact = runCatching(f).getOrElse { Fact.Empty(label, "Unavailable") }

    private fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    private val time get() = DateFormat.getTimeInstance(DateFormat.SHORT)

    private fun event(): Fact {
        if (!has(Manifest.permission.READ_CALENDAR)) return Fact.NeedsPermission("Today", Manifest.permission.READ_CALENDAR, "Show your next event")
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, now - 3 * 3600_000L)
            android.content.ContentUris.appendId(it, now + 36 * 3600_000L)
        }.build()
        data class Ev(val title: String, val begin: Long, val end: Long, val allDay: Boolean)
        val events = mutableListOf<Ev>()
        context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.VISIBLE),
            null, null, CalendarContract.Instances.BEGIN + " ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(4) == 0) continue
                events += Ev(c.getString(0).orEmpty().ifBlank { "Busy" }, c.getLong(1), c.getLong(2), c.getInt(3) == 1)
            }
        }
        val next = events.filter { !it.allDay && it.end > now }.take(2)
        val e = next.firstOrNull() ?: return Fact.Empty("Today", if (events.any { it.allDay }) events.first { it.allDay }.title + " · all day" else "Nothing on your calendar")
        val day = dayWord(e.begin)
        val whenText = if (e.begin <= now) "now · until ${time.format(Date(e.end))}" else "${day}${time.format(Date(e.begin))} · in ${until(e.begin - now)}"
        val then = next.getOrNull(1)?.let { "then ${it.title} · ${dayWord(it.begin)}${time.format(Date(it.begin))}" }.orEmpty()
        return Fact.Shown(if (day.isEmpty()) "Today" else "Tomorrow", e.title, whenText, then, Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(e.begin.toString()).build()))
    }

    private fun dayWord(t: Long): String {
        val a = Calendar.getInstance(); val b = Calendar.getInstance().apply { timeInMillis = t }
        return if (a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR) && a.get(Calendar.YEAR) == b.get(Calendar.YEAR)) "" else "tomorrow "
    }

    private fun until(ms: Long): String {
        val m = ms / 60_000
        return if (m < 60) "$m min" else "${(m + 30) / 60} h"
    }

    private fun messages(): Fact {
        if (!has(Manifest.permission.READ_SMS)) return Fact.NeedsPermission("Messages", Manifest.permission.READ_SMS, "Unread texts")
        val from = LinkedHashSet<String>()
        var count = 0
        context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS), Telephony.Sms.READ + " = 0", null, Telephony.Sms.DATE + " DESC")?.use { c ->
            while (c.moveToNext()) { count++; if (from.size < 3) from += name(c.getString(0).orEmpty()) }
        }
        val open = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
        return if (count == 0) Fact.Shown("Messages", "None new", "", tap = open)
        else Fact.Shown("Messages", "$count new", from.take(2).joinToString(", "), tap = open)
    }

    private fun name(number: String): String {
        if (number.isBlank() || !has(Manifest.permission.READ_CONTACTS)) return com.hejitech.kiln.messages.Sms.pretty(context, number)
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.substringBefore(' ') ?: com.hejitech.kiln.messages.Sms.pretty(context, number)
    }

    private fun battery(): Fact {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = context.getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val sub = when {
            status == BatteryManager.BATTERY_STATUS_FULL -> "Full"
            status == BatteryManager.BATTERY_STATUS_CHARGING -> bm.computeChargeTimeRemaining().takeIf { it > 0 }?.let { "Charging · full in ${until(it)}" } ?: "Charging"
            plugged -> "Plugged in"
            pct <= 15 -> "Low"
            else -> "On battery"
        }
        return Fact.Shown("Battery", "$pct%", sub, tap = Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
    }

    private fun alarm(): String? {
        val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock ?: return null
        if (next.triggerTime - System.currentTimeMillis() > 24 * 3600_000L) return null
        return time.format(Date(next.triggerTime))
    }

    @SuppressLint("MissingPermission")
    private fun weather(): Fact {
        if (!has(Manifest.permission.ACCESS_COARSE_LOCATION)) return Fact.NeedsPermission("Weather", Manifest.permission.ACCESS_COARSE_LOCATION, "Local weather")
        val cached = settings.weatherCache?.let { runCatching { JSONObject(it) }.getOrNull() }
        val fresh = cached != null && System.currentTimeMillis() - cached.optLong("at") < 3600_000L
        if (!fresh && cached == null && !context.getSystemService(LocationManager::class.java).isLocationEnabled) return Fact.Empty("Weather", "Location is off")
        val w = if (fresh) cached!! else fetchWeather() ?: cached ?: return Fact.Empty("Weather", "No location yet")
        return Fact.Shown(w.optString("place").takeUnless { it.isBlank() || it == "Here" } ?: "Weather", "${w.getInt("temp")}°", w.optString("sky"), w.optString("next"))
    }

    @Volatile private var lastFixTry = 0L

    /**
     * Android keeps a last known location only once some app has asked for one, so a new phone (or
     * a freshly flashed one) had none and Home said "No location yet" for ever (#134). Ask for one
     * coarse fix, network first, at most every 15 minutes while there's none, waiting up to 15 s.
     */
    @SuppressLint("MissingPermission")
    private fun freshFix(lm: LocationManager): android.location.Location? {
        val now = System.currentTimeMillis()
        if (now - lastFixTry < 15 * 60_000L) return null
        lastFixTry = now
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        val got = java.util.concurrent.atomic.AtomicReference<android.location.Location?>()
        val done = java.util.concurrent.CountDownLatch(1)
        val cancel = android.os.CancellationSignal()
        runCatching {
            lm.getCurrentLocation(provider, cancel, java.util.concurrent.Executors.newSingleThreadExecutor()) { got.set(it); done.countDown() }
        }.onFailure { return null }
        if (!done.await(15, java.util.concurrent.TimeUnit.SECONDS)) cancel.cancel()
        return got.get()
    }

    @SuppressLint("MissingPermission")
    private fun fetchWeather(): JSONObject? {
        val lm = context.getSystemService(LocationManager::class.java)
        val loc = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: freshFix(lm) ?: return null
        // Rounded to ~1 km: weather doesn't need more, and less leaves the phone.
        val lat = "%.2f".format(Locale.US, loc.latitude); val lon = "%.2f".format(Locale.US, loc.longitude)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code" +
            "&hourly=precipitation_probability&daily=temperature_2m_max,temperature_2m_min&forecast_days=2&timezone=auto"
        val outcome: String
        val body = try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.inputStream.bufferedReader().use { it.readText() }.also { outcome = "allowed" }
        } catch (e: Exception) {
            audit.record(AuditEntry(System.currentTimeMillis(), "kiln", "home.weather", "net:api.open-meteo.com", "failed", "Weather for Home — ${e.message}"))
            return null
        }
        audit.record(AuditEntry(System.currentTimeMillis(), "kiln", "home.weather", "net:api.open-meteo.com", outcome, "Weather for Home (location rounded to ~1 km)"))
        val o = JSONObject(body)
        val cur = o.getJSONObject("current")
        val hours = o.getJSONObject("hourly")
        val times = hours.getJSONArray("time"); val rain = hours.getJSONArray("precipitation_probability")
        val nowIso = cur.getString("time").take(13)
        var rainAt: String? = null
        var seen = 0
        for (k in 0 until times.length()) {
            val t = times.getString(k)
            if (t.take(13) < nowIso) continue
            if (++seen > 12) break
            if (!rain.isNull(k) && rain.getInt(k) >= 50) { rainAt = t.substring(11, 16); break }
        }
        val daily = o.getJSONObject("daily")
        val hi = daily.getJSONArray("temperature_2m_max").getDouble(0).toInt(); val lo = daily.getJSONArray("temperature_2m_min").getDouble(0).toInt()
        val next = rainAt?.let { "Rain from " + time.format(java.text.SimpleDateFormat("HH:mm", Locale.US).parse(it)!!) } ?: "H $hi° · L $lo°"
        val place = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.let { it.locality ?: it.subAdminArea }
        }.getOrNull() ?: ""
        val w = JSONObject().put("at", System.currentTimeMillis()).put("temp", cur.getDouble("temperature_2m").toInt())
            .put("sky", sky(cur.getInt("weather_code"))).put("next", next).put("place", place)
        settings.weatherCache = w.toString()
        return w
    }

    /** WMO weather codes in a word or two. */
    private fun sky(code: Int) = when (code) {
        0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Cloudy"
        45, 48 -> "Fog"; in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"
        in 80..82 -> "Showers"; 85, 86 -> "Snow showers"; in 95..99 -> "Thunder"
        else -> ""
    }
}
