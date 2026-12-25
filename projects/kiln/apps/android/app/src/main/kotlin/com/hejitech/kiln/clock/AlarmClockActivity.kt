package com.hejitech.kiln.clock

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.widget.Toast
import com.hejitech.kiln.core.clock.Alarm
import com.hejitech.kiln.ui.MainActivity
import java.text.DateFormat
import java.util.Date

/**
 * Android's clock intents (decision #99), so other apps and assistants can use Origami's alarms:
 * set an alarm or a timer, show the alarms, stop or snooze the ringing one. No UI of its own: it
 * acts, says so in a toast, and opens the Alarms view only when asked to show it (or a caller didn't
 * ask to skip the UI).
 */
class AlarmClockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { handle(intent) }.onFailure { Toast.makeText(this, it.message ?: "Couldn't do that", Toast.LENGTH_LONG).show() }
        finish()
    }

    private fun by(): String = referrer?.host ?: "another app"

    private fun handle(i: Intent) {
        val skip = i.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        when (i.action) {
            AlarmClock.ACTION_SET_ALARM -> {
                if (!i.hasExtra(AlarmClock.EXTRA_HOUR)) { showAlarms(); return }
                val h = i.getIntExtra(AlarmClock.EXTRA_HOUR, 7).coerceIn(0, 23)
                val m = i.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).coerceIn(0, 59)
                // Android counts days from Sunday = 1; Origami from Monday = 1.
                val days = i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().map { if (it == 1) 7 else it - 1 }.filter { it in 1..7 }.toSet()
                val a = Alarms.add(this, Alarm(0, h, m, days = days, label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().take(100), by = by()))
                val at = Alarms.next(a)
                Toast.makeText(this, "Alarm set for ${at?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(Alarms.epoch(it))) } ?: a.time}", Toast.LENGTH_SHORT).show()
                if (!skip) showAlarms()
            }
            AlarmClock.ACTION_SET_TIMER -> {
                val secs = i.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
                if (secs <= 0) { showAlarms(); return }
                val at = System.currentTimeMillis() + secs * 1000L
                val t = Alarms.local(at)
                Alarms.add(this, Alarm(0, t.hour, t.minute, label = i.getStringExtra(AlarmClock.EXTRA_MESSAGE)?.take(100) ?: "Timer", exact = at, by = by()))
                Toast.makeText(this, "Timer set: rings at ${DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(at))}", Toast.LENGTH_SHORT).show()
            }
            AlarmClock.ACTION_DISMISS_ALARM, AlarmClock.ACTION_DISMISS_TIMER -> AlarmRinging.stop(this, snooze = false)
            AlarmClock.ACTION_SNOOZE_ALARM -> AlarmRinging.stop(this, snooze = true)
            else -> showAlarms()
        }
    }

    private fun showAlarms() = startActivity(Intent(this, MainActivity::class.java).putExtra("screen", "alarms").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
