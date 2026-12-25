package com.hejitech.kiln.keyboard

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.hejitech.kiln.KilnApp
import com.hejitech.kiln.core.keyboard.EnterAction
import com.hejitech.kiln.core.keyboard.Layer
import com.hejitech.kiln.core.keyboard.ShiftState
import com.hejitech.kiln.core.keyboard.Typing
import com.hejitech.kiln.voice.DictationState
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Origami Keyboard (decision #54): the system keyboard on the Origami image, and one a phone can
 * choose. Letters, symbols and Origami's voice, whose words stream into the field as they are
 * spoken (the same on-device speech model as the ask bar). Direct-boot aware, so it types a
 * password before the first unlock; voice waits until then.
 */
class OrigamiKeyboard : InputMethodService(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private val scope = MainScope()
    private var voiceJob: Job? = null

    // What the keyboard shows, read by KeyboardUi.
    var layer by mutableStateOf(Layer.Letters)
    var shift by mutableStateOf(ShiftState.Off)
    var enter by mutableStateOf(EnterAction.Newline)
    /** Voice is offered: Origami is running (after the first unlock) and this isn't a password. */
    var voiceAllowed by mutableStateOf(false)
    /** This keyboard owns the microphone now. */
    var listening by mutableStateOf(false)
    var finishing by mutableStateOf(false)
    /** Split keys (wide screens only, KeyboardUi): the person's choice, kept across fields and restarts. */
    var split by mutableStateOf(false)

    private val prefs by lazy { createDeviceProtectedStorageContext().getSharedPreferences("keyboard", MODE_PRIVATE) }

    fun toggleSplit() {
        split = !split
        prefs.edit().putBoolean("split", split).apply()
    }

    private var lastShiftTap = 0L
    private var lastWasSpace = false
    private var multiline = false

    private val app get() = application as KilnApp

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        split = prefs.getBoolean("split", false)
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeViewModelStoreOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply { setContent { KeyboardUi(this@OrigamiKeyboard) } }
    }

    /** A tablet in landscape would otherwise get Android's full-screen editing box. */
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val password = cls == InputType.TYPE_CLASS_TEXT && variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        ) || cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        voiceAllowed = !password && app.ready
        layer = if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) Layer.Symbols else Layer.Letters
        multiline = cls == InputType.TYPE_CLASS_TEXT && info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        enter = enterAction(info)
        if (!restarting) shift = ShiftState.Off
        lastWasSpace = false
        mirror.start(info.initialSelStart, info.initialSelEnd, info.getInitialTextBeforeCursor(8, 0)?.toString())
        // From what the editor said when it connected: a query now would block (see autoShift).
        if (shift != ShiftState.Locked && layer == Layer.Letters)
            shift = if (info.inputType != 0 && info.initialCapsMode != 0) ShiftState.Once else ShiftState.Off
        autoShift() // Compose leaves initialCapsMode at 0: the field's own answer follows
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        if (listening) cancelVoice()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        mirror.moved(newSelStart, newSelEnd)
        if (!listening) autoShift()
    }

    override fun onDestroy() {
        if (listening) cancelVoice()
        registry.currentState = Lifecycle.State.DESTROYED
        store.clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun enterAction(info: EditorInfo): EnterAction {
        if (multiline || info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EnterAction.Newline
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> EnterAction.Go
            EditorInfo.IME_ACTION_SEARCH -> EnterAction.Search
            EditorInfo.IME_ACTION_SEND -> EnterAction.Send
            EditorInfo.IME_ACTION_NEXT -> EnterAction.Next
            EditorInfo.IME_ACTION_DONE -> EnterAction.Done
            EditorInfo.IME_ACTION_PREVIOUS -> EnterAction.Previous
            else -> EnterAction.Newline
        }
    }

    /** A capital where the field asks for one (its own capitalization flags, at a sentence start). */
    /**
     * Shift for the next letter, from the editor's caps mode. The keyboard runs in Origami's process,
     * so a blocking query on the main thread stalls a WebView editor, which answers on that same
     * thread, until Android gives up after 2 s (#78): the query runs on [queries] and the answer
     * comes back to the main thread, unless something changed shift meanwhile.
     */
    private fun autoShift() {
        if (shift == ShiftState.Locked || layer != Layer.Letters) return
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        if (info.inputType == 0) { shift = ShiftState.Off; return }
        val asked = ++shiftAsk
        queries.execute {
            val caps = runCatching { ic.getCursorCapsMode(info.inputType) }.getOrDefault(0)
            main.post {
                if (asked != shiftAsk || shift == ShiftState.Locked || layer != Layer.Letters) return@post
                shift = if (caps != 0) ShiftState.Once else ShiftState.Off
            }
        }
    }
    private var shiftAsk = 0
    private val mirror = com.hejitech.kiln.core.keyboard.EditorMirror()
    private val queries = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "origami-keyboard-ic").apply { isDaemon = true } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    // --- keys ---

    fun type(text: String) {
        val ic = currentInputConnection ?: return
        val out = Typing.output(text, if (layer == Layer.Letters) shift else ShiftState.Off)
        ic.commitText(out, 1)
        mirror.committed(out)
        lastWasSpace = false
        if (layer == Layer.Letters) { shiftAsk++; shift = Typing.afterLetter(shift) }
        // After a sentence end on the symbols page, go back to letters, as phones do.
        if (layer != Layer.Letters && text == "'") layer = Layer.Letters
        autoShift()
    }

    /** A chosen accent from a long press: typed as shown (it's already in the right case). */
    fun typeExact(text: String) {
        currentInputConnection?.commitText(text, 1)
        mirror.committed(text)
        lastWasSpace = false
        if (layer == Layer.Letters) { shiftAsk++; shift = Typing.afterLetter(shift) }
        autoShift()
    }

    fun space() {
        val ic = currentInputConnection ?: return
        val swap = if (lastWasSpace) mirror.before?.let { Typing.doubleSpace(it) } else null
        if (swap != null) {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(swap.first, 0)
            ic.commitText(swap.second, 1)
            ic.endBatchEdit()
            mirror.deleted(swap.first); mirror.committed(swap.second)
            lastWasSpace = false
        } else {
            ic.commitText(" ", 1)
            mirror.committed(" ")
            lastWasSpace = true
        }
        if (layer != Layer.Letters) layer = Layer.Letters
        autoShift()
    }

    fun backspace() {
        val ic = currentInputConnection ?: return
        lastWasSpace = false
        when {
            mirror.hasSelection -> ic.commitText("", 1)
            // Nothing before the cursor: send a real Delete key, as other keyboards do. An editor that
            // keeps no text of its own (the Terminal plugin's xterm.js, #148) only sees that.
            ic.getTextBeforeCursor(1, 0).isNullOrEmpty() -> sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_DEL)
            else -> ic.deleteSurroundingTextInCodePoints(1, 0)
        }
        mirror.deleted(1)
        autoShift()
    }

    fun enterKey() {
        val ic = currentInputConnection ?: return
        lastWasSpace = false
        val info = currentInputEditorInfo
        if (enter == EnterAction.Newline || info == null) {
            ic.commitText("\n", 1)
            autoShift()
        } else {
            ic.performEditorAction(info.imeOptions and EditorInfo.IME_MASK_ACTION)
        }
    }

    fun shiftKey() {
        val now = System.currentTimeMillis()
        shiftAsk++
        shift = Typing.tapShift(shift, doubleTap = now - lastShiftTap < 350)
        lastShiftTap = now
    }

    fun toLayer(l: Layer) { layer = l; if (l == Layer.Letters) autoShift() }

    fun hide() = requestHideSelf(0)

    // --- voice ---

    /** Starts Origami's dictation; the words go into the field as composing text while it listens. */
    fun startVoice() {
        if (!voiceAllowed || listening || !app.ready) return
        val d = app.kiln.dictation
        if (d.state.value is DictationState.Recording) return // another panel has the microphone
        listening = true
        val before = mirror.before ?: if (mirror.selStart == 0) "" else "x" // unknown: a space keeps words apart
        val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        d.start(OWNER)
        voiceJob = scope.launch {
            d.state.collectLatest { s ->
                when {
                    s is DictationState.Recording && s.owner == OWNER -> currentInputConnection?.setComposingText(if (s.text.isBlank()) "" else lead + s.text, 1)
                    s is DictationState.Failed && s.owner == OWNER -> { currentInputConnection?.setComposingText("", 1); currentInputConnection?.finishComposingText(); listening = false; d.dismiss() }
                }
            }
        }
        pendingLead = lead
    }
    private var pendingLead = ""

    /** ✓: the finished words (with Origami's extra passes, decision #40) replace the live ones. */
    fun finishVoice() {
        if (!listening || finishing) return
        finishing = true
        scope.launch {
            val text = runCatching { app.kiln.dictation.finish() }.getOrDefault("")
            voiceJob?.cancel()
            val ic = currentInputConnection
            if (text.isBlank()) { ic?.setComposingText("", 1); ic?.finishComposingText() }
            else ic?.commitText(pendingLead + text, 1)
            finishing = false; listening = false
            autoShift()
        }
    }

    /** ✕: drops what was heard. */
    fun cancelVoice() {
        voiceJob?.cancel()
        if (app.ready) app.kiln.dictation.cancel()
        currentInputConnection?.let { it.setComposingText("", 1); it.finishComposingText() }
        listening = false; finishing = false
    }

    private companion object { const val OWNER = "keyboard" }
}
