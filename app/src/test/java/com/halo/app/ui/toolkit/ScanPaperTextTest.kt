package com.halo.app.ui.toolkit

import androidx.compose.ui.text.TextRange
import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.app.di.tools.host.ScanPaperTextTools
import com.halo.runtime.cognition.tools.ToolFeatureOperability
import com.halo.runtime.cognition.tools.ToolRegistry
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class ScanPaperTextTest {
    @Test fun successfulPowerTranslationSkipsTheSeparateOcrPass() = runBlocking {
        val answer = ScanVisionResult.Ready(ScanVisionAnswer("Bonjour", "fixture", "vision"))
        var requests = 0
        val result = prepareScanTranslation(emptyList(), true, vision = { requests++; answer },
            readLocally = { error("Successful cloud translation must skip local OCR") })
        assertEquals(1, requests)
        assertEquals(answer, result.vision)
        assertTrue(result.originalLines.isEmpty())
    }

    @Test fun powerFailureReusesRecognizedTextOrReadsTheFrameOnce() = runBlocking {
        val original = listOf(HaloScanLine("Hello", null, 0))
        val failure = ScanVisionResult.Unavailable(ScanVisionIssue.NETWORK)
        val reused = prepareScanTranslation(original, true, { failure }, { error("Text already available") })
        assertEquals(ScanTranslationInput(failure, original), reused)
        var reads = 0
        val recovered = prepareScanTranslation(emptyList(), false, { error("Cloud skipped") }, { reads++; original })
        assertEquals(1, reads)
        assertEquals(ScanTranslationInput(ScanVisionResult.Skipped, original), recovered)
    }
    @Test fun powerVisionFailuresPointToTheRightRecovery() {
        assertEquals(ScanVisionIssue.ACCOUNT, scanVisionIssue(com.halo.sdk.provider.AiErrorType.AUTHENTICATION_FAILED))
        assertEquals(ScanVisionIssue.MODEL, scanVisionIssue(com.halo.sdk.provider.AiErrorType.UNSUPPORTED_CAPABILITY))
        assertEquals(ScanVisionIssue.LIMIT, scanVisionIssue(com.halo.sdk.provider.AiErrorType.RATE_LIMITED))
        assertEquals(ScanVisionIssue.NETWORK, scanVisionIssue(com.halo.sdk.provider.AiErrorType.NETWORK_UNAVAILABLE))
    }
    @Test fun pageOrderAndUnreadablePagesArePreserved() {
        val result = assembleScanPaperText(listOf("Line one\nLine two", "", "Last page"), { "Page $it" }, "[Unreadable]")
        assertEquals("Page 1\nLine one\nLine two\n\nPage 2\n[Unreadable]\n\nPage 3\nLast page", result.text)
        assertEquals(1, result.unreadablePages)
        assertEquals("Line one", result.suggestedTitle)
        assertFalse(result.truncated)
        assertEquals(ScanPaperText("", 2, false), assembleScanPaperText(listOf("", " "), { "Page $it" }, "[Unreadable]"))
    }

    @Test fun scanNoteTitleSkipsIllegibleLinesAndIsBounded() {
        assertEquals("Reading workshop", scanNoteTitle("  \n[illegible]\n Reading workshop \nBring pencils"))
        assertNull(scanNoteTitle("[ILLEGIBLE]\n"))
        assertEquals("x".repeat(MAX_SCAN_NOTE_TITLE - 1), scanNoteTitle("x".repeat(MAX_SCAN_NOTE_TITLE - 1) + "😀"))
    }

    @Test fun reviewLimitsRemainValidUtf16AndFindWrapsToTheFirstMatch() {
        val result = assembleScanPaperText(listOf("x".repeat(MAX_REVIEWED_SCAN_TEXT - 2) + "😀"), { "" }, "")
        assertTrue(result.truncated)
        assertEquals(MAX_REVIEWED_SCAN_TEXT - 1, result.text.length)
        assertEquals(TextRange(10, 15), findScanText("hello and HELLO", "Hello", 5))
        assertEquals(TextRange(0, 5), findScanText("hello and HELLO", "Hello", 15))
        assertNull(findScanText("hello and HELLO", "bye", 5))
    }

    @Test fun localPaperToolsHaveRegisteredExactSourceContracts() {
        val executor = ScanPaperTextTools { true }
        val descriptors = executor.definitions().map { requireNotNull(HaloToolDescriptors.assistant(it)) }
        val registry = ToolRegistry(listOf(executor), descriptors)
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("scan-paper", ScanPaperTextTools.NAMES))).isEmpty())
        for (name in listOf(ScanPaperTextTools.READ,ScanPaperTextTools.PRIVACY)) {
            val contract = requireNotNull(registry.descriptor(name)?.operability)
            assertEquals(setOf("sessionToken", "sourceVersion"), contract.sourceVersionArguments)
        }
        val privacy = requireNotNull(registry.descriptor(ScanPaperTextTools.PRIVACY)?.operability)
        val output = privacy.resultSchema.getValue("properties") as Map<*,*>
        assertTrue(output.containsKey("pages"))
        assertFalse(output.containsKey("text"))
    }
}
