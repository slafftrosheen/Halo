package com.halo.app.di.tools.host

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.ContactsContract
import android.provider.MediaStore
import com.halo.cognition.language.NativeDestination
import com.halo.app.nativeactions.NativeActivityRequests
import com.halo.app.nativeactions.NativeResultActivity
import com.halo.host.android.camera.AndroidPhoneCamera
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import org.json.JSONObject

/** Fixed public contracts, not an arbitrary Intent/deep-link executor. */
class NativeDestinationTools(private val context: Context, private val isForeground: () -> Boolean = { true }) : ToolExecutor {
    override fun definitions() = listOf(ToolDefinition("halo_native_destination", "halo_native_destination",
        "Request a fixed Android action or receive selected content into Halo Inbox. For a photo the user takes it in Android's camera. Look up the returned requestId with halo_native_result. Requires visible Halo and review. DND changes Halo's own rule. Bluetooth-off opens settings for manual change.",
        mapOf("type" to "object", "properties" to mapOf("destination" to mapOf("type" to "string",
            "enum" to NativeDestination.entries.map { it.wireId })), "required" to listOf("destination"), "additionalProperties" to false)),
        ToolDefinition("halo_native_result", "halo_native_result", "Read an exact picker request after the user returns. A completed photo includes the saved Inbox objectId. If still pending, wait for the user to finish. Unknown after process death; never repeats the action.",
            mapOf("type" to "object", "properties" to mapOf("requestId" to mapOf("type" to "string", "maxLength" to 36)), "required" to listOf("requestId"), "additionalProperties" to false)))

