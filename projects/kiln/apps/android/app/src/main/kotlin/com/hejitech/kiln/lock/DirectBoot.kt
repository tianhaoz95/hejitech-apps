package com.hejitech.kiln.lock

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.UserManager
import com.hejitech.kiln.core.lock.LockSource
import java.text.DateFormat
import java.util.Date

/**
 * Before the first unlock after a restart (decision #46). Android keeps the person's storage
 * (credential-encrypted) closed until then, so Origami can't start: no settings, plugins, calendar
 * or texts. Its lock screen still draws, from device-protected storage, which holds only two
 * switches mirrored from Settings (theme, lock screen on/off), and from what Android gives anyone:
 * the clock, the next alarm, the battery. Nothing personal is copied there.
 */
object DirectBoot {
    fun unlocked(c: Context): Boolean = c.getSystemService(UserManager::class.java).isUserUnlocked

    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences("before-unlock", Context.MODE_PRIVATE)

    fun theme(c: Context): String = prefs(c).getString("theme", "System") ?: "System"
    fun lockEnabled(c: Context): Boolean = prefs(c).getBoolean("lock", true)
    fun mirror(c: Context, theme: String? = null, lock: Boolean? = null) {
        prefs(c).edit().apply { theme?.let { putString("theme", it) }; lock?.let { putBoolean("lock", it) } }.apply()
    }

    /** What the lock screen can show before the first unlock. */
    fun sources(c: Context): List<LockSource> {
        val out = mutableListOf<LockSource>()
        c.getSystemService(AlarmManager::class.java).nextAlarmClock?.let { a ->
            out += LockSource("fact:alarm", "alarm", "Alarm", DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(a.triggerTime)), "Next alarm")
        }
        c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { b ->
            val pct = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val charging = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (pct >= 0) out += LockSource("fact:battery", "bolt", "Battery", "$pct%", if (charging) "Charging" else "", progress = pct, urgent = pct <= 15 && !charging)
        }
        return out
    }
}

/**
 * Starts Origami's process at boot, before the first unlock (LOCKED_BOOT_COMPLETED reaches only
 * direct-boot-aware receivers): KilnApp then shows the lock screen. Nothing else runs here.
 */
class LockedBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {}
}
