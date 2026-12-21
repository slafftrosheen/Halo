package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.MeasurementPoint
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Freeze the reading when Review is tapped, even if the device continues to report tilt. */
internal class MeasureReview(
    val title: String, val instrument: String, val summary: String,
    val image: Bitmap?, val points: List<MeasurementPoint>, val outline: List<MeasurementPoint>,
    val authorize: () -> Unit,
)

internal fun measurementFileName(value: String): String? {
    val trimmed = value.trim()
    val base = if (trimmed.endsWith(".jpg", true)) trimmed.dropLast(4).trimEnd() else trimmed
    return base.takeIf {
        it.isNotBlank() && it.length <= 100 && !it.startsWith('.') && !it.endsWith('.') &&
            it.none { char -> char.isISOControl() || char in "/\\:*?\"<>|" }
    }?.let { "$it.jpg" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MeasureReviewSheet(
    review: MeasureReview, saving: Boolean, failed: Boolean, receipt: WorkspaceFile?,
    cancel: () -> Unit, open: (WorkspaceFile) -> Unit, save: (String, Bitmap) -> Unit,
) {
    var includePhoto by remember(review) { mutableStateOf(false) }
    var preview by remember(review, includePhoto) { mutableStateOf<Bitmap?>(null) }
    var renderFailed by remember(review, includePhoto) { mutableStateOf(false) }
    LaunchedEffect(review, includePhoto) {
        try {
            review.authorize()
            val bitmap = withContext(Dispatchers.Default) {
                measurementReceipt(review.instrument, review.summary, review.image.takeIf { includePhoto },
                    review.points, review.outline)
            }
            review.authorize()
            preview = bitmap
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { renderFailed = true }
    }
    val busy by rememberUpdatedState(saving)
    ModalBottomSheet(onDismissRequest = { if (!busy) cancel() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !busy })) {
        MeasureReviewContent(review.title, review.summary, review.image != null, includePhoto,
            changePhoto = { includePhoto = it }, ready = preview != null, saving = saving, failed = failed || renderFailed,
            receipt = receipt, open = open, cancel = cancel, save = { filename -> preview?.let { save(filename, it) } }) {
            preview?.let { bitmap ->
                Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    contentScale = ContentScale.Fit)
            }
        }
    }
}

@Composable
internal fun MeasureReviewContent(
    initialName: String, summary: String, hasPhoto: Boolean, includePhoto: Boolean,
    changePhoto: (Boolean) -> Unit, ready: Boolean, saving: Boolean, failed: Boolean,
    receipt: WorkspaceFile?, open: (WorkspaceFile) -> Unit, cancel: () -> Unit, save: (String) -> Unit,
    image: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    val filename = measurementFileName(name)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding().imePadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(if (receipt == null) R.string.measure_polish_review else R.string.halo11_tool_measure_kept),
                Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = cancel, enabled = !saving, modifier = Modifier.size(48.dp)) {
                HaloIcon(R.drawable.halo_ic_close, stringResource(if (receipt == null) android.R.string.cancel else R.string.halo11_tool_close))
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (receipt == null) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true,
                    label = { Text(stringResource(R.string.measure_polish_filename)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    isError = filename == null, supportingText = {
                        Text(filename ?: stringResource(R.string.measure_polish_bad_name))
                    })
                if (hasPhoto) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(includePhoto, enabled = !saving, role = Role.Checkbox, onValueChange = changePhoto),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(includePhoto, onCheckedChange = null, enabled = !saving)
                    Text(stringResource(R.string.measure_polish_include_photo), style = MaterialTheme.typography.bodyLarge)
                }
                Text(stringResource(when {
                    hasPhoto && includePhoto -> R.string.measure_polish_photo_in
                    hasPhoto -> R.string.measure_polish_photo_out
                    else -> R.string.measure_polish_snapshot
                }), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            image()
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
        if (saving || !ready && !failed) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Text(stringResource(if (receipt == null) R.string.halo11_tool_measure_keep_failed else R.string.measure_polish_open_failed),
            color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val action = Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 48.dp)
        if (receipt == null) {
            Button(onClick = { focus.clearFocus(); filename?.let(save) }, enabled = ready && filename != null && !saving,
                modifier = action) { Text(stringResource(R.string.halo11_tool_keep)) }
        } else {
            Text(stringResource(R.string.link53_studio_new_effect), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { open(receipt) }, enabled = !saving, modifier = action) {
                HaloIcon(R.drawable.ic_workspace_studio, null, Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.measure_polish_open, receipt.displayName),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
