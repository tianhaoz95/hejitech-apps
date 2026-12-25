package com.hejitech.kiln.ui

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * How large Origami draws itself (Settings → Look → Size): below 100% more fits on one screen,
 * above it everything is bigger. It scales the shell's density (Home's widgets, cards, sheets,
 * Settings, the lock screen) and plugin pages' text. Kept in device-protected storage so the lock
 * screen can read it before the first unlock.
 */
object UiScale {
    const val MIN = 0.8f
    const val MAX = 1.2f
    val value = MutableStateFlow(1f)
    @Volatile private var loaded = false

    private fun prefs(context: Context) =
        context.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("look", Context.MODE_PRIVATE)

    fun load(context: Context): Float {
        if (!loaded) { value.value = prefs(context).getFloat("scale", 1f).coerceIn(MIN, MAX); loaded = true }
        return value.value
    }

    fun set(context: Context, scale: Float) {
        val s = (Math.round(scale * 20) / 20f).coerceIn(MIN, MAX) // steps of 5%
        prefs(context).edit().putFloat("scale", s).apply()
        value.value = s
    }
}
