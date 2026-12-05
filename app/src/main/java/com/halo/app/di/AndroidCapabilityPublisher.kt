package com.halo.app.di

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import androidx.core.app.NotificationManagerCompat
import com.halo.host.android.accessibility.HaloAccessibilityService
import com.halo.host.android.assistant.AssistantEligibilityInspector
import com.halo.host.android.camera.AndroidPhoneCamera
import com.halo.runtime.cognition.tools.*

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CapabilityRefreshReason {
    STARTUP,
    APP_RESUME,
    PERMISSION_RESULT,
    ACCESSIBILITY_STATE_CHANGED,
    NOTIFICATION_LISTENER_CHANGED,
    ASSISTANT_ROLE_CHANGED,
    BLUETOOTH_STATE_CHANGED,
    PACKAGE_CHANGED,
    SETTINGS_WRITE_CHANGED,
    EXPLICIT_CHECK
}

interface HostCapabilityStateSource {
    val state: StateFlow<List<CapabilityInstance>>
    suspend fun refresh(reason: CapabilityRefreshReason)
}

/**
 * RUNTIME-017 / RUNTIME-020.1 host adapter: advertises what THIS Android host can do as semantic
 * Runtime capabilities. Capabilities are generic (launch applications, open web,
 * read notifications); the fact that they are fulfilled via Android intents lives
 * only in this adapter.
 */
