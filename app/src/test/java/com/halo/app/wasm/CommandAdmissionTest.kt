package com.halo.app.wasm

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class CommandAdmissionTest {
    private var now = 0L
    private val gate = CommandAdmission { now }
    private fun draft(session: String = "session", revision: String = "r1", lang: CommandLanguage = CommandLanguage.PYTHON,
                      source: String = "print(1)", input: String = "é") = CommandDraft(session, revision, lang, source, input)

    @Test fun mismatchesBurnTheReview() {
        for (changed in listOf(draft(session="other"), draft(revision="r2"), draft(lang=CommandLanguage.JAVASCRIPT),
            draft(source="print(1)\n"), draft(input="e\u0301"))) {
            val id = gate.confirmed(draft())!!
            assertNull(gate.consume(id, changed)); assertNull(gate.consume(id, draft()))
        }
    }
    @Test fun replacingRevokingExpiringOrRecreatingNeverRestoresAuthority() {
        val old = gate.confirmed(draft())!!; val newer = gate.confirmed(draft())!!
        assertNull(gate.consume(old, draft())); gate.revoke(); assertNull(gate.consume(newer, draft()))
        val id = gate.confirmed(draft())!!; assertNull(CommandAdmission { now }.consume(id, draft()))
        now = 60000; assertNull(gate.consume(id, draft()))
    }
    @Test fun concurrentConsumersGetExactlyOneSnapshot() {
        val snapshot = draft(); val id = gate.confirmed(snapshot)!!; val pool = Executors.newFixedThreadPool(4)
        try { assertEquals(1, pool.invokeAll(List(12) { Callable { gate.consume(id, draft()) === snapshot } }).count { it.get() }) }
        finally { pool.shutdownNow() }
    }
    @Test fun onlyBoundedCompleteFramesCanReportSuccess() {
        assertEquals("Hé", decodeCommandFrame("048c3a9").output)
        assertEquals(CommandOutcome.FAILED, decodeCommandFrame("1").outcome)
        assertEquals(CommandOutcome.OUTPUT_LIMIT, decodeCommandFrame("2").outcome)
        for (bad in listOf("", "00", "0gg", "3", "0" + "ff".repeat(16385))) {
            assertEquals(CommandOutcome.LOST, decodeCommandFrame(bad).outcome)
        }
    }

    @Test fun noNulTruncationLossyEncodingOrOversizeFrames() {
        for (d in listOf(draft(source="x\u0000y"), draft(source="\uD800"), draft(input="\uDC00"),
            draft(source="é".repeat(16385)), draft(input="é".repeat(8193)), draft(session=""))) assertNull(gate.confirmed(d))
        assertNotNull(gate.confirmed(draft(source="é".repeat(16384),input="é".repeat(8192))))
    }
}
