package com.halo.app.di.tools.host

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.halo.cognition.language.NativeDestination
import com.halo.app.nativeactions.NativeActivityRequests
import com.halo.app.nativeactions.SavedPhonePhoto
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class)
class NativeDestinationToolsTest {
    @Test fun `import status is chat bound and cancellation masks prior success`() = runTest {
        val tools = NativeDestinationTools(context)
        val chat = "file-request"
        val owner = NativeActivityRequests.ImportOwner(chat, "first")
        val latest = ToolCall("check", "halo_native_result", mapOf("latestImport" to true))
        suspend fun status(id: String): String {
            val result = tools.execute(latest, ToolExecutionContext(conversationId = id)) as ToolExecutionResult.Success
            assertFalse(result.output.contains("private-content"))
            return JSONObject(result.output).getString("importStatus")
        }
        val first = NativeActivityRequests.create(importOwner = owner).first
        assertEquals("WAITING", status(chat))
        assertEquals("UNKNOWN", status("other"))
        NativeActivityRequests.complete(first, NativeActivityRequests.Receipt(true, "private-content"))
        assertEquals("SAVED", status(chat))
        val secondOwner = owner.copy(interactionId = "second")
        val second = NativeActivityRequests.create(importOwner = secondOwner).first
        assertEquals("WAITING", status(chat))
        NativeActivityRequests.complete(second, NativeActivityRequests.Receipt(false, "private-content", cancelled = true))
        assertEquals("CANCELLED", status(chat))
        assertEquals("UNKNOWN", NativeActivityRequests.importStatus(second, owner).name)
        assertEquals("SAVED", NativeActivityRequests.importStatus(first, owner).name)
        val exact = ToolCall("read", "halo_native_result", mapOf("requestId" to first))
        val denied = tools.execute(exact, ToolExecutionContext(conversationId = "other")) as ToolExecutionResult.Success
        assertFalse(denied.output.contains("private-content"))
        val third = NativeActivityRequests.create(importOwner = secondOwner).first
        NativeActivityRequests.cancel(third)
        NativeActivityRequests.complete(third, NativeActivityRequests.Receipt(true, "late"))
        assertEquals("UNKNOWN", status(chat))
    }
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Test fun `background actions and arbitrary destination extras fail closed`() = runTest {
        val tools = NativeDestinationTools(context) { false }
        assertEquals(ToolRejectionKind.CAPABILITY_UNAVAILABLE,
            (tools.execute(ToolCall("a", "halo_native_destination", mapOf("destination" to "camera"))) as ToolExecutionResult.Rejected).kind)
        assertEquals(ToolRejectionKind.INVALID_ARGUMENTS,
            (tools.execute(ToolCall("b", "halo_native_destination", mapOf("destination" to "camera", "component" to "bad"))) as ToolExecutionResult.Rejected).kind)
        assertEquals(ToolRejectionKind.INVALID_ARGUMENTS,
            (tools.execute(ToolCall("c", "halo_native_destination", mapOf("destination" to "intent://bad"))) as ToolExecutionResult.Rejected).kind)
    }
    @Test fun `document and folder intents use public user mediated contracts`() {
        val tools = NativeDestinationTools(context)
        val documents = tools.intentFor(NativeDestination.DOCUMENTS_PICKER)!!
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, documents.action)
        assertEquals("*/*", documents.type)
        assertTrue(documents.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, tools.intentFor(NativeDestination.FOLDER_PICKER)!!.action)
        assertNull(documents.component)
    }
    @Test fun `missing Google Tasks is unavailable without launching another app`() = runTest {
        val result = NativeDestinationTools(context).execute(ToolCall("tasks", "halo_native_destination", mapOf("destination" to "reminders")))
        assertEquals(ToolRejectionKind.CAPABILITY_UNAVAILABLE, (result as ToolExecutionResult.Rejected).kind)
    }
    @Test fun `call history opens provider UI without requesting read access`() {
        val target = NativeDestinationTools(context).intentFor(NativeDestination.CALL_LOG)!!
        assertEquals(Intent.ACTION_VIEW, target.action)
        assertEquals(android.provider.CallLog.Calls.CONTENT_URI, target.data)
        assertEquals(android.provider.CallLog.Calls.CONTENT_TYPE, target.type)
        assertEquals(0, target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    @Test fun `Bluetooth off opens settings rather than a silent toggle`() {
        assertEquals(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,
            NativeDestinationTools(context).intentFor(NativeDestination.BLUETOOTH_DISABLE)!!.action)
    }
    @Test @org.robolectric.annotation.Config(sdk = [35])
    fun `DND without manual special access is rejected`() = runTest {
        val result = NativeDestinationTools(context).execute(ToolCall("dnd", "halo_native_destination", mapOf("destination" to "dnd_on")))
        assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, (result as ToolExecutionResult.Rejected).kind)
    }
    @Test fun `stop invalidates results and cannot resurrect a pending request`() = runTest {
        val (id, _) = NativeActivityRequests.create()
        NativeActivityRequests.cancelAll()
        NativeActivityRequests.complete(id, NativeActivityRequests.Receipt(true, "Saved"))
        assertFalse(NativeActivityRequests.active(id))
        assertNull(NativeActivityRequests.observe(id).receipt)
        val result = NativeDestinationTools(context).execute(ToolCall("r", "halo_native_result", mapOf("requestId" to id))) as ToolExecutionResult.Success
        assertEquals(ActionTruth.UNKNOWN, result.actionTruth)
    }
    @Test fun `new handoffs always require approval and cannot replay`() {
        val definitions = NativeDestinationTools(context).definitions()
        val descriptor = com.halo.app.di.tools.HaloToolDescriptors.system(definitions.first())!!
        assertEquals(ConfirmationPolicy.ALWAYS, descriptor.security.confirmation)
        assertEquals(ReplaySafety.NEVER_REPLAY, descriptor.security.replaySafety)
    }
    @Test fun `photo handoffs grant only the owned output URI and expose an exact result`() = runTest {
        val output = android.net.Uri.parse("content://halo.captures/images/example.jpg")
        val camera = com.halo.host.android.camera.AndroidPhoneCamera.captureIntent(output)
        assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, camera.action)
        @Suppress("DEPRECATION")
        assertEquals(output, camera.getParcelableExtra<android.net.Uri>(android.provider.MediaStore.EXTRA_OUTPUT))
        assertEquals(output, camera.clipData?.getItemAt(0)?.uri)
        assertTrue(camera.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)

        val tool = NativeDestinationTools(context)
        suspend fun read(id: String) = tool.execute(ToolCall("result", "halo_native_result", mapOf("requestId" to id)))
        val (id, _) = NativeActivityRequests.create()
        val pending = read(id) as ToolExecutionResult.Success
        assertEquals(ActionTruth.DISPATCHED, pending.actionTruth)
        assertTrue(JSONObject(pending.output).isNull("objectId"))
        NativeActivityRequests.complete(id, NativeActivityRequests.Receipt(true, "Photo saved", "inbox:example"))
        val saved = read(id) as ToolExecutionResult.Success
        assertEquals(ActionTruth.CONFIRMED, saved.actionTruth)
        assertEquals("inbox:example", JSONObject(saved.output).getString("objectId"))
        val remote = kotlinx.coroutines.withContext(RunToolScope(com.halo.runtime.cognition.agent.AgentRunId("remote"), false)) {
            read(id) as ToolExecutionResult.Success
        }
        assertTrue(JSONObject(remote.output).isNull("objectId"))

        val (cancelled, _) = NativeActivityRequests.create()
        NativeActivityRequests.complete(cancelled, NativeActivityRequests.Receipt(false, "Cancelled"))
        assertEquals("NATIVE_ACTION_NOT_COMPLETED", (read(cancelled) as ToolExecutionResult.Failed).code)
        val descriptors = tool.definitions().map { requireNotNull(com.halo.app.di.tools.HaloToolDescriptors.system(it)) }
        assertEquals(emptyList<ToolOperabilityProblem>(), ToolRegistry(listOf(tool), descriptors).operabilityReport(
            listOf(ToolFeatureOperability("phone camera handoff", descriptors.map { it.name }.toSet()))))
    }

    @Test fun `camera follow up uses the latest photo in the same chat and keeps remote object IDs local`() = runTest {
        val chat = java.util.UUID.randomUUID().toString()
        val tools = NativeDestinationTools(context)
        val lookup = ToolCall("result", "halo_native_result", mapOf("latestPhoto" to true))
        val access = ToolExecutionContext(conversationId = chat)
        val (first, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "first"))
        NativeActivityRequests.complete(first, NativeActivityRequests.Receipt(true, "Saved", "inbox:first"))
        val (second, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "second"))
        try {
            val waiting = tools.execute(lookup, access) as ToolExecutionResult.Success
            assertEquals(ActionTruth.DISPATCHED, waiting.actionTruth)
            assertEquals(second, JSONObject(waiting.output).getString("requestId"))

            val wrongChat = access.copy(conversationId = "other-chat")
            val unrelated = tools.execute(lookup, wrongChat) as ToolExecutionResult.Success
            assertEquals("UNKNOWN", JSONObject(unrelated.output).getString("photoStatus"))
            val exactFromWrongChat = tools.execute(ToolCall("exact", "halo_native_result", mapOf("requestId" to first)),
                wrongChat) as ToolExecutionResult.Success
            assertTrue(JSONObject(exactFromWrongChat.output).isNull("objectId"))
            assertEquals(ActionTruth.UNKNOWN, exactFromWrongChat.actionTruth)

            NativeActivityRequests.complete(second, NativeActivityRequests.Receipt(true, "Saved", "inbox:second"))
            val saved = tools.execute(lookup, access) as ToolExecutionResult.Success
            assertEquals("inbox:second", JSONObject(saved.output).getString("objectId"))
            val remote = kotlinx.coroutines.withContext(RunToolScope(com.halo.runtime.cognition.agent.AgentRunId("remote"), false)) {
                tools.execute(lookup, access) as ToolExecutionResult.Success
            }
            assertEquals("SAVED", JSONObject(remote.output).getString("photoStatus"))
            assertTrue(JSONObject(remote.output).isNull("objectId"))

            val (third, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "third"))
            NativeActivityRequests.cancel(third)
            val lost = tools.execute(lookup, access) as ToolExecutionResult.Success
            assertEquals("UNKNOWN", JSONObject(lost.output).getString("photoStatus"))
            assertTrue(JSONObject(lost.output).isNull("objectId"))
        } finally {
            NativeActivityRequests.cancel(second)
        }
    }

    @Test fun `archived camera result stays scoped and refreshes the exact request`() = runTest {
        val chat = java.util.UUID.randomUUID().toString()
        val old = java.util.UUID.randomUUID().toString()
        val lookups = mutableListOf<Pair<String, String?>>()
        val tools = NativeDestinationTools(context, { true }) { scope, request ->
            lookups += scope to request
            SavedPhonePhoto(old, "inbox:archived").takeIf { scope == chat && (request == null || request == old) }
        }
        val latestPhoto = ToolCall("latest", "halo_native_result", mapOf("latestPhoto" to true))
        val access = ToolExecutionContext(conversationId = chat)
        val saved = tools.execute(latestPhoto, access) as ToolExecutionResult.Success
        assertEquals(ActionTruth.CONFIRMED, saved.actionTruth)
        assertEquals("inbox:archived", JSONObject(saved.output).getString("objectId"))
        val remote = kotlinx.coroutines.withContext(RunToolScope(com.halo.runtime.cognition.agent.AgentRunId("remote"), false)) {
            tools.execute(latestPhoto, access) as ToolExecutionResult.Success
        }
        assertTrue(JSONObject(remote.output).isNull("objectId"))
        val other = tools.execute(latestPhoto, access.copy(conversationId = "other-chat")) as ToolExecutionResult.Success
        assertEquals("UNKNOWN", JSONObject(other.output).getString("photoStatus"))
        val (newer, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "new"))
        NativeActivityRequests.cancel(newer)
        val unknown = tools.execute(latestPhoto, access) as ToolExecutionResult.Success
        assertEquals(chat to newer, lookups.last())
        assertEquals("UNKNOWN", JSONObject(unknown.output).getString("photoStatus"))
        assertTrue(JSONObject(unknown.output).isNull("objectId"))
    }
}
