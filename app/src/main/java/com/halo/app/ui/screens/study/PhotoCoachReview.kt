package com.halo.app.ui.screens.study

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoachQuestionPicker(
    problems: List<LocalCoachProblem>, solved: Set<Int>, allowed: () -> Boolean,
    onPick: (Int) -> Unit, onReplace: () -> Unit,
) {
    var confirming by remember(problems) { mutableStateOf(false) }
    val count = problems.indices.count { it in solved }
    Text(stringResource(R.string.halo11_coach_pick_question), style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() })
    Text(stringResource(R.string.coach_review_solved, count, problems.size), style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator(progress = { count.toFloat() / problems.size.coerceAtLeast(1) },
        modifier = Modifier.fillMaxWidth())
    problems.forEachIndexed { index, problem ->
        val complete = index in solved
        val done = stringResource(R.string.coach_review_complete)
        Surface(onClick = { if (allowed()) onPick(index) }, shape = MaterialTheme.shapes.large,
            color = if (complete) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().semantics { if (complete) stateDescription = done }) {
            Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (complete) HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(22.dp))
                else Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(problemLabel(problem), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    if (confirming) {
        Text(stringResource(R.string.coach_review_discard), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.coach_review_warning))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { confirming = false }) { Text(stringResource(R.string.coach_review_stay)) }
            TextButton(onClick = { if (allowed()) onReplace() }) { Text(stringResource(R.string.coach_review_other)) }
        }
    } else TextButton(onClick = { if (allowed()) confirming = true }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.coach_review_other))
    }
}

internal const val COACH_REVIEW_LIMIT = 12_000

/** Untrusted source and edits live only in the secure adult sheet, never in saved instance state. */
internal class CoachReviewSource(raw: String) {
    val text = raw.take(COACH_REVIEW_LIMIT)
    val clipped = raw.length > COACH_REVIEW_LIMIT
}

internal fun coachReviewQuestions(text: String, accepts: (LocalCoachProblem) -> Boolean): List<LocalCoachProblem> =
    localCoachQuestions(text.take(COACH_REVIEW_LIMIT).lineSequence().take(100).toList(), child = false).filter(accepts)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoCoachReview(
    source: CoachReviewSource, allowed: () -> Boolean, accepts: (LocalCoachProblem) -> Boolean,
    onPractice: (List<LocalCoachProblem>) -> Unit, onBack: () -> Unit,
    onStudyText: (suspend (String) -> Unit)?,
) {
    var draft by remember(source) { mutableStateOf(source.text) }
    var failed by remember(source) { mutableStateOf(false) }
    var saving by remember(source) { mutableStateOf(false) }
    var discard by remember(source) { mutableStateOf(false) }
    val active by rememberUpdatedState(allowed)
    val scope = rememberCoroutineScope()
    if (!active()) return
    val questions = remember(draft, accepts) { coachReviewQuestions(draft, accepts) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.coach_review_title), modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.coach_review_instructions), style = MaterialTheme.typography.bodyMedium)
        if (source.clipped) Text(stringResource(R.string.coach_review_trimmed), color = MaterialTheme.colorScheme.error)
        OutlinedTextField(draft, { if (!saving && active()) {
            draft = it.take(COACH_REVIEW_LIMIT)
            failed = false
            discard = false
        } }, enabled = !saving, modifier = Modifier.fillMaxWidth().testTag("coach.review.text"),
            minLines = 2, maxLines = 6, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            label = { Text(stringResource(R.string.coach_review_field)) })
        if (draft != source.text) TextButton(onClick = {
            if (active() && !saving) { draft = source.text; failed = false; discard = false }
        }, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.coach_review_reset))
        }
        Text(stringResource(if (questions.isEmpty()) R.string.coach_review_none else R.string.coach_review_count,
            questions.size), style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (questions.isNotEmpty()) {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    questions.forEach { problem -> Text(problemLabel(problem), style = MaterialTheme.typography.bodyLarge) }
                }
            }
            Button(enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                if (!saving && active()) {
                    val approved = coachReviewQuestions(draft, accepts)
                    if (approved.isNotEmpty() && approved == questions) onPractice(approved)
                }
            }) { Text(stringResource(R.string.coach_review_practice)) }
        }
        if (questions.size == 12 || draft.lineSequence().drop(100).any()) {
            Text(stringResource(R.string.coach_review_limit), style = MaterialTheme.typography.bodySmall)
        }
        if (onStudyText != null) {
            HorizontalDivider()
            Text(stringResource(R.string.halo11_coach_review_for_study), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(enabled = !saving && draft.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                onClick = {
                    val approved = draft.trim()
                    if (!saving && approved.isNotEmpty() && active()) {
                        saving = true
                        failed = false
                        scope.launch {
                            try { if (active()) onStudyText(approved) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { if (active()) failed = true }
                            finally { saving = false }
                        }
                    }
                }) { Text(stringResource(R.string.halo11_coach_keep_for_study)) }
            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed) Text(stringResource(R.string.coach_review_failed), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (discard) {
            Text(stringResource(R.string.coach_review_leave_source), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !saving, onClick = { discard = false }) {
                    Text(stringResource(R.string.coach_review_stay_source))
                }
                TextButton(enabled = !saving, onClick = { if (!saving && active()) onBack() }) {
                    Text(stringResource(R.string.coach_review_discard_edits))
                }
            }
        } else TextButton(enabled = !saving, modifier = Modifier.heightIn(min = 48.dp), onClick = {
            if (!saving && active()) {
                if (draft != source.text) discard = true else onBack()
            }
        }) { Text(stringResource(R.string.coach_review_back)) }
    }
}
