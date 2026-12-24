package com.hejitech.kiln.broker

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/** One answer the person can give on an approval sheet. */
data class Choice(val id: String, val label: String, val primary: Boolean = false, val destructive: Boolean = false)

/** An optional switch on the sheet ("Show on Home"); its [value] is read once the person answers. */
class Toggle(val label: String, initial: Boolean) {
    @Volatile var value: Boolean = initial
}

/**
 * A question for the person, shown on the system approval sheet: drawn by Kiln itself, outside
 * every web surface, so a plugin can never draw a fake one.
 */
data class Approval(
    val id: Long,
    /** "Kiln agent" or the plugin's name. */
    val who: String,
    val title: String,
    val details: List<String>,
    val choices: List<Choice>,
    val deferred: CompletableDeferred<String?>,
    val toggle: Toggle? = null,
)

/** Queue of pending approvals. The broker suspends in [ask] until the person answers (or 10 minutes pass). */
class Approvals {
    private val seq = AtomicLong(1)
    private val _pending = MutableStateFlow<List<Approval>>(emptyList())
    val pending: StateFlow<List<Approval>> = _pending.asStateFlow()

    suspend fun ask(who: String, title: String, details: List<String>, choices: List<Choice>, toggle: Toggle? = null): String? {
        val a = Approval(seq.getAndIncrement(), who, title, details, choices, CompletableDeferred(), toggle)
        _pending.update { it + a }
        onAsk?.invoke(a)
        return try {
            withTimeoutOrNull(10 * 60 * 1000L) { a.deferred.await() }
        } finally {
            _pending.update { list -> list.filterNot { it.id == a.id } }
            onSettled?.invoke(_pending.value)
        }
    }

    fun answer(id: Long, choiceId: String?) {
        _pending.value.firstOrNull { it.id == id }?.deferred?.complete(choiceId)
    }

    /** Lets the app raise a notification when a question arrives while the screen is off. */
    var onAsk: ((Approval) -> Unit)? = null

    /** After a question is answered, withdrawn or times out, with the ones still waiting. */
    var onSettled: ((List<Approval>) -> Unit)? = null
}
