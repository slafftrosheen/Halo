package com.halo.app.capture

import com.halo.sdk.runtime.wearables.media.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GlassesBatchTest {
    private class Fixture : DeviceMediaSession, DeviceMediaTransport {
        var foreground = true
        var grant: DeviceMediaBatch? = null
        var receiving: (String) -> Unit = {}
        var stored = mutableListOf<String>()
        override var files = listOf("a", "b", "c").map { DeviceMediaEntry(it, "$it.jpg", "PHOTO", 3) }
        val manager = DeviceMediaManager(this, DeviceMediaImporter { _, file, download, allowed ->
            check(allowed())
            stored.add(file.id)
            DeviceMediaSavedFile(file.id, download.sha256, file.name, "image/jpeg")
        }, { foreground }, { it === grant })
        override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean,
            block: suspend (DeviceMediaSession) -> T): T {
            check(allowed())
            return block(this)
        }
        override suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload {
            receiving(file.id)
            progress(3, 3)
            return DeviceMediaDownload("fixture", "a".repeat(64), 3)
        }
        suspend fun select(): DeviceMediaBatch {
            val state = manager.refresh("pair")
            return DeviceMediaBatch("pair", state.sourceVersion, state.files.take(2).map { it.token }.toSet())
                .also { grant = it }
        }
    }

    @Test fun onlyOriginalSelectionSurvivesAppSwitchAndCannotReplay() = runBlocking {
        val f = Fixture()
        val batch = f.select()
        f.foreground = false
        val copy = DeviceMediaBatch(batch.deviceId, batch.sourceVersion, batch.tokens)
        assertTrue(runCatching { f.manager.importApproved(copy) }.isFailure)
        assertTrue(runCatching { f.manager.importSelected("pair", batch.sourceVersion, batch.tokens) }.isFailure)
        assertEquals("COMPLETED", f.manager.importApproved(batch).phase)
        assertTrue(runCatching { f.manager.importApproved(batch) }.isFailure)
        assertEquals(listOf("a", "b"), f.stored)
    }

    @Test fun revocationDiscardsInflightAndRetainsReceiptForCompletedFiles() = runBlocking {
        val f = Fixture()
        val batch = f.select()
        f.receiving = { if (it == "b") f.grant = null }
        assertTrue(runCatching { f.manager.importApproved(batch) }.isFailure)
        assertEquals("FAILED", f.manager.state.value.phase)
        assertEquals(listOf("a"), f.stored)
        assertEquals("a", f.manager.state.value.saved.single().objectId)
    }

    @Test fun manifestChangeRequiresReselection() = runBlocking {
        val f = Fixture()
        val batch = f.select()
        f.files = f.files.map { it.copy(size = 7) }
        assertTrue(runCatching { f.manager.importApproved(batch) }.isFailure)
        assertTrue(f.stored.isEmpty())
    }

    @Test fun failedItemsRemainIndividuallyReviewable() = runBlocking {
        val f = Fixture()
        val batch = f.select()
        f.receiving = { if (it == "a") error("Interrupted") }
        val state = f.manager.importApproved(batch)
        assertEquals("PARTIAL", state.phase)
        assertEquals("a", state.failedFiles.single().id)
        assertEquals(listOf("b"), f.stored)
    }
}
