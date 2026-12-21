package com.halo.app.wasm

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.capture.*
import com.halo.app.data.AppDatabase
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.ui.toolkit.*
import com.halo.runtime.events.DefaultEventBus
import com.halo.sdk.runtime.Storage
import com.halo.sdk.runtime.multimodal.MediaAssetContent
import com.halo.sdk.runtime.multimodal.MediaProvenance
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Start at the wearable host delivery boundary. No radio, private photographs or network required. */
@RunWith(AndroidJUnit4::class)
class OriginalScanDeviceTest {
    private class MemoryStorage : Storage {
        private val values = mutableMapOf<String, Any>()
        override fun getString(key: String, defaultValue: String?) = values[key] as? String ?: defaultValue
        override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
        override fun getInt(key: String, defaultValue: Int) = values[key] as? Int ?: defaultValue
        override fun putInt(key: String, value: Int) { values[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun remove(key: String) { values.remove(key) }
        override fun clear() { values.clear() }
    }

    private fun photo(): MediaAssetContent {
        val image = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.WHITE)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 84f; color = Color.BLACK }
        listOf("Day" to "Value", "Monday" to "12", "Tuesday" to "24", "Wednesday" to "18").forEachIndexed { index, fields ->
            val y = 150f + index * 160f
            canvas.drawText(fields.first, 90f, y, ink)
            canvas.drawText(fields.second, 800f, y, ink)
        }
        val bytes = java.io.ByteArrayOutputStream()
        check(image.compress(Bitmap.CompressFormat.JPEG, 98, bytes))
        return MediaAssetContent(bytes.toByteArray(), "image/jpeg")
    }

    @Test fun deliveredOriginalToReviewedSheetAndVectorPdf() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "scan-test-${UUID.randomUUID()}").also { check(it.mkdir()) }
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val docs = NotebookDocumentRepository(db.notebookDocumentDao(), db)
        val notes = RoomNotebookRepository(db.notebookDao(), documents = docs)
        val files = RoomWorkspaceFileRepository(app, db, root, ownedUri = { Uri.fromFile(it) })
        val policy = WorkspaceMediaAiPolicy(db, MemoryStorage())
        val text = WorkspaceTextDocuments(app, db, notes, docs, files, RoomWorkspaceRepository(db.notebookDao()), policy)
        val events = DefaultEventBus()
        val assets = NotebookAssetRepository(app, db)
        val media = EphemeralMediaAssetStore(root, scope = scope, eventBus = events)
        val controller = ContextualCaptureController(app, media, LocalCaptureStore(app, db, notes, events),
            VisualAttachmentStore(app, media), assets, scope, policy)
        var ownedImage: File? = null
        try {
            assertFalse(withTimeout(15000) { ManualDependencyGraph.kidsPreferences.getEnabled() })
            val photo = photo()
            suspend fun deliver(quality: CaptureQuality) = controller.receive(photo, CaptureSource.MANAGED_WEARABLE_CAMERA,
                "Fixture", deviceId = "fixture", quality = quality, trigger = "SELECTED_DEVICE_FILE",
                wearableProvenance = MediaProvenance.HEYCYAN_CAMERA)
            deliver(CaptureQuality.AI_THUMBNAIL)
            val thumb = requireNotNull(controller.state.value)
            assertTrue(runCatching { controller.saveForScan(thumb.captureId, thumb.mediaRef.id) { true } }.isFailure)
            controller.discardExpected(thumb.captureId, thumb.mediaRef.id) { true }
            deliver(CaptureQuality.ORIGINAL)
            val exact = requireNotNull(controller.state.value)
            assertTrue(runCatching { controller.saveForScan(thumb.captureId, exact.mediaRef.id) { true } }.isFailure)
            val id = controller.saveForScan(exact.captureId, exact.mediaRef.id) { true }
            val metadata = requireNotNull(assets.captureProvenance(id))
            ownedImage = File(metadata.getString("localPath"))
            assertEquals("ORIGINAL", metadata.getString("quality"))
            val event = withTimeout(3000) { controller.navigation.first() } as ContextualCaptureNavigation.Scan
            assertEquals(id, event.objectId)
            assertFalse(policy.permitsObject(id, false))
            assertTrue(runCatching { assets.openScanOriginal(db, policy, id, "0".repeat(64)) }.isFailure)
            val (source, bytes) = assets.openScanOriginal(db, policy, id, event.digest)
            assertArrayEquals(photo.bytes, bytes)
            val lines = scanFrameText(decodeScanOriginal(bytes))
            val table = WorkspaceCsv.parse(scanRows(scanTableText(lines)))
            assertEquals(4, table.rows.size)
            assertEquals(listOf("12", "24", "18"), table.rows.drop(1).map { it.last() })
            assertEquals(1, table.scanColumn())
            val request = UUID.randomUUID().toString()
            val sheet = text.createReviewedScan("Scan", table, true, 1, source, request) {}
            assertEquals(id, text.scanPhoto(sheet.id, sheet.revision))
            assertTrue(runCatching { text.createReviewedScan("Scan", table, true, 1, source, request) {} }.isFailure)
            val selection = SheetChartSelection(sheet.id, sheet.revision, 1, listOf(1, 2, 3))
            val chart = text.sheetReports.preview(selection)
            assertEquals("54", chart.points.sumOf { it.value }.toPlainString())
            val report = text.sheetReports.save(selection, SheetChartKind.BAR, SheetReportLabels("Расходы", "EUR"))
            val reportId = report.getString("reportId")
            val file = text.exportPaginatedNote(reportId, report.getLong("reportRevision"), false, 1, 1)
            val local = File(requireNotNull(db.workspaceFileDao().getFile(file.objectId.value)?.ownedCopyPath))
            PdfRenderer(ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                pdf.openPage(0).use { page ->
                    val rendered = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    var teal = 0
                    for (x in 0 until page.width step 2) for (y in 0 until page.height step 2) {
                        val pixel = rendered.getPixel(x, y)
                        if (Color.green(pixel) - Color.red(pixel) > 60 && Color.blue(pixel) > 65) teal++
                    }
                    assertTrue("No vector bars in exported PDF", teal > 100)
                }
            }
            policy.setAccess(id, WorkspaceAiAccess.EXCLUDE_FROM_AI)
            assertTrue(runCatching { text.scanPhoto(sheet.id, sheet.revision) }.isFailure)
            assertTrue(runCatching { assets.openScanOriginal(db, policy, id, event.digest) }.isFailure)
        } finally {
            scope.cancel()
            db.close()
            ownedImage?.takeIf { it.canonicalFile.parentFile == File(app.filesDir, "captures/images").canonicalFile }?.delete()
            check(root.canonicalFile.parentFile == app.cacheDir.canonicalFile)
            root.deleteRecursively()
        }
        Unit
    }
}
