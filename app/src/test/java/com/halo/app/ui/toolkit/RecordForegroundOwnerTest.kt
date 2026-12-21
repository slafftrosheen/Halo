package com.halo.app.ui.toolkit

import android.app.Application
import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.app.di.tools.host.HaloRecordControls
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RecordForegroundOwnerTest {
    @Test fun transcriptNavigationDoesNotExposeContentOrRelaxLocalSessionChecks() = runBlocking {
        var allowed = true
        val controls = HaloRecordControls { allowed }
        val descriptors = controls.definitions().map { requireNotNull(HaloToolDescriptors.assistant(it)) }
        val registry = ToolRegistry(listOf(controls), descriptors)
        assertTrue(registry.operabilityReport(
            listOf(ToolFeatureOperability("record-foreground", HaloRecordControls.NAMES))).isEmpty())
        val status = ToolCall("status", HaloRecordControls.STATUS, emptyMap())
        withContext(RunToolScope(AgentRunId("remote"), targetIsLocal = false)) {
            assertTrue(controls.execute(status) is ToolExecutionResult.Rejected)
        }
        var stops = 0
        val session = HaloRecordSessions.begin { stops++ }
        try {
            HaloRecordSessions.started(session.sessionToken)
            withContext(RunToolScope(AgentRunId("local"))) {
                val receipt = JSONObject((controls.execute(status) as ToolExecutionResult.Success).output)
                assertEquals(setOf("phase", "sessionToken", "sourceVersion"), receipt.keys().asSequence().toSet())
                assertEquals("RECORDING", receipt.getString("phase"))
                fun stop(revision: Long) = ToolCall("stop", HaloRecordControls.STOP,
                    mapOf("sessionToken" to session.sessionToken, "sourceVersion" to revision))
                val current = stop(receipt.getLong("sourceVersion"))
                assertTrue(controls.execute(stop(session.sourceVersion)) is ToolExecutionResult.Rejected)
                allowed = false
                assertTrue(controls.execute(current) is ToolExecutionResult.Rejected)
                assertEquals(0, stops)
                allowed = true
                val requested = controls.execute(current) as ToolExecutionResult.Success
                assertEquals("STOPPING", JSONObject(requested.output).getString("phase"))
                assertTrue(controls.execute(current) is ToolExecutionResult.Rejected)
                assertEquals(1, stops)
            }
        } finally {
            HaloRecordSessions.finish(session.sessionToken)
        }
    }
}
