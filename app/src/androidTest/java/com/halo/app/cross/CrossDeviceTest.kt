package com.halo.app.cross

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.halo.app.di.tools.host.ScanPaperTextTools
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.tools.RunToolScope
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.*
import org.json.JSONObject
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

    @Test fun narrowPageReviewRequiresEveryIncludedPage() {
        val pages = List(3) { Bitmap.createBitmap(320,220,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) } }
        val paper = ScanPaperTextDraft(pages,{}, { "Page $it" },"?")
        compose.setContent {
            HaloTheme(darkTheme = false,palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(288.dp)) { PaperPrivacyButton(paper,0,emptySet()) }
            }
        }
        compose.onNodeWithText("Redact multiple pages",substring = true).performClick()
        compose.onNodeWithText("Prepare PDF").assertDoesNotExist()
        compose.onNodeWithText("Mark page reviewed").performClick()
        compose.onNodeWithText("Included").performScrollTo().performClick()
        compose.onNodeWithText("Next unchecked page").performClick()
        compose.onNodeWithText("Mark page reviewed").performClick()
        compose.onNodeWithText("Prepare PDF").assertIsEnabled()
        compose.onNodeWithText("Page 2",substring = true).performClick()
        compose.onNodeWithText("Excluded").performScrollTo().performClick()
        compose.onNodeWithText("Prepare PDF").assertDoesNotExist()
        compose.onNodeWithText("Mark page reviewed").assertIsEnabled()
    }

    @Test fun reviewedPagesOnlyAndNoRecoverableText() {
        val pages = listOf(Color.RED,Color.GREEN,Color.BLUE).map {
            Bitmap.createBitmap(200,200,Bitmap.Config.ARGB_8888).apply { eraseColor(it) }
        }
        val candidates = locatePrivateLines(listOf(
            HaloScanLine("sample@example.com",Rect(50,50,150,150),0),
            HaloScanLine("Phone +370 123 4567",null,1),
            HaloScanLine("Normal",Rect(2,2,6,6),2)),200,200)
        assertEquals(1,candidates.missedLocations)
        assertEquals(listOf(Rect(44,44,156,156)),candidates.boxes)
        assertTrue(locatePrivateLines(emptyList(),10,10).unreadable)
        val mask = PageMasks(reviewed = true).edit(candidates.boxes)
        assertFalse(mask.reviewed)
        assertTrue(mask.undo().areas.isEmpty())
        val initial = listOf(mask,PageMasks(included = false),PageMasks(reviewed = true))
        assertTrue(runCatching { reviewedPaper(pages,initial) {} }.isFailure)
        val approved = initial.toMutableList().apply { set(0,mask.copy(reviewed = true)) }
        val bytes = reviewedPaper(pages,approved) {}
        val file = File.createTempFile("verified-pages",".pdf",InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            file.writeBytes(bytes)
            PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use { doc ->
                assertEquals(2,doc.pageCount)
                repeat(2) { index ->
                    doc.openPage(index).use { page ->
                        val result = Bitmap.createBitmap(200,200,Bitmap.Config.ARGB_8888)
                        page.render(result,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        if (Build.VERSION.SDK_INT >= 35) assertTrue(page.textContents.all { it.text.isEmpty() })
                        if (index == 0) {
                            assertTrue(Color.red(result.getPixel(8,8)) > 240)
                            assertTrue(Color.red(result.getPixel(100,100)) < 10)
                        } else assertTrue(Color.blue(result.getPixel(100,100)) > 240)
                    }
                }
            }
        } finally { file.delete() }
        assertEquals(Color.RED,pages.first().getPixel(100,100))
        assertTrue(runCatching { reviewedPaper(pages,approved) { error("Revoked") } }.isFailure)
    }

    @Test fun activePaperHasBoundedLocalReportAndRejectsChangedContent() = runBlocking {
        val page = Bitmap.createBitmap(760,200,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        android.graphics.Canvas(page).drawText("sample@example.com",32f,110f,
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f; color = Color.BLACK })
        val paper = ScanPaperTextDraft(listOf(page,requireNotNull(page.copy(Bitmap.Config.ARGB_8888,false))),{}, { "Page $it" },"?")
        val actions = ScanPaperTextTools { true }
        val call = ToolCall("review",ScanPaperTextTools.PRIVACY,mapOf("sessionToken" to paper.token,"sourceVersion" to paper.revision))
        withContext(Dispatchers.Main) {
            ScanPaperTextSessions.enter(paper)
            try {
                assertTrue(actions.execute(call) is ToolExecutionResult.Rejected)
                withContext(RunToolScope(AgentRunId("remote"),targetIsLocal = false)) {
                    assertTrue(actions.execute(call) is ToolExecutionResult.Rejected)
                }
                withContext(RunToolScope(AgentRunId("local"))) {
                    val result = actions.execute(call)
                    assertTrue("Unexpected result type ${result.javaClass.simpleName}, unchanged=${paper.unchanged()}, active=${ScanPaperTextSessions.current === paper}",result is ToolExecutionResult.Success)
                    val response = result as ToolExecutionResult.Success
                    val report = JSONObject(response.output).getJSONArray("pages")
                    assertEquals(2,report.length())
                    assertFalse(response.output.contains("sample"))
                    assertFalse(response.output.contains("example.com"))
                    assertTrue(report.getJSONObject(0).getInt("suggestions") > 0)
                    assertTrue(paper.read().text.contains("sample", ignoreCase = true))
                    assertTrue(paper.unchanged())
                    page.eraseColor(Color.BLACK)
                    assertTrue(actions.execute(call) is ToolExecutionResult.Rejected)
                }
            } finally { ScanPaperTextSessions.leave(paper) }
        }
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

    @Test fun tableFromJsonSwitchesToChartAt320dp() {
        compose.setContent {
            HaloTheme(darkTheme = true,palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                    DataWorkbench("""[{"Item":"Tea","Amount":-2},{"Item":"Coffee","Amount":7}]""",initial = DataMode.JSON)
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Table").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Table").performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Amount").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Amount").onFirst().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Bar chart").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Bar chart").performScrollTo().performClick()
        compose.onNodeWithText("Tea  ·  -2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Coffee  ·  7").performScrollTo().performClick()
        compose.onNodeWithText("Item  ·  Coffee",substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun colorCssAndPixelsAgreeWithDirection() {
        val png = gradientPng(Color.RED,Color.BLUE,true)
        val decoded = BitmapFactory.decodeByteArray(png,0,png.size)
        assertEquals(1200,decoded.width)
        assertEquals(600,decoded.height)
        assertTrue(Color.red(decoded.getPixel(1100,0)) > 250)
        assertTrue(Color.blue(decoded.getPixel(50,599)) > 250)
        compose.setContent {
            HaloTheme(darkTheme = true,palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                    DataWorkbench("#FF0000\n#0000FF",initial = DataMode.COLORS)
                }
            }
        }
        compose.onNodeWithText("Vertical").performScrollTo().performClick()
        compose.onNodeWithText("Swap colors").performScrollTo().performClick()
        compose.onNodeWithText("linear-gradient(180deg, #0000FF, #FF0000)").performScrollTo().assertIsDisplayed()
    }

    @Test fun excerptToolsRespectLocalAuthorityAndReturnComputedResults() = runBlocking {
        val host = com.halo.app.di.tools.host.InlineReviewTools(InstrumentationRegistry.getInstrumentation().targetContext) { true }
        val call = ToolCall("csv","halo_explore_csv",mapOf("text" to "Day,Value\nMon,4\nTue,9",
            "column" to "2","filter" to "","order" to "DESC"))
        assertTrue(host.execute(call) is ToolExecutionResult.Rejected)
        withContext(RunToolScope(AgentRunId("remote"),targetIsLocal = false)) {
            assertTrue(host.execute(call) is ToolExecutionResult.Rejected)
        }
        withContext(RunToolScope(AgentRunId("local"))) {
            val result = host.execute(call) as ToolExecutionResult.Success
            assertEquals("13",JSONObject(result.output).getString("total"))
            assertEquals("9",JSONObject(result.output).getJSONArray("preview").getString(0))
        }
    }
}
