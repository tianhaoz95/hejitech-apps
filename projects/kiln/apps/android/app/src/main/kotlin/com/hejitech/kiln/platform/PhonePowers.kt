package com.hejitech.kiln.platform

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.telephony.TelephonyManager
import com.hejitech.kiln.BuildConfig
import com.hejitech.kiln.core.platform.Edition
import com.hejitech.kiln.core.platform.Powers
import com.hejitech.kiln.core.platform.Role
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Reads [Powers] off this phone (decision #98): which default-app roles Origami holds, which of the
 * image's privileged permissions it was granted, whether there's a phone line. Re-read whenever
 * Origami comes to the front (a role may have changed in Android's settings meanwhile).
 */
class PhonePowers(private val context: Context) {
    private val _now = MutableStateFlow(read())
    val now: StateFlow<Powers> = _now

    fun refresh(): Powers = read().also { _now.value = it }

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun read(): Powers {
        val pm = context.packageManager
        val rm = context.getSystemService(RoleManager::class.java)
        val tm = context.getSystemService(TelephonyManager::class.java)
        val offered = Role.entries.filter { runCatching { rm?.isRoleAvailable(it.android) == true }.getOrDefault(false) }.toSet()
        val held = offered.filter { runCatching { rm?.isRoleHeld(it.android) == true }.getOrDefault(false) }.toSet()
        val system = context.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
        return Powers(
            edition = Edition.of(BuildConfig.EDITION),
            systemApp = system,
            phoneLine = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING) && tm?.isVoiceCapable == true,
            textLine = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING) && tm?.isSmsCapable == true,
            telecom = pm.hasSystemFeature(PackageManager.FEATURE_TELECOM),
            roles = held,
            offered = offered,
            callAudio = granted("android.permission.CAPTURE_AUDIO_OUTPUT"),
            hotwordSource = granted("android.permission.CAPTURE_AUDIO_HOTWORD"),
            systemLook = system && granted("android.permission.CHANGE_OVERLAY_PACKAGES"),
            backgroundStart = granted("android.permission.START_ACTIVITIES_FROM_BACKGROUND"),
        )
    }

    companion object {
        /**
         * How the person makes Origami the default for [role]: Android's own sheet where it has one;
         * the assistant has none (Android asks the person to pick it in its settings).
         */
        fun request(context: Context, role: Role): Intent? {
            val rm = context.getSystemService(RoleManager::class.java) ?: return null
            if (role == Role.ASSISTANT) return Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            if (!rm.isRoleAvailable(role.android) || rm.isRoleHeld(role.android)) return null
            return rm.createRequestRoleIntent(role.android)
        }
    }
}
