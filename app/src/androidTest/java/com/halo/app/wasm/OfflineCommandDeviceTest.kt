package com.halo.app.wasm

import android.content.Context
import android.content.ComponentName
import android.content.pm.ServiceInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class OfflineCommandDeviceTest {
    private val app: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val host by lazy { OfflineCommandHost(app) { true } }
    private suspend fun command(lang: CommandLanguage, src: String, stdin: String = ""): CommandReceipt {
        assertTrue("An updated WebView with sandbox support is required", sandboxAvailable())
        val draft = CommandDraft("test-session", "rev1", lang, src, stdin)
        val ticket = host.confirmed(draft)!!
        return host.execute(ticket, draft).also { assertEquals(CommandOutcome.REVIEW_REQUIRED, host.execute(ticket, draft).outcome) }
    }
    @Test fun unqualifiedInstallationConsumesConsentWithoutExecution() = runBlocking {
        org.junit.Assume.assumeFalse(sandboxAvailable())
        val draft = CommandDraft("active", "exact", CommandLanguage.JAVASCRIPT, "42", "")
        val id = requireNotNull(host.confirmed(draft))
        assertEquals(CommandOutcome.UNAVAILABLE, host.execute(id, draft).outcome)
        assertEquals(CommandOutcome.REVIEW_REQUIRED, host.execute(id, draft).outcome)
    }
    @Test fun privateIsolatedServiceAndBothRealCommands() = runBlocking {
        val info = app.packageManager.getServiceInfo(ComponentName(app, OfflineCommandService::class.java), 0)
        assertFalse(info.exported); assertTrue(info.flags and ServiceInfo.FLAG_ISOLATED_PROCESS != 0)
        val py = command(CommandLanguage.PYTHON, "print(input()[::-1])", "abc\n")
        assertEquals(CommandOutcome.FINISHED, py.outcome); assertEquals("cba", py.output.trim())
        val js = command(CommandLanguage.JAVASCRIPT, "console.log(6*7)")
        assertEquals(CommandOutcome.FINISHED, js.outcome); assertEquals("42", js.output.trim())
    }
    @Test fun hostFileCannotBeRead() = runBlocking {
        val file = java.io.File.createTempFile("b2-canary", ".txt", app.cacheDir)
        try {
            file.writeText("private canary")
            val r = command(CommandLanguage.PYTHON, "try:\n open('${file.absolutePath}').read()\nexcept OSError:\n print('denied')")
            assertEquals(CommandOutcome.FINISHED, r.outcome); assertEquals("denied", r.output.trim())
        } finally { file.delete() }; Unit
    }
    @Test fun outputDeadlineAndMemoryAreBounded() = runBlocking {
        val flood = command(CommandLanguage.JAVASCRIPT, "console.log('x'.repeat(20000))")
        assertEquals(CommandOutcome.OUTPUT_LIMIT, flood.outcome); assertTrue(flood.output.length <= 16384)
        // Deadline closes the complete sandbox.
        assertEquals(CommandOutcome.TIME_LIMIT, command(CommandLanguage.JAVASCRIPT, "while(true){}").outcome)
        val memory = command(CommandLanguage.PYTHON, "try:\n bytearray(150*1024*1024)\nexcept MemoryError:\n print('bounded')")
        assertEquals(CommandOutcome.FINISHED, memory.outcome); assertEquals("bounded", memory.output.trim())
    }
    @Test fun noHostBridgeOrNetworkAndNoReplay() = runBlocking {
        val js = command(CommandLanguage.JAVASCRIPT, "console.log(typeof android,typeof fetch,typeof process)")
        assertEquals(CommandOutcome.FINISHED, js.outcome)
        assertEquals("undefined undefined undefined", js.output.trim())
        val py = command(CommandLanguage.PYTHON, "try:\n import socket\n socket.socket()\nexcept (ImportError,OSError,AttributeError):\n print('denied')")
        assertEquals(CommandOutcome.FINISHED, py.outcome)
        assertEquals("denied", py.output.trim())
        val denied = OfflineCommandHost(app) { false }
        val draft = CommandDraft("session", "rev", CommandLanguage.PYTHON, "print(2)", "")
        assertEquals(CommandOutcome.POLICY_DENIED, denied.execute(requireNotNull(denied.confirmed(draft)), draft).outcome)
    }
    @Test fun cancellationConsumesReviewAndNextCommandUsesFreshProcess() = runBlocking {
        val d = CommandDraft("session", "v1", CommandLanguage.JAVASCRIPT, "while(true){}", "")
        val id = host.confirmed(d)!!
        val busy = launch { host.execute(id, d) }; delay(1000); busy.cancelAndJoin()
        assertEquals(CommandOutcome.REVIEW_REQUIRED, host.execute(id,d).outcome)
        assertEquals(CommandOutcome.FINISHED, command(CommandLanguage.JAVASCRIPT,"console.log(1)").outcome)
    }
}
