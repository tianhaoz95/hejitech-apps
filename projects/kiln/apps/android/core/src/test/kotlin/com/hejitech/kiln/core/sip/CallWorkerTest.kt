package com.hejitech.kiln.core.sip

import com.hejitech.kiln.core.sip.CallWorker.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallWorkerTest {
    private fun stream(text: String, step: Int): List<Event> {
        val r = CallWorker.Reader()
        val out = mutableListOf<Event>()
        text.chunked(step).forEach { out += r.feed(it) }
        return out + r.finish()
    }

    @Test fun sentencesComeOutAsTheyFinish() {
        val r = CallWorker.Reader()
        assertEquals(emptyList<Event>(), r.feed("SAY: Hi Maria, I'm calling to mov"))
        assertEquals(listOf(Event.Say("Hi Maria, I'm calling to move an appointment.")), r.feed("e an appointment. Is Tues"))
        assertEquals(listOf(Event.Say("Is Tuesday open?")), r.feed("day open?") + r.finish())
    }

    @Test fun sameEventsWhateverTheChunks() {
        val reply = "SAY: Great, so that's Tuesday, December 29 at 2.30 p.m. with Dr. Lee. Is that right?\nKEYS: 2#\nASK: They also offer Thursday at 9. Better?\nDONE: Moved to Tuesday at 2:30."
        val want = listOf(
            Event.Say("Great, so that's Tuesday, December 29 at 2.30 p.m. with Dr. Lee."),
            Event.Say("Is that right?"),
            Event.Keys("2#"),
            Event.Ask("They also offer Thursday at 9. Better?"),
            Event.Done("Moved to Tuesday at 2:30."),
        )
        for (step in listOf(1, 2, 3, 7, 1000)) assertEquals("chunks of $step", want, stream(reply, step))
    }

    @Test fun untaggedTextIsSpoken() {
        assertEquals(listOf(Event.Say("Sure, one moment.")), stream("Sure, one moment.", 3))
        assertEquals(listOf(Event.Say("Thanks!"), Event.Done("Booked.")), stream("**SAY:** Thanks!\n**DONE:** Booked.", 4))
    }

    @Test fun conversationAlternates() {
        val b = CallWorker.Brief("Move the appointment", callerName = "Sam")
        val m = CallWorker.messages(b, listOf(
            CallWorker.Turn(CallWorker.Who.THEM, "Clinic, hello."),
            CallWorker.Turn(CallWorker.Who.THEM, "How can I help?"),
            CallWorker.Turn(CallWorker.Who.ORIGAMI, "SAY: Hi."),
            CallWorker.Turn(CallWorker.Who.ORIGAMI, "ASK: Which day?"),
            CallWorker.Turn(CallWorker.Who.PERSON, "Tuesday"),
        ))
        assertEquals(listOf("system", "user", "assistant", "user"), m.map { it.first })
        assertEquals("Them: Clinic, hello.\nThem: How can I help?", m[1].second)
        assertTrue(m[3].second.contains("Sam answered your question"))
        assertTrue(CallWorker.system(b).contains("repeat the exact day"))
    }

    @Test fun unfinishedSpeechWaits() {
        assertTrue(CallWorker.soundsUnfinished("And your date of birth is"))
        assertTrue(CallWorker.soundsUnfinished("I have Tuesday at 2:30,"))
        assertTrue(CallWorker.soundsUnfinished("um"))
        assertFalse(CallWorker.soundsUnfinished("How can I help you?"))
        assertFalse(CallWorker.soundsUnfinished("Tuesday works"))
    }
}
