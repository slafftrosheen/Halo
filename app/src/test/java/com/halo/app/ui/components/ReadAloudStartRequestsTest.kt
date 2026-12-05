package com.halo.app.ui.components

import com.halo.app.audio.verifiedSpeechRange
import org.junit.Assert.*
import org.junit.Test

class ReadAloudStartRequestsTest {
    @Test fun stopAndNewEpochInvalidateAQueuedStartBeforeAdmission() {
        val starts = ReadAloudStartRequests()
        val stopped = starts.enqueue("stop", 0)
        starts.cancelAll()
        assertFalse(starts.admit(stopped, 0))
        assertFalse(starts.admit(starts.enqueue("voice-field", 0), 1))
        assertTrue(starts.admit(starts.enqueue("fresh", 1), 1))
    }

    @Test fun oldScopedStopCannotClearANewerStartForTheSameDocument() {
        val starts = ReadAloudStartRequests()
        val prior = starts.enqueue("brief-first", 1)
        val current = starts.enqueue("brief-replay", 1)
        starts.cancel(prior.token)
        assertFalse(starts.admit(prior, 1))
        assertTrue(starts.admit(current, 1))
        assertFalse(starts.admit(current, 1))
        val next = starts.enqueue("brief-next", 1)
        starts.cancel(next.token)
        assertFalse(starts.admit(next, 1))
    }

    @Test fun aWordRangeRequiresCompleteUnicodeCharactersAndAnInBoundsSpan() {
        val text = "a🌙bc"
        assertEquals(1..2, verifiedSpeechRange(text, 1, 3))
        assertEquals(3..4, verifiedSpeechRange(text, 3, 5))
        assertNull(verifiedSpeechRange(text, 2, 4))
        assertNull(verifiedSpeechRange(text, 0, 2))
        assertNull(verifiedSpeechRange(text, 2, 2))
        assertNull(verifiedSpeechRange(text, -1, 4))
        assertNull(verifiedSpeechRange(text, 0, 6))
    }
}
