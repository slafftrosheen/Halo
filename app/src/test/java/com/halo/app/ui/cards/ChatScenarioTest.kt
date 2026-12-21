package com.halo.app.ui.cards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.R
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ChatScenarioTest {
    @get:Rule val compose = createComposeRule()

    @Test fun inlineDeckAndMapChangePageOnlyWhenCommitted() {
        val ready = androidx.compose.runtime.mutableStateOf(false)
        val reply = "~~~halo-slides\n# Trip\n- Pack\n---\n# Arrival\n- Walk\n~~~\n" +
            "~~~halo-map\n56.95|24.11|Riga\n59.44|24.75|Tallinn\n~~~"
        compose.setContent { HostlessHaloTheme {
            androidx.compose.runtime.CompositionLocalProvider(LocalChatTableOwner provides "demo") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    com.halo.app.ui.glass.components.HaloMarkdownText(reply, interactivePlots = ready.value)
                }
            }
        } }
        compose.onNodeWithText("Next").assertDoesNotExist()
        compose.runOnIdle { ready.value = true }
        compose.onAllNodesWithText("Next")[0].performClick()
        compose.onNodeWithText("Arrival").assertIsDisplayed()
        compose.onAllNodesWithText("Next")[1].performScrollTo().performClick()
        compose.onNodeWithText("Tallinn", substring = true).assertExists()
        compose.onNodeWithText("+").performScrollTo().performClick()
        compose.onNodeWithText("×2").assertExists()
    }

    @Test fun inlineSourceCanWrapAndExpand() {
        val reply = "~~~rust\n" + (1..20).joinToString("\n") { "line$it" } + "\n~~~"
        compose.setContent { HostlessHaloTheme {
            com.halo.app.ui.glass.components.HaloMarkdownText(reply)
        } }
        compose.onNodeWithText("line20", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Wrap lines").performClick()
        compose.onNodeWithText("No wrap").assertExists()
        compose.onNodeWithText("Show more").performClick()
        compose.onNodeWithText("line20", substring = true).assertExists()
    }

    @Test fun invalidPreviewsAndUntrustedToolNamesFailClosed() {
        listOf("91|0|A", "0|181|B", "NaN|0|C", "0|1|", "4|3|A|B", "1|2|A\n".repeat(17)).forEach {
            org.junit.Assert.assertNull(parseChatMap(it))
        }
        listOf("---", "# Title\n---", "a".repeat(121), "a\n---\n".repeat(25) + "b").forEach {
            org.junit.Assert.assertNull(parseChatSlides(it))
        }
        org.junit.Assert.assertNull(com.halo.app.ui.screens.home.connectorName("tool\nsend data"))
        org.junit.Assert.assertNull(com.halo.app.ui.screens.home.connectorName("https://server"))
        org.junit.Assert.assertEquals("find_notes", com.halo.app.ui.screens.home.connectorName("find_notes"))
        org.junit.Assert.assertNull(com.halo.app.ui.screens.home.appConnectorAction("unregistered"))
    }

    @Test fun officePreviewUsesDeckOrderAndRejectsEntities() {
        fun archive(vararg entries: Pair<String, String>): java.io.InputStream {
            val bytes = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(bytes).use { zip ->
                entries.forEach { (name, data) ->
                    zip.putNextEntry(java.util.zip.ZipEntry(name))
                    zip.write(data.toByteArray())
                    zip.closeEntry()
                }
            }
            return bytes.toByteArray().inputStream()
        }
        val office = archive(
            "ppt/slides/slide1.xml" to "<p><t>Last</t></p>",
            "ppt/slides/slide2.xml" to "<p><t>First</t></p>",
            "ppt/presentation.xml" to """<root xmlns:r="http://example.org/relationships"><sldId r:id="b"/><sldId r:id="a"/></root>""",
            "ppt/_rels/presentation.xml.rels" to """<root><Relationship Id="a" Target="slides/slide1.xml"/><Relationship Id="b" Target="slides/slide2.xml"/></root>""")
        org.junit.Assert.assertEquals(listOf("First", "Last"), readChatOffice(office, true).map { it.title })
        val doc = "word/document.xml"
        org.junit.Assert.assertEquals("Hello", readChatOffice(archive(doc to "<p><t>Hello</t></p>"), false).single().lines.single())
        org.junit.Assert.assertTrue(runCatching { readChatOffice(archive(doc to "<!DOCTYPE p><p/>"), false) }.isFailure)
    }

    @Test fun switchingMetricsShowsTheMatchingValue() {
        compose.setContent { HostlessHaloTheme {
            Column { SeriesPlot(requireNotNull(consoleChart("Day,Sales,Costs\nA,2,1\nB,3,4"))) }
        } }
        compose.onNodeWithText("Sales").assertIsSelected()
        compose.onNodeWithText("A   →   2").assertExists()
        compose.onNodeWithText("Costs").performClick().assertIsSelected()
        compose.onNodeWithText("A   →   1").assertExists()
    }

    @Test fun changingParametersRecalculatesTheSelectedPoint() {
        compose.setContent { HostlessHaloTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChatPlot(stringResource(R.string.plot_example))
            }
        } }
        compose.onNodeWithText("Total = 1200", substring = true).assertExists()
        compose.onNodeWithContentDescription("Monthly deposit").performScrollTo().performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0.5f) }
        compose.onNodeWithText("Total = 3000", substring = true).assertExists()
        compose.onNodeWithContentDescription("Starting balance").performScrollTo().performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0.25f) }
        compose.onNodeWithText("Total = 3250", substring = true).assertExists()
    }
}
