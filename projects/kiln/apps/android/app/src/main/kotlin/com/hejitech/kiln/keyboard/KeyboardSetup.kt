package com.hejitech.kiln.keyboard

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager

/** Whether Origami Keyboard is on, and making it the system's keyboard on the image (decision #54). */
object KeyboardSetup {
    fun id(c: Context) = ComponentName(c, OrigamiKeyboard::class.java).flattenToShortString()

    fun enabled(c: Context): Boolean =
        c.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.id == id(c) }

    /** No other keyboard is installed (the Origami image, decision #55). */
    fun onlyKeyboard(c: Context): Boolean =
        c.getSystemService(InputMethodManager::class.java).inputMethodList.all { it.id == id(c) }

    fun isDefault(c: Context): Boolean =
        Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) == id(c)

    /** Android's list of keyboards, to turn it on (a phone), or the picker once it's on. */
    fun open(c: Context) {
        if (enabled(c)) c.getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        else c.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * On the image: Origami Keyboard on and chosen, once per device (a device-protected flag). It is
     * the image's only keyboard (decision #55), so Android would pick it anyway; this makes it so at
     * once, before any field asks. A phone (not a system app, no WRITE_SECURE_SETTINGS) is left to
     * the person.
     */
    fun makeDefaultOnce(c: Context) {
        if (c.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0) return
        if (c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return
        val prefs = c.createDeviceProtectedStorageContext().getSharedPreferences("keyboard", Context.MODE_PRIVATE)
        if (prefs.getBoolean("defaulted", false)) return
        runCatching {
            val r = c.contentResolver
            val me = id(c)
            val on = Settings.Secure.getString(r, Settings.Secure.ENABLED_INPUT_METHODS).orEmpty()
            if (on.split(':').none { it.substringBefore(';') == me }) {
                Settings.Secure.putString(r, Settings.Secure.ENABLED_INPUT_METHODS, if (on.isEmpty()) me else "$on:$me")
            }
            Settings.Secure.putString(r, Settings.Secure.DEFAULT_INPUT_METHOD, me)
            prefs.edit().putBoolean("defaulted", true).apply()
            Log.i("KilnKeyboard", "Origami Keyboard is the system keyboard")
        }.onFailure { Log.w("KilnKeyboard", "couldn't make Origami Keyboard the default", it) }
    }
}
