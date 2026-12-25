package com.hejitech.kiln.home

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** The phone widgets Kiln draws itself at the top of Home, in Home's order. */
enum class Fixed(val label: String, val note: String) {
    Event("Next event", "From your calendar"),
    Weather("Weather", "Hourly, from your rough location"),
    Messages("Messages", "Unread texts"),
    Battery("Battery", "Charge and whether it's charging"),
}

/** What the person chose in Edit Home: which phone widgets, which plugins, and when each plugin was last opened. */
data class HomeChoices(
    val fixed: Set<Fixed> = Fixed.entries.toSet(),
    val hidden: Set<String> = emptySet(),
    val opened: Map<String, Long> = emptyMap(),
)

class HomeSettings(context: Context) {
    private val prefs = context.getSharedPreferences("kiln-home", Context.MODE_PRIVATE)
    private val _choices = MutableStateFlow(load())
    val choices: StateFlow<HomeChoices> = _choices.asStateFlow()

    private fun load(): HomeChoices {
        val fixed = prefs.getStringSet("fixed", null)?.mapNotNull { n -> Fixed.entries.firstOrNull { it.name == n } }?.toSet()
        val opened = runCatching { JSONObject(prefs.getString("opened", "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getLong(it) } } }.getOrDefault(emptyMap())
        return HomeChoices(fixed ?: Fixed.entries.toSet(), prefs.getStringSet("hidden", emptySet())!!.toSet(), opened)
    }

    private fun update(f: (HomeChoices) -> HomeChoices) {
        val c = f(_choices.value)
        _choices.value = c
        prefs.edit()
            .putStringSet("fixed", c.fixed.map { it.name }.toSet())
            .putStringSet("hidden", c.hidden)
            .putString("opened", JSONObject(c.opened.mapValues { it.value }).toString())
            .apply()
    }

    fun setFixed(w: Fixed, on: Boolean) = update { it.copy(fixed = if (on) it.fixed + w else it.fixed - w) }
    fun setShown(pluginId: String, on: Boolean) = update { it.copy(hidden = if (on) it.hidden - pluginId else it.hidden + pluginId) }
    fun opened(pluginId: String) = update { it.copy(opened = it.opened + (pluginId to System.currentTimeMillis())) }
    fun forget(pluginId: String) = update { it.copy(hidden = it.hidden - pluginId, opened = it.opened - pluginId) }

    /** The last weather answer, so Home shows it straight away and asks open-meteo at most hourly. */
    var weatherCache: String?
        get() = prefs.getString("weather", null)
        set(v) { prefs.edit().putString("weather", v).apply() }
}