class AndroidCapabilityPublisher(
    private val context: Context,
) : CapabilityPublisher, HostCapabilityStateSource {

    override val scope: String = "host:primary"
    
    private val _state = MutableStateFlow<List<CapabilityInstance>>(emptyList())
    override val state: StateFlow<List<CapabilityInstance>> = _state.asStateFlow()

    override suspend fun refresh(reason: CapabilityRefreshReason) {
        val next = withContext(Dispatchers.IO) { snapshotCapabilities() }
        _state.value = next
    }

    override fun publishInto(catalogue: CapabilityCatalogue) {
        val next = if (_state.value.isNotEmpty()) _state.value else snapshotCapabilities().also { _state.value = it }
        val current = catalogue.snapshot.value.capabilities.filter { it.ownerId == scope && it.sourceKind == CapabilitySourceKind.HOST }
        if (current.toSet() != next.toSet()) catalogue.replaceScope(scope, next)
    }

    fun refreshInto(catalogue: CapabilityCatalogue) {
        val next = snapshotCapabilities()
        _state.value = next
        val current = catalogue.snapshot.value.capabilities.filter { it.ownerId == scope && it.sourceKind == CapabilitySourceKind.HOST }
        if (current.toSet() != next.toSet()) catalogue.replaceScope(scope, next)
    }

    private fun snapshotCapabilities(): List<CapabilityInstance> = synchronized(this) {
        val pm = context.packageManager

        val canLaunchApps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).isNotEmpty()
        val canOpenWeb = intentResolves(pm, Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))
        val canWebSearch = intentResolves(pm, Intent(Intent.ACTION_WEB_SEARCH))
        val canNavigate = intentResolves(pm, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=place")))
        val canDial = intentResolves(pm, Intent(Intent.ACTION_DIAL))
        val canSetAlarm = intentResolves(pm, Intent(AlarmClock.ACTION_SET_ALARM))
        // RUNTIME-056 native abilities.
        val canSetTimer = intentResolves(pm, Intent(AlarmClock.ACTION_SET_TIMER))
        val canOpenSettings = intentResolves(pm, Intent(android.provider.Settings.ACTION_SETTINGS))
        val canControlRinger = context.getSystemService(Context.AUDIO_SERVICE) != null
        val canWriteSystemSettings = android.provider.Settings.System.canWrite(context)
        val assistant = AssistantEligibilityInspector(context).inspect()

        return listOf(
            capability("host.native.destination", "Android user-mediated destinations", "Open a fixed destination or collect a user-selected result.", ToolCategory.HOST_CONTROL, true),
            capability("host.calendar.read", "Read calendar", "Read upcoming calendar events.", ToolCategory.INFORMATION, granted(context, Manifest.permission.READ_CALENDAR)),
            capability("host.calendar.write", "Write calendar", "Create an approved calendar event.", ToolCategory.AUTOMATION, granted(context, Manifest.permission.WRITE_CALENDAR)),
            capability("host.application.launch", "Launch applications",
                "Open an installed application on the host.", ToolCategory.HOST_CONTROL, canLaunchApps),
            capability("host.application.enumerate", "Enumerate applications",
                "List launchable installed applications.", ToolCategory.SYSTEM, canLaunchApps),
            capability("host.web.open", "Open web pages",
                "Open an HTTP or HTTPS URL in the host browser.", ToolCategory.NAVIGATION, canOpenWeb),
            capability("host.web.search", "Web search",
                "Run a web search through the host search surface.", ToolCategory.INFORMATION, canWebSearch),
            capability("host.navigation.open", "Open navigation",
                "Open a route or destination in a maps application.", ToolCategory.NAVIGATION, canNavigate),
            capability("host.dialer.open", "Open dialer",
                "Open the dialer with a phone number prepared.", ToolCategory.COMMUNICATION, canDial),
            capability("host.contacts.read", "Read contacts",
                "Resolve contact names to phone numbers or emails.", ToolCategory.COMMUNICATION,
                granted(context, Manifest.permission.READ_CONTACTS)),
            capability("host.alarm.set", "Set alarms",
                "Create an alarm in the host alarm application.", ToolCategory.AUTOMATION, canSetAlarm),
            capability("host.notification.live", "Live notifications", "Connected notification listener.", ToolCategory.INFORMATION,
                isListenerEnabled(context) && com.halo.app.notification.LiveNotificationOwner.connected()),
            capability("host.notification.read", "Read notifications",
                "Read posted notifications for digests and summaries.", ToolCategory.INFORMATION,
                isListenerEnabled(context)),
            capability("host.volume.control", "Control volume",
                "Adjust the host media volume.", ToolCategory.DEVICE_CONTROL, true),
            capability("host.flashlight.control", "Control flashlight",
                "Turn the host camera flash on or off.", ToolCategory.DEVICE_CONTROL,
                granted(context, Manifest.permission.CAMERA) &&
                    pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)),
            capability("host.audio.input", "Built-in microphone",
                "Capture audio through the host microphone.", ToolCategory.PERCEPTION,
                granted(context, Manifest.permission.RECORD_AUDIO)),
            capability("host.audio.output", "Built-in speaker",
                "Play audio through the host speaker or wired headset.", ToolCategory.MEDIA, true),
            capability("host.camera.still", "Built-in camera",
                "Open Android's camera for a user-taken photo and receive it in Halo Inbox.",
                ToolCategory.PERCEPTION,
                AndroidPhoneCamera.available(context) && granted(context, Manifest.permission.CAMERA)),
            capability("host.screen.observe", "Read active screen",
                "Read a bounded, redacted semantic accessibility snapshot of the active Android screen.",
                ToolCategory.PERCEPTION, HaloAccessibilityService.isEnabled),
            capability("host.screen.control", "Control active screen",
                "Perform confirmed accessibility actions on the active Android screen.",
                ToolCategory.HOST_CONTROL, HaloAccessibilityService.isEnabled),
            capability("host.assistant.native", "Android default assistant",
                "Receive Android assist gestures and voice-interaction sessions as the selected system assistant.",
                ToolCategory.HOST_CONTROL, assistant.activeVoiceInteractionService),
            capability("host.assistant.preferences", "Manage halo preferences",
                "Read and save local halo app preferences through their existing owners; no Android grants or provider calls.",
                ToolCategory.SYSTEM, true),
            capability(com.halo.cognition.language.NativeRepeatReplyIntent.CAPABILITY, "Repeat a spoken reply",
                "Repeat the current chat’s committed reply on its verified speaker when directly requested.",
                ToolCategory.MEDIA, true),
            capability(com.halo.cognition.language.NativeStopSpeechIntent.CAPABILITY, "Stop Halo speech",
                "Cancel Halo reader preparation and speech output when directly requested.",
                ToolCategory.MEDIA, true),
            capability("host.assistant.current_screen", "Read current Halo page metadata",
                "Inspect a resumed native page identifier/selection lease. Support grants no source read, UI action, disclosure or rendered-screen proof.",
                ToolCategory.SYSTEM, true),
            capability("host.assistant.library_view", "Use the current Library view",
                "Read or change an attached Library view. Support does not mean a current view or selection is available.", ToolCategory.WORKSPACE, true),
            capability("host.assistant.library_organization", "Organize Library objects",
                "Request approved, versioned favorites and collection changes through the existing Room owner. No content or lifecycle rewrite.", ToolCategory.WORKSPACE, true),
            capability("host.assistant.library_batch", "Change selected Library items",
                "Prepare exact selected-source versions and request approved context, membership, lifecycle or last-Trash Undo through native owners. Local foreground grown-up only.", ToolCategory.WORKSPACE, true),
            capability("host.saved_chats", "Review saved chats",
                "Approved local saved-history access and guarded lifecycle changes; no remote history disclosure or automatic continuation.", ToolCategory.WORKSPACE, true),
            capability("host.assistant.mcp_settings", "Manage existing tool server settings",
                "Read non-secret configuration and request approved bounded changes. Support grants no credential, connection or remote dispatch authority.", ToolCategory.SYSTEM, true),
            capability("host.assistant.local_roles", "Manage local model roles",
                "Read native role configuration and request approved eligible local selections. Selection proves no generation or model qualification.", ToolCategory.SYSTEM, true),
            capability("host.assistant.profiles", "Manage halo mode profiles",
                "Read and edit saved mode profile configuration. Editing does not activate a mode, authorize sharing or grant paid consent.",
                ToolCategory.SYSTEM, true),
            capability("host.voice.configuration", "Manage halo voice settings",
                "Inspect and save local voice configuration; support does not start capture, prove audible speech or grant OS access.",
                ToolCategory.SYSTEM, true),
            capability("host.speech.inventory", "Manage local speech files",
                "Inspect the existing pinned speech catalog and request approved owner actions. Support proves no installation, selection, recognition or audible output.",
                ToolCategory.SYSTEM, true),
            capability("host.assistant.learning", "Manage learning preferences",
                "Inspect and save local suggestion preferences without creating memories, approving suggestions or running reflection.",
                ToolCategory.SYSTEM, true),
            capability("host.assistant.providers", "Inspect answer provider setup",
                "Read saved provider readiness and request approved existing checks. Support grants no credential, selection, generation or paid consent.",
                ToolCategory.SYSTEM, true),
            capability("halo.routines.manage", "Manage saved routines",
                "Inspect and manage existing local routines through their canonical owner. Saved or requested does not prove completion or delivery.",
                ToolCategory.AUTOMATION, true),
            capability("halo.procedures.manage", "Manage reviewed workflows",
                "Review bounded saved templates and exact named inputs. Availability does not grant step execution, scheduling or permission.",
                ToolCategory.AUTOMATION, true),
            capability("halo.study.active", "Use an active study lesson",
                "Request guarded actions in an attached lesson. Local support does not mean a lesson is attached or that tutoring succeeded.",
                ToolCategory.WORKSPACE, true),
            capability("halo.devices.saved", "Manage saved device preferences",
                "Inspect saved local device metadata and request guarded owner actions. Support does not mean paired, connected or physically ready.",
                ToolCategory.DEVICE_CONTROL, true),
            capability("halo.devices.files", "Manage files from glasses",
                "List and copy selected files from an installed device media transport into local Library. Support does not prove a ready Wi-Fi endpoint or hardware acceptance.",
                ToolCategory.DEVICE_CONTROL, true),
            capability("halo.files.external-export", "Export a Library file",
                "Prepare a local export review; Android owns destination choice. Export success requires verified byte readback.",
                ToolCategory.FILES, true),
            capability("halo.capture.review", "Save a reviewed image",
                "Save or dismiss an image already received in capture review. Does not imply camera or file transport support.",
                ToolCategory.DEVICE_CONTROL, true),
            capability("halo.devices.native.status", "Read native glasses status",
                "Read cached or explicitly refresh status on a saved native session. Support does not mean connected, paired or physically qualified.",
                ToolCategory.DEVICE_CONTROL, true),
            capability("halo.notifications.settings", "Manage notification preferences",
                "Read and save local per-app and digest delivery configuration. Support does not grant notification access, delivery or audible output.",
                ToolCategory.SYSTEM, true),
            capability("host.device.inspect", "Describe this device",
                "Report the phone's model, Android version, screen, memory and locale.",
                ToolCategory.SYSTEM, true),
            capability("host.display.external", "Use an external display",
                "List Android presentation displays and explicitly submit or stop a text card. Support does not prove a connected display, video-output port or physical visibility.",
                ToolCategory.DEVICE_CONTROL, context.getSystemService(Context.DISPLAY_SERVICE) != null),
            capability("host.peripherals.inspect", "Inspect connected peripherals",
                "Read OS-advertised USB interfaces and input roles/ranges. Support does not grant USB access or prove model compatibility or hardware behavior.",
                ToolCategory.INFORMATION, true),
            capability("host.battery.read", "Read battery state",
                "Report battery level, charging state and power-save state.",
                ToolCategory.SYSTEM, context.getSystemService(Context.BATTERY_SERVICE) != null),
            capability("host.network.read", "Read network state",
                "Report the active connection type, metering and local addresses.",
                ToolCategory.SYSTEM, granted(context, Manifest.permission.ACCESS_NETWORK_STATE)),
            capability("host.clipboard.read", "Read the clipboard",
                "Read text the user last copied. Android only allows this while Halo is the focused app.",
                ToolCategory.INFORMATION, true),
            capability("host.clipboard.write", "Write the clipboard",
                "Copy text so the user can paste it in another app.",
                ToolCategory.DEVICE_CONTROL, true),
            capability("host.web.fetch", "Read web pages",
                "Read the readable text of a public web page on the user's behalf.",
                ToolCategory.INFORMATION, granted(context, Manifest.permission.INTERNET)),
            capability("host.timer.set", "Set timers",
                "Start a countdown timer in the host clock app.",
                ToolCategory.AUTOMATION, canSetTimer),
            capability("host.ringer.control", "Control sound mode",
                "Switch the phone between ring, vibrate and silent.",
                ToolCategory.DEVICE_CONTROL, canControlRinger),
            capability("host.screen.brightness", "Control screen brightness",
                "Set screen brightness. Needs the user to allow Halo to modify system settings.",
                ToolCategory.DEVICE_CONTROL, canWriteSystemSettings),
            capability("host.settings.open", "Open Android settings",
                "Open an Android settings screen that this device can actually display.",
                ToolCategory.HOST_CONTROL, canOpenSettings),
            capability("host.models.manage", "Manage local model setup",
                "Inspect and explicitly acquire or recover pinned model files; qualification and selection remain separate.", ToolCategory.SYSTEM, true),
            capability("workspace.read", "Read workspace",
                "Read user-curated notes and documents in the Halo workspace.", ToolCategory.WORKSPACE, true),
            capability("workspace.write", "Write workspace",
                "Create and organize user-curated notes and documents.", ToolCategory.WORKSPACE, true),
        )
    }

    private fun capability(
        id: String,
        name: String,
        description: String,
        category: ToolCategory,
        available: Boolean,
    ) = CapabilityInstance(
        id = CapabilityId(id),
        displayName = name,
        description = description,
        category = category,
        sourceKind = CapabilitySourceKind.HOST,
        ownerId = "host:primary",
        endpointId = "host:primary",
        availability = if (available) CapabilityAvailability.AVAILABLE else CapabilityAvailability.NEED_SETUP,
    )

    private fun intentResolves(pm: PackageManager, intent: Intent): Boolean =
        intent.resolveActivity(pm) != null

    private fun granted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun isListenerEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
}
