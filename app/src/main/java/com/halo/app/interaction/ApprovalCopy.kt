package com.halo.app.interaction

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.cognition.language.NativeDestination

/** Exact app-authored metadata only. Never localize arbitrary source/target text.
 * The portable Confirmation currently retains flattened copy, not UiTargetPreview.
 * These two fixed compositions are the only preflight forms mapped here.
 */
private const val screenPrivacyAction = "Show private details in full screen"
private const val screenPrivacyConsequence = "People nearby may see personal and private cards"
private const val screenPrivacySubject = "$screenPrivacyAction $screenPrivacyConsequence"
private const val screenPrivacyDetail = "halo Screen · $screenPrivacyAction · $screenPrivacyConsequence"

private val configurationApprovalTitles = setOf(
    "Read Screen layout", "Preview Screen layout", "Apply Screen layout", "Change Screen settings",
    "Undo Screen layout change", "Save Screen preset", "Remove Screen preset", "List saved devices",
    "Read saved device", "Read device preferences", "Change device image quality", "Retry saved device",
    "Connect saved device", "Disconnect saved device", "Change automatic device connection", "Forget saved device",
    "List notification settings apps", "Read app notification policy", "Change app notification policy",
    "Read digest delivery settings", "Change digest delivery settings", "Read mode profile", "Edit mode profile",
    "Read voice settings", "Change voice settings", "Read learning settings", "Change learning settings",
    "List saved routines", "Read saved routine", "Read routine progress", "Change routine scheduling",
    "Save routine changes", "Delete saved routine", "Run saved routine", "List answer providers",
    "Read provider readiness", "Refresh provider model list", "Check provider connection",
    "Read active study lesson", "Change active study lesson",
    "Read Canvas review status", "Save image color palette", "Prepare local transcription for review",
    "Save reviewed Canvas text", "Edit Canvas review draft", "Discard Canvas review draft", "Export Canvas to a note",
    "List local speech models", "Manage local speech model",
)

@Composable
internal fun approvalSubjectCopy(subject: String): String = when (subject) {
    "Android action" -> stringResource(R.string.quick_android_action)
    "Review map request" -> stringResource(R.string.service_maps_review)
    "Read Gmail" -> stringResource(R.string.service_gmail_review)
    "Save to Notebook" -> stringResource(R.string.note_review_destination)
    "Save to Memory" -> stringResource(R.string.memory_review_destination)
    "Read saved memory" -> stringResource(R.string.memory_read_title)
    screenPrivacySubject -> uiText(screenPrivacyAction) + " " + uiText(screenPrivacyConsequence)
    screenPrivacyAction -> uiText(screenPrivacyAction)
    in configurationApprovalTitles -> uiText(subject)
    else -> subject
}

@Composable
internal fun approvalRiskCopy(summary: String, subject: String): String =
    if (subject == "Save to Notebook" && summary == "Adds one note. You can edit or delete it later.")
        stringResource(R.string.note_review_effect)
    else if (subject == "Save to Memory" && summary == "HALO can use this fact in future chats when Memory is enabled.")
        stringResource(R.string.memory_review_effect)
    else if (subject == "Read saved memory" && summary == "Read")
        stringResource(R.string.memory_read_privacy)
    else approvalDetailCopy(summary, subject)

@Composable
internal fun approvalDetailCopy(detail: String, subject: String): String {
    if (subject == "Read Gmail" && detail == "Authorize read-only access") return stringResource(R.string.service_gmail_hint)
    if (subject == "Android action") {
        // Use the reviewed, closed destination ID. The draft can change while approval is pending.
        val destination = NativeDestination.fromWire(detail) ?: return detail
        val language = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
        val action = (destination.draftPhrase(language) ?: destination.phrases.first()).replaceFirstChar { it.titlecase() }
        return when (destination) {
            NativeDestination.DOCUMENT_PICKER, NativeDestination.DOCUMENTS_PICKER,
            NativeDestination.CONTENT_PICKER, NativeDestination.PHOTO_PICKER ->
                action + "\n" + stringResource(R.string.quick_import_effect)
            NativeDestination.BLUETOOTH_DISABLE -> stringResource(R.string.quick_bluetooth_settings)
            else -> action
        }
    }
    if (subject == "Read saved memory" && detail == "Read") return stringResource(R.string.memory_read_detail)
    if (subject != screenPrivacySubject && subject != screenPrivacyAction) return detail
    return when (detail) {
        screenPrivacyDetail -> "halo Screen · " + uiText(screenPrivacyAction) + " · " + uiText(screenPrivacyConsequence)
        screenPrivacyConsequence -> uiText(screenPrivacyConsequence)
        else -> detail
    }
}
