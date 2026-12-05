package com.halo.app.nativeactions

import com.halo.cognition.language.NativePhotoStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NativePhotoRequestTest {
    @Test fun originatingReplyObservesCompletionWhileAnotherReplySeesNoCapture() = runTest {
        val chat = UUID.randomUUID().toString()
        val (id, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "original"))
        try {
            val updates = async { NativeActivityRequests.watchPhoto(id, chat, "original").take(2).toList() }
            runCurrent()
            val other = NativeActivityRequests.watchPhoto(id, chat, "unrelated").first()
            assertEquals(NativePhotoStatus.UNKNOWN, other.status)
            assertNull(other.objectId)
            assertNull(NativeActivityRequests.latestPhoto("other-chat").requestId)
            NativeActivityRequests.complete(id, NativeActivityRequests.Receipt(true, "Saved", "inbox:photo"))
            assertEquals(listOf(NativePhotoStatus.WAITING, NativePhotoStatus.SAVED), updates.await().map { it.status })
            assertEquals("inbox:photo", NativeActivityRequests.latestPhoto(chat).objectId)
        } finally {
            NativeActivityRequests.cancel(id)
        }
    }

    @Test fun lostNewerPhotoNeverUsesAnOlderSavedPhoto() {
        val chat = UUID.randomUUID().toString()
        val (older, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "older"))
        NativeActivityRequests.complete(older, NativeActivityRequests.Receipt(true, "Saved", "inbox:older"))
        val (latest, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "latest"))
        NativeActivityRequests.cancel(latest)
        NativeActivityRequests.complete(latest, NativeActivityRequests.Receipt(true, "Late callback", "inbox:latest"))
        assertEquals(NativePhotoStatus.UNKNOWN, NativeActivityRequests.latestPhoto(chat).status)
        assertEquals(latest, NativeActivityRequests.latestPhoto(chat).requestId)
        assertNull(NativeActivityRequests.latestPhoto(chat).objectId)
        assertEquals("inbox:older", NativeActivityRequests.photo(older, chat, "older").objectId)

        val (interrupted, _) = NativeActivityRequests.create(photoOwner = NativeActivityRequests.PhotoOwner(chat, "interrupted"))
        NativeActivityRequests.complete(interrupted, NativeActivityRequests.Receipt(false, "Import interrupted", completionUnknown = true))
        assertEquals(NativePhotoStatus.UNKNOWN, NativeActivityRequests.latestPhoto(chat).status)
    }
}
