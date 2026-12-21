package com.halo.app.ui.toolkit

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.MeasurementPoint
import com.halo.app.data.workspace.ContentOwnership
import com.halo.app.data.workspace.FilePermissionMode
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.data.workspace.WorkspaceFileAvailability
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class MeasurePolishTest {
    @get:Rule val compose = createComposeRule()

    private val pins = listOf(MeasurementPoint(.1, .2), MeasurementPoint(.6, .2),
        MeasurementPoint(.1, .8), MeasurementPoint(.6, .8))

    @Test fun replacementPreservesTheOtherThreePinsAndUsesTheExistingEstimator() {
        val start = pins.fold(RulerHistory()) { editor, pin -> editor.tap(pin) }
        val moved = start.select(0).tap(MeasurementPoint(.35, .2))
        assertNull(moved.moving)
        assertEquals(pins.drop(1), moved.points.drop(1))
        assertEquals(20.0, HaloMeasurement.imageEstimate(100, 100, moved.points, 10.0), 1e-8)
        assertEquals(pins, moved.undo().points)
        assertEquals(moved.points, moved.undo().redo().points)
        assertEquals(moved.points, moved.commit(emptyList()).undo().points)
        assertTrue(moved.undo().commit(pins.take(2)).future.isEmpty())
        assertEquals(pins, start.tap(MeasurementPoint(.9, .9)).points)
        assertEquals(pins, start.select(2).tap(MeasurementPoint(Double.NaN, .2)).points)
        assertNull(start.select(1).select(1).moving)
    }

    @Test fun acceptsDecimalCommaAndRejectsMalformedOrTruncatedPastes() {
        assertEquals(12.5, requireNotNull(rulerCentimetres(" 12,5 ")), .0)
        assertEquals(.5, requireNotNull(rulerCentimetres(".5")), .0)
        assertEquals(100000.0, requireNotNull(rulerCentimetres("100000")), .0)
        for (invalid in listOf("0", "-1", "1e3", "100001", "0x1p2", "1.2.3", "NaN", "1cm", "1.222222222222222")) {
            assertNull(invalid, rulerCentimetres(invalid))
        }
    }

    @Test fun filenameHasOneJpegExtensionAndCannotContainPathComponents() {
        assertEquals("Hall.jpg", measurementFileName(" Hall.JPG  "))
        assertEquals("Kļavu iela.jpg", measurementFileName("Kļavu iela"))
        for (bad in listOf(".jpg", "", "a/b", "..", "a\\b", "x".repeat(101), "bad\nname")) {
            assertNull(bad, measurementFileName(bad))
        }
    }

    @Test fun userCanSelectAndCancelOneEndpointWithoutChangingThePhoto() {
        var editor by mutableStateOf(RulerHistory(pins))
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RulerEndpointChooser(editor, true) { editor = it }
                }
            }
        }
        compose.onNodeWithText("2 · Reference end").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Tap the photo to move point 2.").assertExists()
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        assertNull(editor.moving)
        assertEquals(pins, editor.points)
    }

    @Test fun invalidLengthIsVisibleAndClearableWithoutKeepingItsNumericPrefix() {
        var input by mutableStateOf("")
        compose.setContent {
            HostlessHaloTheme { RulerReferenceInput(input, true, true) { input = it } }
        }
        val badPaste = "12.12345678901234567"
        compose.onNode(hasSetTextAction()).performTextReplacement(badPaste)
        assertEquals(badPaste, input)
        compose.onNodeWithText("Enter a length above 0", substring = true).assertExists()
        compose.onNodeWithContentDescription("Clear length").performClick()
        compose.onNodeWithText("Enter the known length", substring = true).assertExists()
    }

    @Test fun previewRequiresAnExplicitSaveAndAValidName() {
        var photo by mutableStateOf(false)
        var ready by mutableStateOf(true)
        var name: String? = null
        compose.setContent {
            HostlessHaloTheme {
                MeasureReviewContent("Room", "Example", true, photo, { photo = it }, ready,
                    saving = false, failed = false, receipt = null, open = {}, cancel = {}, save = { name = it }, image = {})
            }
        }
        val confirm = compose.onNodeWithText("Save to Library")
        val field = compose.onNode(hasSetTextAction())
        compose.onNodeWithText("Include the marked photo").assertIsOff().performClick()
        assertTrue(photo)
        assertNull(name)
        field.performTextReplacement("../unsafe")
        confirm.assertIsNotEnabled()
        field.performTextReplacement("Desk")
        compose.runOnIdle { ready = false }
        confirm.assertIsNotEnabled()
        compose.runOnIdle { ready = true }
        confirm.performClick()
        assertEquals("Desk.jpg", name)
    }

    @Test fun narrowReviewKeepsOneVisibleActionForFailureSuccessAndExactOpen() {
        var saving by mutableStateOf(false)
        var failed by mutableStateOf(false)
        var receipt by mutableStateOf<WorkspaceFile?>(null)
        var opened: WorkspaceFile? = null
        val saved = WorkspaceFile(WorkspaceObjectId("reviewed-room"), Uri.EMPTY, "Kitchen.jpg", "image/jpeg",
            1400L, FilePermissionMode.OWNED_COPY, ContentOwnership.HALO_OWNED, WorkspaceFileAvailability.OWNED_LOCAL,
            "a".repeat(64))
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.height(480.dp)) {
                    MeasureReviewContent("Kitchen", "Wall 1 · 4 m · Left\n".repeat(120), false, false, {}, true,
                        saving = saving, failed = failed, receipt = receipt, open = { opened = it },
                        cancel = {}, save = { saving = true }, image = {})
                }
            }
        }
        val keep = compose.onNodeWithText("Save to Library")
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        compose.onNodeWithText("Review measurement").assert(heading)
        compose.onNodeWithText("Creates a new Studio project", substring = true).assertDoesNotExist()
        keep.assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        keep.assertIsNotEnabled()
        compose.runOnIdle { saving = false; failed = true }
        compose.onNodeWithText("Could not keep this measurement.").assertIsDisplayed()
        keep.assertIsEnabled().performClick()
        compose.runOnIdle { saving = false; failed = false; receipt = saved }
        keep.assertDoesNotExist()
        compose.onNodeWithText("Kept in Library.").assertIsDisplayed().assert(heading)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        compose.onNodeWithText("Creates a new Studio project", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").assertIsEnabled()
        val open = compose.onNodeWithText("Open Kitchen.jpg in Studio")
        open.assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertSame(saved, opened)
        compose.runOnIdle { failed = true }
        compose.onNodeWithText("Could not open this copy.", substring = true).assertIsDisplayed()
        open.assertIsDisplayed()
        keep.assertDoesNotExist()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun photoIsOnlyInTheExplicitlyIncludedVersion() {
        val image = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val plain = measurementReceipt("Ruler", "10 cm", null, pins, emptyList())
        val annotated = measurementReceipt("Ruler", "10 cm", image, pins, emptyList())
        try {
            assertTrue(plain.height < image.height)
            assertTrue(annotated.height > image.height)
            assertEquals(Color.RED, annotated.getPixel(40, 40))
            assertNotEquals(Color.RED, plain.getPixel(40, 40))
        } finally {
            plain.recycle()
            annotated.recycle()
            image.recycle()
        }
    }
}