    internal fun intentFor(destination: NativeDestination): Intent? = when (destination) {
        NativeDestination.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        NativeDestination.VIDEO_CAMERA -> Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
        NativeDestination.GALLERY -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
        NativeDestination.BROWSER -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        NativeDestination.MUSIC -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
        NativeDestination.REMINDERS -> context.packageManager.getLaunchIntentForPackage("com.google.android.apps.tasks")
        NativeDestination.CALL_LOG -> Intent(Intent.ACTION_VIEW).setDataAndType(
            android.provider.CallLog.Calls.CONTENT_URI, android.provider.CallLog.Calls.CONTENT_TYPE)
        NativeDestination.CONTACT_PICKER -> Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI)
        NativeDestination.DOCUMENT_PICKER, NativeDestination.DOCUMENTS_PICKER -> Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, destination == NativeDestination.DOCUMENTS_PICKER)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        NativeDestination.CONTENT_PICKER -> Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE) }
        NativeDestination.FOLDER_PICKER -> Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        NativeDestination.PHOTO_PICKER -> if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
            else Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        // Full-size photo capture uses Halo's existing owned-output capture UI; no thumbnail-only result is claimed as a saved photo.
        NativeDestination.PHOTO_CAPTURE -> AndroidPhoneCamera.captureIntent()
        NativeDestination.VIDEO_CAPTURE -> Intent(MediaStore.ACTION_VIDEO_CAPTURE)
        NativeDestination.SOUND_RECORDING -> Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION)
        NativeDestination.BLUETOOTH_ENABLE -> Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)
        NativeDestination.BLUETOOTH_DISABLE -> Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        NativeDestination.DND_ON, NativeDestination.DND_OFF -> null
        NativeDestination.HAPTIC -> null
        NativeDestination.DOCUMENT_SCAN -> Intent(context, com.halo.app.nativeactions.NativeDocumentScanActivity::class.java)
        NativeDestination.WIFI_ADD_NETWORK -> if (Build.VERSION.SDK_INT >= 30) Intent(context, com.halo.app.nativeactions.NativeWifiNetworkActivity::class.java) else null
    }

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        fun reject(message: String, kind: ToolRejectionKind) = ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, message, kind)
        fun report(truth: ActionTruth, details: String, requestId: String? = null, objectId: String? = null) =
            ToolExecutionResult.Success(toolCall.id, toolCall.functionName, JSONObject()
                .put("status", truth.name).put("details", details)
                .put("requestId", requestId ?: JSONObject.NULL)
                .put("objectId", objectId ?: JSONObject.NULL).toString(), truth)
        if (toolCall.functionName == "halo_native_result") {
            val id = (toolCall.arguments["requestId"] as? String)?.takeIf { it.length == 36 && toolCall.arguments.keys == setOf("requestId") }
                ?: return reject("Exact requestId required", ToolRejectionKind.INVALID_ARGUMENTS)
            val (receipt, pending) = NativeActivityRequests.observe(id)
            if (receipt != null) {
                if (!receipt.completed) return ToolExecutionResult.Failed(toolCall.id, toolCall.functionName,
                    receipt.details, code = "NATIVE_ACTION_NOT_COMPLETED")
                return report(ActionTruth.CONFIRMED, receipt.details, id, receipt.objectId)
            }
            if (pending) return report(ActionTruth.DISPATCHED, "Waiting for user result", id)
            return report(ActionTruth.UNKNOWN, "Result unknown or expired; do not repeat automatically", id)
        }
        if (toolCall.functionName != "halo_native_destination") return reject("Unknown tool", ToolRejectionKind.TOOL_UNKNOWN)
        if (toolCall.arguments.keys != setOf("destination")) return reject("Only destination is accepted", ToolRejectionKind.INVALID_ARGUMENTS)
        val destination = (toolCall.arguments["destination"] as? String)?.let(NativeDestination::fromWire)
            ?: return reject("Unknown destination", ToolRejectionKind.INVALID_ARGUMENTS)
        if (!isForeground()) return reject("Open Halo before starting this user-mediated action", ToolRejectionKind.CAPABILITY_UNAVAILABLE)
        if (destination == NativeDestination.PHOTO_CAPTURE && !AndroidPhoneCamera.available(context)) {
            return reject("This device has no available Android camera app", ToolRejectionKind.CAPABILITY_UNAVAILABLE)
        }
        if (destination in setOf(NativeDestination.DND_ON, NativeDestination.DND_OFF)) {
            if (Build.VERSION.SDK_INT < 29) return reject("Use Android sound settings to review Do Not Disturb on this version", ToolRejectionKind.UNSUPPORTED_OPERATION)
            return try {
                val result = com.halo.app.nativeactions.NativeDndController(context).request(destination == NativeDestination.DND_ON)
                val truth = if (result.acknowledged) ActionTruth.ACKNOWLEDGED else ActionTruth.DISPATCHED
                report(truth, result.details)
            } catch (_: SecurityException) { reject("Grant Halo Do Not Disturb access manually in Android; a grant never runs this request automatically", ToolRejectionKind.PERMISSION_REQUIRED) }
            catch (error: IllegalStateException) { reject(error.message ?: "Halo rule unavailable", ToolRejectionKind.RESOURCE_UNAVAILABLE) }
            catch (_: IllegalArgumentException) { reject("Android does not accept this Halo rule", ToolRejectionKind.UNSUPPORTED_OPERATION) }
        }
        if (destination == NativeDestination.HAPTIC) {
            val audio = context.getSystemService(android.media.AudioManager::class.java)
            if (audio.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT)
                return reject("Haptic ping is disabled while the phone is silent", ToolRejectionKind.UNSUPPORTED_OPERATION)
            val vibrator = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
                else context.getSystemService(android.os.Vibrator::class.java)
            if (!vibrator.hasVibrator()) return reject("No vibrator present", ToolRejectionKind.CAPABILITY_UNAVAILABLE)
            return try {
                vibrator.vibrate(android.os.VibrationEffect.createOneShot(60, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                report(ActionTruth.DISPATCHED, "One 60 ms haptic requested; physical vibration not verified")
            } catch (_: SecurityException) { reject("Vibration permission required", ToolRejectionKind.PERMISSION_REQUIRED) }
        }
        val target = intentFor(destination) ?: return reject(
            if (destination == NativeDestination.REMINDERS) "Google Tasks is not installed or has no available launcher" else "This destination is not supported on this Android version",
            if (destination == NativeDestination.REMINDERS) ToolRejectionKind.CAPABILITY_UNAVAILABLE else ToolRejectionKind.UNSUPPORTED_OPERATION)
        val resultOwned = destination in setOf(NativeDestination.CONTACT_PICKER, NativeDestination.DOCUMENT_PICKER,
            NativeDestination.DOCUMENTS_PICKER, NativeDestination.CONTENT_PICKER, NativeDestination.FOLDER_PICKER,
            NativeDestination.PHOTO_PICKER, NativeDestination.PHOTO_CAPTURE, NativeDestination.VIDEO_CAPTURE, NativeDestination.SOUND_RECORDING)
        return try {
            if (resultOwned || destination in setOf(NativeDestination.DOCUMENT_SCAN, NativeDestination.WIFI_ADD_NETWORK)) {
                val (id, _) = NativeActivityRequests.create()
                try {
                    val activity = when (destination) {
                        NativeDestination.DOCUMENT_SCAN -> com.halo.app.nativeactions.NativeDocumentScanActivity::class.java
                        NativeDestination.WIFI_ADD_NETWORK -> com.halo.app.nativeactions.NativeWifiNetworkActivity::class.java
                        else -> NativeResultActivity::class.java
                    }
                    context.startActivity(Intent(context, activity)
                        .putExtra("requestId", id).putExtra("destination", destination.wireId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    report(ActionTruth.DISPATCHED, "Android action requested. Read the result after the user returns.", requestId = id)
                } catch (error: Exception) { NativeActivityRequests.cancel(id); throw error }
            } else {
                context.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                report(ActionTruth.DISPATCHED, if (destination == NativeDestination.BLUETOOTH_DISABLE)
                    "Bluetooth settings opened; switch Bluetooth off manually. Halo did not toggle Bluetooth."
                    else "destination=${destination.wireId}; system action requested, final state not verified")
            }
        } catch (_: android.content.ActivityNotFoundException) { reject("No available handler", ToolRejectionKind.CAPABILITY_UNAVAILABLE) }
        catch (_: SecurityException) { reject("Android permission or role required", ToolRejectionKind.PERMISSION_REQUIRED) }
        catch (_: IllegalStateException) { reject("Too many pending native requests; complete or cancel an earlier request", ToolRejectionKind.RESOURCE_UNAVAILABLE) }
    }

    companion object {
        fun operability(result: Boolean) = ToolOperability(
            capabilityId = CapabilityId("host.native.destination"),
            owner = "NativeDestinationTools / NativeActivityRequests",
            operation = if (result) ToolOperation.QUERY else ToolOperation.PRESENT,
            resultEncoding = ToolResultEncoding.JSON,
            sourceVersionArguments = if (result) setOf("requestId") else emptySet(),
            resultIdFields = setOf("requestId", "objectId"),
            resultSchema = mapOf("type" to "object", "additionalProperties" to false,
                "required" to listOf("status", "details", "requestId", "objectId"),
                "properties" to mapOf(
                    "status" to mapOf("type" to "string", "enum" to listOf("DISPATCHED", "ACKNOWLEDGED", "CONFIRMED", "UNKNOWN")),
                    "details" to mapOf("type" to "string"),
                    "requestId" to mapOf("type" to listOf("string", "null")),
                    "objectId" to mapOf("type" to listOf("string", "null")))),
            limitations = setOf("A dispatch opens the Android UI. Only a completed import confirms a saved photo.",
                "Requests expire and never replay after process death. Receipts contain no photo bytes."),
        )
    }
}
