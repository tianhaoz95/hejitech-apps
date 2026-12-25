package com.hejitech.kiln.assist

import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.util.Log
import com.hejitech.kiln.KilnApp
import com.hejitech.kiln.ui.MainActivity
import java.io.File

/**
 * Origami as Android's digital assistant (decision #98): the same on a Play install the person picks
 * it for (Settings → Default apps → Digital assistant) and on Origami's image, which picks it.
 * Long-pressing Home or Power opens the conversation, listening, with what was on screen attached
 * (its text, and a screenshot), so "what's this?" and "reply to this" just work.
 */
class OrigamiAssistService : VoiceInteractionService()

class OrigamiAssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = OrigamiAssistSession(this)
}

/** What the person was looking at when they asked, for the conversation's next message. */
data class AssistHandoff(val text: String?, val app: String?, val screenshot: File?)

class OrigamiAssistSession(context: Context) : VoiceInteractionSession(context) {
    private var text: String? = null
    private var app: String? = null
    private var shot: File? = null
    private var waitingForShot = false
    private var waitingForText = false
    private var sent = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        sent = false; text = null; app = null; shot = null
        waitingForText = showFlags and SHOW_WITH_ASSIST != 0
        waitingForShot = showFlags and SHOW_WITH_SCREENSHOT != 0
        // Android sends the screen's text and picture shortly after; don't keep the person waiting on them.
        handler.postDelayed({ open() }, if (waitingForText || waitingForShot) 1200 else 0)
    }

    override fun onHandleAssist(state: AssistState) {
        val s = state.assistStructure
        if (s != null && state.isFocused) {
            app = s.activityComponent?.packageName?.let { pkg ->
                runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            }
            text = screenText(s).takeIf { it.isNotBlank() }
        }
        if (state.index == state.count - 1) { waitingForText = false; maybeOpen() }
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        if (screenshot != null) shot = runCatching {
            File(context.cacheDir, "assist-${System.currentTimeMillis()}.jpg").also { f ->
                f.outputStream().use { screenshot.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
        }.getOrNull()
        waitingForShot = false
        maybeOpen()
    }

    private fun maybeOpen() { if (!waitingForText && !waitingForShot) open() }

    private fun open() {
        if (sent) return
        sent = true
        handler.removeCallbacksAndMessages(null)
        val kilnApp = context.applicationContext as KilnApp
        // Before the first unlock the person's storage is closed: listen without the screen.
        if (kilnApp.ready && (text != null || shot != null)) kilnApp.kiln.assistHandoff.value = AssistHandoff(text, app, shot)
        else shot?.delete()
        runCatching {
            startAssistantActivity(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_ASSIST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }.onFailure { Log.w("KilnAssist", "couldn't open the conversation", it) }
        hide()
    }

    companion object {
        /** The words on screen, top to bottom, without repeats; at most ~8,000 characters. */
        fun screenText(s: AssistStructure): String {
            val seen = LinkedHashSet<String>()
            fun walk(n: AssistStructure.ViewNode) {
                if (n.visibility == android.view.View.VISIBLE) {
                    n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { seen += it }
                    for (i in 0 until n.childCount) walk(n.getChildAt(i))
                }
            }
            for (w in 0 until s.windowNodeCount) walk(s.getWindowNodeAt(w).rootViewNode)
            val out = StringBuilder()
            for (t in seen) { if (out.length + t.length > 8000) break; out.append(t).append('\n') }
            return out.toString().trim()
        }
    }
}
