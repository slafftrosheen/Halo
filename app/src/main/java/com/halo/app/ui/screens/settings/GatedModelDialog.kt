package com.halo.app.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import com.halo.providers.litert.models.LiteRtCatalogModel
import com.halo.providers.litert.models.isHuggingFaceReadToken

@Composable
internal fun GatedModelDialog(
    model: LiteRtCatalogModel,
    tokenApplied: Boolean,
    downloadsAllowed: Boolean,
    onDownload: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    // Keep the credential out of saved instance state and navigation arguments.
    var token by remember(model) { mutableStateOf("") }
    var accepted by remember(model) { mutableStateOf(false) }
    var browserFailed by remember(model) { mutableStateOf(false) }
    val valid = isHuggingFaceReadToken(token) || (token.isBlank() && tokenApplied)
    fun open(uri: Uri) {
        browserFailed = try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            false
        } catch (_: ActivityNotFoundException) {
            true
        } catch (_: SecurityException) {
            true
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(model.displayName) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ModelDownloadPolicyNotice(downloadsAllowed)
                Text(stringResource(R.string.hub_access_steps))
                OutlinedButton(onClick = {
                    open(Uri.parse("https://huggingface.co/login").buildUpon()
                        .appendQueryParameter("next", "/${model.repoId}").build())
                }, enabled = downloadsAllowed, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.hub_sign_in))
                }
                TextButton(onClick = { open(Uri.parse("https://huggingface.co/${model.repoId}")) },
                    enabled = downloadsAllowed) { Text(stringResource(R.string.hub_model_page)) }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = accepted, role = Role.Checkbox, onValueChange = { accepted = it }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = accepted, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.hub_confirm_access))
                }
                Text(stringResource(if (tokenApplied) R.string.hub_session_token else R.string.hub_token_steps))
                TextButton(onClick = { open(Uri.parse("https://huggingface.co/settings/tokens")) },
                    enabled = downloadsAllowed) { Text(stringResource(R.string.hub_get_token)) }
                if (browserFailed) Text(stringResource(R.string.hub_browser_error), color = MaterialTheme.colorScheme.error)
                HaloTextField(token, { token = it.take(512) }, kind = VoiceFieldKind.SECRET,
                    label = { Text(stringResource(R.string.hub_token_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    isError = token.isNotBlank() && !valid, modifier = Modifier.fillMaxWidth())
                if (token.isNotBlank() && !valid) {
                    Text(stringResource(R.string.hub_token_invalid), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDownload(token.trim()) }, enabled = downloadsAllowed && accepted && valid) {
                Text(uiText("Download"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiText("Cancel")) } },
    )
}
