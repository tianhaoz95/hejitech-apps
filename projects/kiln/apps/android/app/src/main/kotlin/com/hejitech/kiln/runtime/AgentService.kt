package com.hejitech.kiln.runtime

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.hejitech.kiln.R
import com.hejitech.kiln.broker.PhoneActions

/**
 * A foreground service with one job: keep Kiln's process (and with it the node process running
 * dsh) alive while the screen is off, so the agent can finish what it was asked and alarms and
 * approvals keep working. On the Kiln system image the app is persistent and doesn't need it.
 */
class AgentService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        PhoneActions.ensureChannels(this)
        val n = NotificationCompat.Builder(this, PhoneActions.CHANNEL_KILN)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Origami is running")
            .setContentText("The agent is ready")
            .setContentIntent(PhoneActions.openKiln(this))
            .setOngoing(true)
            .setSilent(true)
            .build()
        ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        return START_STICKY
    }
}
