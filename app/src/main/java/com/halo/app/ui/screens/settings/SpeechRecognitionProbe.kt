package com.halo.app.ui.screens.settings

import com.halo.app.speech.diagnostics.SpeechDiagnosticRunner
import com.halo.sdk.provider.SpeechErrorCode
import kotlinx.coroutines.*

/** Selected-model convenience action using the same composition runner as Speech Lab. */
class SpeechRecognitionProbe(private val runner: SpeechDiagnosticRunner) {
    private var finish: CompletableDeferred<Unit>? = null
    private var job: Job? = null
    fun finishCapture() { finish?.complete(Unit) }
    fun cancel() { job?.cancel(); finish?.complete(Unit) }
    suspend fun run(onRecording: (Boolean) -> Unit): String =
        capture(onRecording) { it.summary(includeTranscripts = true) }

    /** Settings only needs the accepted text. Leave raw errors and session details in Speech Lab. */
    suspend fun check(onRecording: (Boolean) -> Unit): MicCheckResult = capture(onRecording) { session ->
        val row = session.results.singleOrNull()
        val text = row?.recognition?.text?.trim()
        when {
            row?.sharingBlocked == true -> MicCheckResult.Blocked
            row?.speechError != null -> MicCheckResult.ServiceError(row.speechError)
            row?.recognition == null -> MicCheckResult.Failed
            row.gate != "Accepted" || text.isNullOrEmpty() -> MicCheckResult.Unclear
            else -> MicCheckResult.Heard(text)
        }
    }

    private suspend fun <T> capture(onRecording: (Boolean) -> Unit,
        result: (com.halo.app.speech.diagnostics.SpeechDiagnosticSession) -> T): T {
        job = currentCoroutineContext()[Job]
        val signal = CompletableDeferred<Unit>().also { finish = it }
        var session: com.halo.app.speech.diagnostics.SpeechDiagnosticSession? = null
        try {
            session = runner.captureSession(signal)
            onRecording(false)
            runner.recognizeSelected(session)
            currentCoroutineContext().ensureActive()
            return result(session)
        } finally { session?.close(); finish = null; job = null }
    }
}
sealed interface MicCheckResult {
    data class Heard(val text: String) : MicCheckResult
    data class ServiceError(val code: SpeechErrorCode) : MicCheckResult
    data object Blocked : MicCheckResult
    data object Unclear : MicCheckResult
    data object Failed : MicCheckResult
}

val SpeechTestReferences = com.halo.app.speech.diagnostics.SpeechDiagnosticReferences
