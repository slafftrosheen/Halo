package com.halo.providers.openrouter

import com.halo.sdk.provider.RemoteDispatchBlocked
import com.halo.sdk.provider.SpeechErrorCode
import com.halo.sdk.provider.SpeechProviderException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.coroutines.resumeWithException

/** OkHttp sends failures before headers to onFailure, but body reads fail inside onResponse. */
internal suspend fun Call.awaitSpeechBytes(
    calls: MutableSet<Call>,
    isCurrent: () -> Boolean,
    read: (Response) -> ByteArray,
): ByteArray = suspendCancellableCoroutine { continuation ->
    calls.add(this)
    continuation.invokeOnCancellation { cancel(); calls.remove(this) }
    if (!continuation.isActive || !isCurrent()) {
        continuation.cancel(CancellationException("Speech stopped or configuration changed"))
        return@suspendCancellableCoroutine
    }

    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = finish(call, Result.failure(e))

        override fun onResponse(call: Call, response: Response) =
            finish(call, runCatching { response.use(read) })

        private fun finish(call: Call, result: Result<ByteArray>) {
            calls.remove(call)
            if (!continuation.isActive) return
            val error = result.exceptionOrNull()
            when {
                !isCurrent() -> continuation.resumeWithException(CancellationException("Speech stopped or configuration changed"))
                error is RemoteDispatchBlocked -> continuation.resumeWithException(error)
                // OkHttp also marks a call cancelled when its own deadline expires.
                call.isCanceled() && error !is InterruptedIOException ->
                    continuation.resumeWithException(CancellationException("Speech cancelled"))
                error is IOException -> continuation.resumeWithException(
                    SpeechProviderException(SpeechErrorCode.NETWORK_ERROR, "OpenRouter speech connection failed"))
                else -> continuation.resumeWith(result)
            }
        }
    })
}
