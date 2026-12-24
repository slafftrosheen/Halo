package com.halo.app.capture

import com.halo.sdk.runtime.wearables.media.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class GlassesBatchTest {
    @Test fun burstWaitsForFirstFileAndResetsForAnUnstableNewPhoto() = runBlocking {
        val f = Fixture()
        val grant = DeviceMediaWatch("pair", f.select().sourceVersion, setOf("PHOTO"), false, finishAfterBurst = true)
        f.grant = grant
        repeat(5) { f.listings.add(f.files) }
        val one = f.files + DeviceMediaEntry("first", "first.jpg", "PHOTO", 3)
        repeat(5) { f.listings.add(one) }
        val next = DeviceMediaEntry("second", "second.jpg", "PHOTO", 3)
        f.listings.add(one + next.copy(size = 1))
        repeat(2) { f.listings.add(one + next) }
        repeat(6) { f.listings.add(one + next + DeviceMediaEntry("v$it", "clip.mp4", "VIDEO", 3)) }
        val done = f.manager.importApproved(grant)
        assertEquals(listOf("first", "second"), f.stored)
        assertTrue(done.finishedQuiet)
        assertEquals(4, done.quietChecks)
        assertEquals(2, f.listings.size)
    }

    private class Fixture : DeviceMediaSession, DeviceMediaTransport {
        var foreground = true
        var grant: DeviceMediaGrant? = null
        val listings = ArrayDeque<List<DeviceMediaEntry>>()
        override suspend fun nextFiles() = listings.removeFirstOrNull()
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

    @Test fun watchWaitsForStableEntryAndOnlyCopiesNewSelectedKindsOnce() = runBlocking {
        val f = Fixture()
        val baseline = f.select()
        val watch = DeviceMediaWatch("pair", baseline.sourceVersion, setOf("PHOTO"), false)
        f.grant = watch
        f.foreground = false
        val photo = DeviceMediaEntry("new", "new.jpg", "PHOTO", 3)
        val mixed = f.files + DeviceMediaEntry("audio", "song.mp3", "AUDIO", 3)
        f.listings.add(mixed + photo.copy(size = 1))
        f.listings.add(mixed + photo)
        repeat(3) { f.listings.add(mixed + photo) }
        f.receiving = { assertEquals(2, f.listings.size) }
        val state = f.manager.importApproved(watch)
        assertEquals("COMPLETED", state.phase)
        assertTrue(state.automatic)
        assertEquals(listOf("new"), f.stored)
        assertTrue(runCatching { f.manager.importApproved(watch) }.isFailure)
    }

    @Test fun watchHasTypeAndCountLimitsAndRequiresExactGrant() = runBlocking {
        val f = Fixture()
        f.files = List(25) { DeviceMediaEntry("id$it", "$it.jpg", "PHOTO", 3) }
        val baseline = f.select()
        val types = mutableSetOf("PHOTO")
        val watch = DeviceMediaWatch("pair", baseline.sourceVersion, types, true)
        types.clear()
        assertTrue(runCatching { DeviceMediaWatch("pair", baseline.sourceVersion, setOf("UNKNOWN"), true) }.isFailure)
        assertTrue(runCatching { f.manager.importApproved(watch) }.isFailure)
        f.grant = watch
        assertEquals(16, f.manager.importApproved(watch).saved.size)
        assertEquals(16, f.stored.distinct().size)
    }

    @Test fun watchRevocationPreventsFurtherSaves() = runBlocking {
        val f = Fixture()
        val watch = DeviceMediaWatch("pair", f.select().sourceVersion, setOf("PHOTO"), true)
        f.grant = watch
        f.receiving = { if (it == "b") f.grant = null }
        assertTrue(runCatching { f.manager.importApproved(watch) }.isFailure)
        assertEquals(listOf("a"), f.stored)
    }

    @Test fun replacedOldFileAndUnstablePhotoAreNotImported() = runBlocking {
        val f = Fixture()
        val watch = DeviceMediaWatch("pair", f.select().sourceVersion, setOf("PHOTO"), false)
        f.grant = watch
        val changed = f.files.map { it.copy(name = "changed.jpg") }
        f.listings.add(changed)
        f.listings.add(changed + DeviceMediaEntry("new", "new.jpg", "PHOTO"))
        f.manager.importApproved(watch)
        assertTrue(f.stored.isEmpty())
    }

    @Test fun oneFileGrantStopsAfterOneAttemptEvenWhenItFails() = runBlocking {
        val f = Fixture()
        val version = f.select().sourceVersion
        for (limit in listOf(0,17)) assertTrue(runCatching {
            DeviceMediaWatch("pair", version, setOf("PHOTO"), true, fileLimit = limit)
        }.isFailure)
        val grant = DeviceMediaWatch("pair", version, setOf("PHOTO"), true, fileLimit = 1)
        f.grant = grant
        f.receiving = { error("Unavailable") }
        val state = f.manager.importApproved(grant)
        assertEquals(1, state.totalItems)
        assertEquals("PARTIAL", state.phase)
        assertEquals(listOf("a"), state.failedFiles.map { it.id })
        assertTrue(f.stored.isEmpty())
    }

    @Test fun pauseFinishesCurrentItemAndRechecksListingBeforeNextSave() = runBlocking {
        val f = Fixture()
        val grant = DeviceMediaWatch("pair", f.select().sourceVersion, setOf("PHOTO"), true, fileLimit = 2)
        f.grant = grant
        f.receiving = { if (it == "a") grant.setPaused(true) }
        f.listings.addLast(f.files.filter { it.id != "b" })
        val result = async { f.manager.importApproved(grant) }
        withTimeout(3000) { f.manager.state.first { it.phase == "PAUSED" } }
        assertTrue(f.manager.state.value.busy)
        assertEquals(listOf("a"), f.stored)
        grant.setPaused(false)
        assertEquals("COMPLETED", result.await().phase)
        assertEquals(listOf("a", "c"), f.stored)
    }

    @Test fun oversizeItemsLeaveRoomForSmallFilesAndSummaryBelongsToOneWatch() = runBlocking {
        val f = Fixture()
        f.files = listOf(f.files[0].copy(size = 11L * 1024 * 1024), f.files[1])
        val version = f.select().sourceVersion
        assertTrue(runCatching { DeviceMediaWatch("pair", version, setOf("PHOTO"), true, maxMiB = 0) }.isFailure)
        val watch = DeviceMediaWatch("pair", version, setOf("PHOTO"), true, fileLimit = 1, maxMiB = 10)
        f.grant = watch
        val result = f.manager.importApproved(watch)
        assertEquals(listOf("b"), f.stored)
        assertEquals(1, result.skippedLarge)
        val summary = requireNotNull(SyncSummary.from(watch, result))
        assertEquals(1, summary.added)
        assertEquals(1, summary.skipped)
        assertNull(SyncSummary.from(watch, result.copy(syncVersion = "another")))
        assertNull(SyncSummary.from(watch, result.copy(deviceId = "another")))
        val file = result.saved.single()
        val totals = requireNotNull(SyncSummary.from(watch, result.copy(saved = listOf(
            file.copy(alreadyImported = true), file.copy(alreadyImported = true, inTrash = true)))))
        assertEquals(0, totals.added)
        assertEquals(1, totals.existing)
        assertEquals(1, totals.trash)
    }
}
