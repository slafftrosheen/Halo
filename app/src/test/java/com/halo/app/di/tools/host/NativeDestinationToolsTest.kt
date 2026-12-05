package com.halo.app.di.tools.host

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.halo.cognition.language.NativeDestination
import com.halo.app.nativeactions.NativeActivityRequests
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

        val (cancelled, _) = NativeActivityRequests.create()
        NativeActivityRequests.complete(cancelled, NativeActivityRequests.Receipt(false, "Cancelled"))
        assertEquals("NATIVE_ACTION_NOT_COMPLETED", (read(cancelled) as ToolExecutionResult.Failed).code)
        val descriptors = tool.definitions().map { requireNotNull(com.halo.app.di.tools.HaloToolDescriptors.system(it)) }
        assertEquals(emptyList<ToolOperabilityProblem>(), ToolRegistry(listOf(tool), descriptors).operabilityReport(
            listOf(ToolFeatureOperability("phone camera handoff", descriptors.map { it.name }.toSet()))))
    }
}
