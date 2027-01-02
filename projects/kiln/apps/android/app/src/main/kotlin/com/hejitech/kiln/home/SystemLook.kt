package com.hejitech.kiln.home

import android.app.UiModeManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import com.hejitech.kiln.core.look.SystemPalette

/**
 * The rest of the OS in Origami's colours (decision #49). Android 14 colours SystemUI (the
 * notification shade, quick settings) and Settings from one generated palette, normally seeded by
 * the wallpaper. Origami seeds it instead: neutrals from its sky blue, the accent from its coral,
 * and turns the system's dark mode on or off with its own Light/Dark choice, so one switch themes
 * everything. Only on our image (WRITE_SECURE_SETTINGS, MODIFY_DAY_NIGHT_MODE); a phone keeps its own.
 */
object SystemLook {
    /** The seed for Android's palette generator ("preset", TONAL_SPOT): Origami's architectural neutral slate. */
    const val NEUTRAL_SEED = "52525B"
    private const val KEY = "theme_customization_overlay_packages"

    private fun system(c: Context) = c.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
    private fun has(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /**
     * Origami's colours on the whole OS. Android 14 makes every system colour from one seed, and
     * Origami is two (blue paper, coral), so: the seed is Origami's blue (whatever we don't cover
     * stays cool), and on top of SystemUI's generated palette Origami registers its own fabricated
     * overlay on `android` with [SystemPalette]'s exact ramps and tokens. SystemUI re-makes its
     * overlay when the seed setting changes, which would put it above ours: we re-register after.
     * Needs CHANGE_OVERLAY_PACKAGES and the hidden-API allowance (both from the image's sysconfig).
     */
    fun applyPalette(c: Context) {
        if (!system(c) || !has(c, android.Manifest.permission.WRITE_SECURE_SETTINGS)) return
        runCatching {
            val now = Settings.Secure.getString(c.contentResolver, KEY).orEmpty()
            if (!now.contains("\"$NEUTRAL_SEED\"")) {
                val json = org.json.JSONObject()
                    .put("android.theme.customization.color_source", "preset")
                    .put("android.theme.customization.theme_style", "TONAL_SPOT")
                    .put("android.theme.customization.system_palette", NEUTRAL_SEED)
                    .put("android.theme.customization.accent_color", NEUTRAL_SEED)
                    .put("_applied_timestamp", System.currentTimeMillis())
                Settings.Secure.putString(c.contentResolver, KEY, json.toString())
            }
        }.onFailure { Log.w(TAG, "seed", it) }
        registerOverlay(c)
        // At boot SystemUI applies its own palette after Origami starts, and its commit lands on top:
        // register again once it has settled.
        android.os.Handler(android.os.Looper.getMainLooper()).let { h ->
            h.postDelayed({ registerOverlay(c) }, 8_000)
            h.postDelayed({ registerOverlay(c) }, 30_000)
        }
        if (!watching) {
            watching = true
            val h = android.os.Handler(android.os.Looper.getMainLooper())
            c.contentResolver.registerContentObserver(Settings.Secure.getUriFor(KEY), false, object : android.database.ContentObserver(h) {
                override fun onChange(selfChange: Boolean) { h.postDelayed({ registerOverlay(c) }, 2500) }
            })
        }
    }

    @Volatile private var watching = false

    /** (Re-)registers and enables Origami's palette overlay; registering again moves it to the top. */
    fun registerOverlay(c: Context) {
        if (!has(c, "android.permission.CHANGE_OVERLAY_PACKAGES")) { Log.i(TAG, "no CHANGE_OVERLAY_PACKAGES: palette left to SystemUI"); return }
        runCatching {
            val res = android.content.res.Resources.getSystem()
            // FabricatedOverlay.Builder(owner, name, target) is hidden; the public constructor leaves the
            // owner blank (it's for self-targeting overlays) and system_server refuses that.
            val fb = Class.forName("android.content.om.FabricatedOverlay\$Builder")
            val builder = fb.getConstructor(String::class.java, String::class.java, String::class.java).newInstance(c.packageName, OVERLAY, "android")
            val set = fb.getMethod("setResourceValue", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            var n = 0
            SystemPalette.colors().forEach { (name, argb) ->
                // Only names this Android has: an unknown one fails the whole overlay.
                if (res.getIdentifier(name, "color", "android") != 0) {
                    set.invoke(builder, "android:color/$name", android.util.TypedValue.TYPE_INT_COLOR_ARGB8, argb); n++
                }
            }
            val fo = fb.getMethod("build").invoke(builder) as android.content.om.FabricatedOverlay
            val om = c.getSystemService(android.content.om.OverlayManager::class.java)
            val user = android.os.Process.myUserHandle()
            val userId = user.hashCode()
            // OverlayManagerTransaction.Builder is hidden (allowed by the image's sysconfig): unregister,
            // register, enable, in one commit.
            val bc = Class.forName("android.content.om.OverlayManagerTransaction\$Builder")
            val b = bc.getDeclaredConstructor().newInstance()
            bc.getMethod("unregisterFabricatedOverlay", android.content.om.OverlayIdentifier::class.java).invoke(b, fo.identifier)
            om.commit(bc.getMethod("build").invoke(b) as android.content.om.OverlayManagerTransaction)
            val b2 = bc.getDeclaredConstructor().newInstance()
            bc.getMethod("registerFabricatedOverlay", android.content.om.FabricatedOverlay::class.java).invoke(b2, fo)
            bc.getMethod("setEnabled", android.content.om.OverlayIdentifier::class.java, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(b2, fo.identifier, true, userId)
            om.commit(bc.getMethod("build").invoke(b2) as android.content.om.OverlayManagerTransaction)
            Log.i(TAG, "palette overlay registered ($n colours)")
        }.onFailure { Log.w(TAG, "palette overlay", it) }
    }

    private const val OVERLAY = "origami_palette"

    /** Origami's Light/Dark choice for the whole OS; "System" leaves Android's own setting alone. */
    fun applyMode(c: Context, mode: String) {
        if (!system(c) || !has(c, "android.permission.MODIFY_DAY_NIGHT_MODE")) return
        val night = when (mode) { "Light" -> UiModeManager.MODE_NIGHT_NO; "Dark" -> UiModeManager.MODE_NIGHT_YES; else -> return }
        runCatching {
            val ui = c.getSystemService(UiModeManager::class.java)
            if (ui.nightMode != night) ui.nightMode = night
        }.onFailure { Log.w(TAG, "night mode", it) }
    }

    private const val TAG = "KilnLook"
}
