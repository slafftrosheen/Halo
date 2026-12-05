package com.halo.app.ui.components

import java.util.concurrent.atomic.AtomicReference

/** Reading can be requested off the main thread. A queued start must still be the latest authorized start. */
internal class ReadAloudStartRequests {
    data class Request(val token: String, val voiceEpoch: Long)

    private val pending = AtomicReference<Request?>()

    fun enqueue(token: String, voiceEpoch: Long): Request = Request(token, voiceEpoch).also(pending::set)

    fun admit(request: Request, voiceEpoch: Long): Boolean =
        pending.compareAndSet(request, null) && request.voiceEpoch == voiceEpoch

    fun cancelAll() { pending.set(null) }

    fun cancel(token: String) {
        val request = pending.get()?.takeIf { it.token == token } ?: return
        pending.compareAndSet(request, null)
    }
}
