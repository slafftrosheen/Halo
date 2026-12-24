package com.halo.app.cross

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.ui.cards.PlotGallery
import com.halo.app.ui.theme.*
import com.halo.app.ui.toolkit.*
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrossDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Before fun syntheticOnly() {
        assumeTrue(Build.MODEL.contains("sdk",true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
    }

    @Test fun reopenOnlyFlattenedPixels() {
        val source = Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        source.density = 120
        android.graphics.Canvas(source).drawText("HiddenCode",70f,105f,android.graphics.Paint().apply {
            textSize = 14f
            color = Color.WHITE
        })
        val proof = pictureCopy(source,listOf(Rect(64,64,192,192)),Rect(32,32,224,224),0)
        val decoded = BitmapFactory.decodeByteArray(proof.bytes,0,proof.bytes.size)
        assertEquals(192,decoded.width)
        assertEquals(Color.BLACK,decoded.getPixel(96,96))
        assertEquals(Color.RED,decoded.getPixel(0,0))
        assertEquals(Color.RED,source.getPixel(128,128))
        val temp = File.createTempFile("proof",".pdf",InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            temp.writeBytes(picturePdf(proof.image))
            PdfRenderer(ParcelFileDescriptor.open(temp,ParcelFileDescriptor.MODE_READ_ONLY)).use { doc ->
                assertEquals(1,doc.pageCount)
                doc.openPage(0).use { page ->
                    val rendered = Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888)
                    page.render(rendered,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    assertTrue(Color.red(rendered.getPixel(128,128)) < 10)
                    assertTrue(Color.red(rendered.getPixel(10,10)) > 240)
                    if (Build.VERSION.SDK_INT >= 35) {
                        val parts = page.textContents.map { it.text }
                        assertTrue("Unexpected text lengths: ${parts.map { it.length }}",parts.all { it.isEmpty() })
                        assertTrue(page.searchText("HiddenCode").isEmpty())
                    }
                }
            }
        } finally { temp.delete() }
        val copy = pictureCopy(source,emptyList(),null,102400)
        assertTrue(copy.bytes.size <= 102400)
        val card = textCard("Rīga · Halo",1)
        assertEquals(1080,BitmapFactory.decodeByteArray(card.second,0,card.second.size).width)
    }

    @Test fun ledgerSurvivesReopeningAndRejectsDuplicateScan() {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,java.util.UUID.randomUUID().toString())
        check(root.mkdir())
        try {
            kotlinx.coroutines.runBlocking {
                val draft = BookEdit(BookAction.EXPENSE,java.time.LocalDate.now(),title = "Lunch",
                    amount = "4.20",currency = "EUR",category = "Food",receipt = receiptKey("Cafe total 4,20 EUR"))
                val first = DailyBook.access(root,"empty",draft) {}
                assertEquals(first,DailyBook.access(root) {})
                assertTrue(runCatching { DailyBook.access(root,first.version,draft) {} }.isFailure)
                assertEquals(1,DailyBook.access(root) {}.rows.size)
                assertEquals(2,DailyBook.access(root,first.version,draft.copy(allowDuplicate = true)) {}.rows.size)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun reviewTranscriptAndUndo() {
        var lines by mutableStateOf(listOf(HaloRecordCaption(1000,2500,"example")))
        var seek = -1
        var range = HaloRecordWindow(0,3000)
        compose.setContent {
            HaloTheme(darkTheme = false,palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(320.dp)) {
                    TranscriptDesk(lines,range,true,{ seek = it },{ lines = it },{ range = it })
                }
            }
        }
        compose.onNodeWithText("Edit transcript and range").performClick()
        compose.onNodeWithText("▶",substring = true).performClick()
        compose.onNodeWithText("example").performClick()
        compose.onNodeWithText("example").performTextReplacement("updated")
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals("updated",lines.single().text); assertEquals(1000,seek) }
        compose.onNodeWithText("Undo edit").performClick()
        compose.onNodeWithText("example").assertIsDisplayed()
        compose.onNodeWithText("From").performClick()
        compose.onNodeWithText("To").performClick()
        compose.onNodeWithText("Use this range").performClick()
        compose.runOnIdle { assertEquals(HaloRecordWindow(1000,2500),range) }
    }

    @Test fun todayIsVisibleOnNarrowScreenAndCanBeUndone() {
        val today = java.time.LocalDate.of(2026,12,24)
        val add = BookEdit(BookAction.HABIT,today,title = "Stretch")
        var state by mutableStateOf(BookState().apply(add,today,"habit"))
        compose.setContent {
            HaloTheme(darkTheme = false,palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(288.dp)) {
                    BookItem(state.rows.single(),today,true,
                        { state = state.apply(it,today,java.util.UUID.randomUUID().toString()) },{}, {})
                }
            }
        }
        val day = compose.onNodeWithContentDescription("Stretch · $today")
        day.assertIsDisplayed().assertIsNotSelected().performClick()
        day.assertIsSelected().performClick()
        day.assertIsNotSelected()
        compose.runOnIdle { assertTrue(state.rows.single().checks.isEmpty()) }
    }

    @Test fun plotGallerySwitchesOnNarrowScreen() {
        compose.setContent {
            HaloTheme(darkTheme = true,palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(320.dp)) { PlotGallery() }
            }
        }
        compose.onNodeWithText("Line").performClick().assertIsSelected()
        compose.onNodeWithText("Wave").performClick().assertIsSelected()
    }
}
