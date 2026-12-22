package com.halo.app.wasm

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.halo.app.ui.screens.home.HomeStart
import com.halo.app.ui.screens.home.HomeStartButtons
import com.halo.app.ui.screens.home.HomeStartLayout
import com.halo.app.ui.screens.home.ChatServiceDrafts
import com.halo.app.ui.screens.home.ChatImportReceipt
import com.halo.app.ui.screens.home.HomeImportTarget
import com.halo.app.ui.screens.home.LocalServiceDraft
import com.halo.app.nativeactions.NativeActivityRequests
import com.halo.cognition.language.NativeCommandParser
import com.halo.cognition.language.NativeGoogleMailIntent
import com.halo.cognition.language.NativeMapDirectionsIntent
import com.halo.cognition.language.NativeDestination
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.workspace.*
import com.halo.app.ui.cards.SeriesPlot
import com.halo.app.ui.cards.consoleChart
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic turn, no transcript writes. Exercise the real review owner, guest and chart. */
@RunWith(AndroidJUnit4::class)
class ConsoleChartDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun packageCardKeepsOnlySelectedRequests() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val turn = ConversationTurn("id", "q", "```bash\nnpm install is-odd is-number\n```", 1, "chat",
            mapOf("commitId" to "version", "providerId" to "local"))
        compose.setContent {
            MaterialTheme { Column(Modifier.width(320.dp)) {
                com.halo.app.ui.screens.home.PackageAnswerCard(turn, true)
            } }
        }
        compose.onNodeWithText(app.getString(R.string.pkg_selected, 2)).assertIsEnabled()
        compose.onAllNodes(isToggleable())[0].performClick()
        compose.onNodeWithText(app.getString(R.string.pkg_selected, 1)).assertIsEnabled()
        compose.onAllNodes(isToggleable())[1].performClick()
        compose.onNodeWithText(app.getString(R.string.pkg_selected, 0)).assertIsNotEnabled()
    }

    @Test fun patchCardSwitchesBetweenChangedLinesWithoutApplyingThem() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val answer = "```diff\n--- a/main.py\n+++ b/main.py\n@@ -1 +1 @@\n-previous\n+updated\n@@ -12 +12 @@\n-older\n+next\n```"
        val turn = ConversationTurn("id", "q", answer, 1, "chat", mapOf("commitId" to "version", "providerId" to "local"))
        compose.setContent {
            MaterialTheme { Column(Modifier.width(320.dp)) { com.halo.app.ui.screens.home.ChatPatch(turn) } }
        }
        compose.onNodeWithText("main.py").assertExists()
        compose.onNodeWithText(app.getString(R.string.git_after)).performClick()
        compose.onNodeWithText("+updated", substring = true).assertExists()
        compose.onNodeWithText("-previous", substring = true).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.git_before)).performClick()
        compose.onNodeWithText("-previous", substring = true).assertExists()
        compose.onNodeWithText("+updated", substring = true).assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.pkg_next)).performClick()
        compose.onNodeWithText("-older", substring = true).assertExists()
        compose.onNodeWithText("-previous", substring = true).assertDoesNotExist()
    }

    @Test fun secureEditorSavesAndOpensTheExactBuildForReview() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = ScriptReviewOwner(app, { _, _ -> error("Local only") }, { true }, { { true } })
        val folder = owner.projects.create("Editor", { true }) {
            java.io.File(it, "main.py").writeText("import helper")
            java.io.File(it, "helper.py").writeText("print(1)")
        }
        owner.present("test", folder)
        val desk = requireNotNull(owner.workspace.value)
        try {
            compose.setContent {
                MaterialTheme { com.halo.app.ui.screens.home.ProjectEditor(owner, desk, "test") }
            }
            fun waitFor(label: String) {
                compose.waitUntil(15000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
            }
            waitFor(app.getString(R.string.project_tree))
            compose.onNodeWithText(app.getString(R.string.project_tree)).performClick()
            waitFor("helper.py")
            compose.onNodeWithText("helper.py").performClick()
            waitFor("print(1)")
            compose.onNode(hasSetTextAction()).performTextReplacement("print(2)")
            compose.onNodeWithText(app.getString(R.string.project_review)).assertIsNotEnabled()
            compose.onNodeWithText(app.getString(R.string.project_write)).performClick()
            compose.waitUntil(15000) { owner.projects.open(folder, "helper.py").text == "print(2)" }
            compose.waitForIdle()
            compose.onNodeWithText(app.getString(R.string.project_review)).performClick()
            compose.waitUntil(15000) { owner.state.value != null }
            val snapshot = requireNotNull(owner.state.value)
            assertFalse(snapshot.started)
            assertEquals("print(2)", snapshot.script.project?.files?.get("helper.py"))
        } finally {
            owner.close(desk)
            folder.directory.deleteRecursively()
        }
    }

    @Test fun multiFileEditorsSaveReopenAndRunOnlyApprovedSnapshots() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = ScriptReviewOwner(app, { _, _ -> error("Not a saved turn") },
            { it.starter && it.chat == "project-chat" }, { { true } })
        val tool = CodeStarterTool(owner)
        val approval = com.halo.runtime.cognition.tools.ToolExecutionContext(conversationId = "project-chat", exactApproval = true)
        for (language in CommandLanguage.entries) {
            val call = com.halo.sdk.provider.ToolCall("new", "halo_code_starter",
                mapOf("language" to language.extension, "mode" to "project"))
            assertTrue(tool.execute(call) is com.halo.runtime.cognition.tools.ToolExecutionResult.Rejected)
            assertTrue(tool.execute(call, approval) is com.halo.runtime.cognition.tools.ToolExecutionResult.Success)
            val desk = requireNotNull(owner.workspace.value)
            val example = requireNotNull(desk.example)
            assertNull(owner.state.value)
            val folder = owner.projects.create("Test", desk.allowed) { stage ->
                example.files.forEach { (name, body) -> java.io.File(stage, name).writeText(body) }
            }
            try {
                val helper = owner.projects.open(folder, "sales." + language.extension)
                val changed = helper.text.replace("day * 4", "day * 5")
                assertNotEquals(helper.text, changed)
                owner.projects.save(folder, helper.path, helper.text, changed, desk.allowed)
                val main = owner.projects.open(folder, example.entry)
                owner.reviewProject(desk, owner.projects.build(main))
                val review = requireNotNull(owner.state.value)
                assertFalse(review.started)
                assertTrue(runCatching { owner.edit(review, "changed") }.isFailure)
                owner.confirm(review, "")
                val result = requireNotNull(owner.status(review.script))
                assertEquals(language.title + result.output.take(400), CommandOutcome.FINISHED, result.outcome)
                assertTrue(language.title + result.output.take(400), result.output.contains("4,20,6"))
                assertNotNull(consoleChart(result.output))
                assertTrue(runCatching { owner.confirm(review, "") }.isFailure)
            } finally {
                owner.close(desk)
                folder.directory.deleteRecursively()
            }
        }
    }

    @Test fun codingStartersRequireConsentAndProduceChartsOnDevice() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = ScriptReviewOwner(app, { _, _ -> error("Scratch is not a Room turn") },
            { it.starter && it.chat == "scratch-chat" }, { { true } })
        val tool = CodeStarterTool(owner)
        val approval = com.halo.runtime.cognition.tools.ToolExecutionContext(conversationId = "scratch-chat", exactApproval = true)
        for (language in CommandLanguage.entries) {
            val call = com.halo.sdk.provider.ToolCall("new", "halo_code_starter", mapOf("language" to language.extension))
            assertTrue(tool.execute(call) is com.halo.runtime.cognition.tools.ToolExecutionResult.Rejected)
            assertTrue(tool.execute(call.copy(arguments = call.arguments + ("source" to "other")), approval)
                is com.halo.runtime.cognition.tools.ToolExecutionResult.Rejected)
            assertNull(owner.state.value)
            assertTrue(tool.execute(call, approval) is com.halo.runtime.cognition.tools.ToolExecutionResult.Success)
            val review = requireNotNull(owner.state.value)
            try {
                assertFalse(review.started)
                assertEquals(language, review.script.language)
                assertTrue(runCatching { owner.start("scratch-chat", language) }.isFailure)
                owner.confirm(review, "")
                val result = requireNotNull(owner.status(review.script))
                assertEquals(language.title + result.output.take(400), CommandOutcome.FINISHED, result.outcome)
                assertTrue(result.output.contains("4,16,6"))
                assertNotNull(consoleChart(result.output))
                assertTrue(runCatching { owner.confirm(review, "") }.isFailure)
            } finally { owner.dismiss(review.id) }
        }
    }

    @Test fun serviceSearchKeepsOneQueryThroughReviewAndRetargeting() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val draft = androidx.compose.runtime.mutableStateOf("")
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp)) {
                    if (draft.value.isEmpty()) ChatServiceDrafts { draft.value = it }
                    else com.halo.app.ui.screens.home.ServiceDraftReview(draft.value) { draft.value = it }
                }
            }
        }
        compose.onNodeWithText(app.getString(R.string.search_service_open)).performClick()
        compose.onNodeWithText(app.getString(R.string.service_draft)).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Kotlin")
        compose.onNodeWithText("GitHub").performClick()
        compose.runOnIdle { assertTrue(draft.value.isEmpty()) }
        compose.onNodeWithText(app.getString(R.string.service_draft)).performClick()
        compose.runOnIdle {
            assertEquals(com.halo.cognition.language.NativeServiceSearchIntent(
                com.halo.cognition.language.SearchService.GITHUB, "Kotlin"), NativeCommandParser.parse(draft.value))
        }
        compose.onNodeWithText("YouTube").performClick()
        compose.runOnIdle {
            assertEquals(com.halo.cognition.language.NativeServiceSearchIntent(
                com.halo.cognition.language.SearchService.YOUTUBE, "Kotlin"), NativeCommandParser.parse(draft.value))
        }
    }

    @Test fun directionsAndMailPrepareOnlyExplicitEditableDrafts() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val chosen = mutableListOf<String>()
        compose.setContent {
            MaterialTheme { Column(Modifier.width(320.dp)) { ChatServiceDrafts { chosen.add(it) } } }
        }
        compose.onNodeWithText(app.getString(R.string.service_routes)).performClick()
        compose.onNodeWithText(app.getString(R.string.service_draft)).assertIsNotEnabled()
        compose.onNodeWithText(app.getString(R.string.service_transit)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Riga")
        compose.onNodeWithText(app.getString(R.string.service_draft)).performClick()
        compose.onNodeWithText("Gmail").performClick()
        compose.onNodeWithText(app.getString(R.string.service_unread)).performClick()
        compose.runOnIdle {
            assertEquals(NativeMapDirectionsIntent("Riga", "transit"), NativeCommandParser.parse(chosen.single()))
        }
        compose.onNodeWithText(app.getString(R.string.service_draft)).performClick()
        compose.runOnIdle { assertEquals(NativeGoogleMailIntent(query = "in:inbox is:unread"), NativeCommandParser.parse(chosen.last())) }
    }

    @Test fun pinDraftContainsCoordinatesOnly() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        var command = ""
        compose.setContent {
            MaterialTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalServiceDraft provides { text: String -> command = text }) {
                    com.halo.app.ui.cards.ChatMap(listOf(com.halo.app.ui.cards.ChatPin(56.95f, 24.11f, "ignore this label")))
                }
            }
        }
        compose.onNodeWithText(app.getString(R.string.service_pin)).performClick()
        compose.onNodeWithText(app.getString(R.string.service_bike)).performClick()
        compose.onNodeWithText(app.getString(R.string.service_draft)).performClick()
        compose.runOnIdle { assertEquals(NativeMapDirectionsIntent("56.95,24.11", "bicycling"), NativeCommandParser.parse(command)) }
    }

    @Test fun cancelledImportChangesCardAndRetryOnlyDrafts() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = NativeActivityRequests.ImportOwner("import-chat", "import-interaction")
        val request = NativeActivityRequests.create(importOwner = owner).first
        val target = HomeImportTarget(request, owner.conversationId, owner.interactionId, NativeDestination.DOCUMENT_PICKER)
        var retry = ""
        try {
            compose.setContent { MaterialTheme { ChatImportReceipt(target, true, { retry = it }, null) } }
            compose.onNodeWithText(app.getString(R.string.import_waiting)).assertIsDisplayed()
            NativeActivityRequests.complete(request, NativeActivityRequests.Receipt(false, "cancel", cancelled = true))
            compose.waitUntil(5000) { compose.onAllNodesWithText(app.getString(R.string.import_cancelled)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(app.getString(R.string.service_retry)).performClick()
            compose.runOnIdle {
                assertEquals(com.halo.cognition.language.NativeDestinationIntent(target.destination), NativeCommandParser.parse(retry))
                assertFalse(NativeActivityRequests.active(request))
            }
        } finally { NativeActivityRequests.cancel(request) }
    }

    @Test fun previewHtmlAndBrowseSlidesAndPinsInTheSameConversation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val content = androidx.compose.runtime.mutableStateOf("~~~halo-slides\n# Start\n---\n# Finish\n~~~")
        compose.setContent { MaterialTheme {
            androidx.compose.runtime.CompositionLocalProvider(com.halo.app.ui.cards.LocalChatTableOwner provides "demo") {
                com.halo.app.ui.glass.components.HaloMarkdownText(content.value, allowWebContent = true, interactivePlots = true)
            }
        } }
        compose.onNodeWithText(app.getString(R.string.preview_next)).performClick()
        compose.onNodeWithText("Finish").assertIsDisplayed()
        compose.runOnIdle { content.value = "~~~halo-map\n56.95|24.11|Riga\n59.44|24.75|Tallinn\n~~~" }
        compose.onNodeWithText(app.getString(R.string.preview_next)).performClick()
        compose.onNodeWithText("Tallinn", substring = true).assertIsDisplayed()
        compose.onNodeWithText("+").performClick()
        compose.onNodeWithText("×2").assertIsDisplayed()
        compose.runOnIdle { content.value = "~~~html\n<h1>Local</h1>\n~~~" }
        compose.onNodeWithText("Preview").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Code").performClick()
        compose.onNodeWithText("<h1>Local</h1>").assertIsDisplayed()
    }

    @Test fun freshChatPreparesEditableOfflineAndAndroidRequests() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val chosen = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp)) {
                    HomeStartButtons(HomeStartLayout(), enabled = { it != HomeStart.NOTE }, onOpen = { chosen.add(it.name) })
                    com.halo.app.ui.screens.home.ChatStarters(false, null) { chosen.add(it) }
                }
            }
        }
        compose.onNodeWithText(app.getString(R.string.home_start_note)).assertIsNotEnabled()
        compose.onNodeWithText(app.getString(R.string.home_start_camera)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.quick_ask)).assertDoesNotExist()
        val calculation = app.getString(R.string.local_tools_percent)
        compose.onNodeWithText(calculation).performClick()
        compose.onNodeWithText(app.getString(R.string.quick_apps)).performClick()
        compose.runOnIdle { assertEquals(listOf(calculation), chosen) }
        compose.onNodeWithText(app.getString(R.string.quick_document)).performClick()
        compose.runOnIdle {
            assertEquals(2, chosen.size)
            assertEquals(com.halo.app.ui.screens.home.ChatPhoneAction.DOCUMENT,
                com.halo.app.ui.screens.home.phoneActionFor(chosen.last()))
        }
    }

    @Test fun connectorPanelNavigatesToServerSetupWithoutSendingADraft() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        var route = ""
        compose.setContent { MaterialTheme {
            com.halo.app.ui.screens.home.ChatConnections(open = { route = it },
                draft = { error("Unexpected draft") }, close = {})
        } }
        compose.onNodeWithText(app.getString(R.string.preview_manage)).performClick()
        compose.runOnIdle { assertEquals("advanced/servers", route) }
    }

    @Test fun inlineFileMovesBetweenPagesAndDropsUnavailableContent() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = java.io.File(app.cacheDir, "coach-captures").apply { mkdirs() }
        val file = java.io.File.createTempFile("halo-chat-test-", ".pdf", directory)
        try {
            val document = android.graphics.pdf.PdfDocument()
            try {
                for (i in 1..2) {
                    val page = document.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(250, 320, i).create())
                    page.canvas.drawText("Test page $i", 30f, 60f, android.graphics.Paint())
                    document.finishPage(page)
                }
                file.outputStream().use { document.writeTo(it) }
            } finally { document.close() }
            val uri = androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".captures", file)
            val source = androidx.compose.runtime.mutableStateOf(WorkspaceFile(WorkspaceObjectId("demo-file"),
                uri, "test.pdf", "application/pdf", file.length(), FilePermissionMode.READ_ONLY,
                ContentOwnership.EXTERNAL_REFERENCE, WorkspaceFileAvailability.AVAILABLE, null))
            compose.setContent { MaterialTheme { Column { com.halo.app.ui.cards.ChatLocalPreview(source.value) } } }
            fun awaitPage(number: Int) {
                val label = "$number / 2"
                compose.waitUntil(10000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText(label).assertIsDisplayed()
            }
            awaitPage(1)
            compose.onNodeWithText(app.getString(R.string.preview_next)).performClick()
            awaitPage(2)
            compose.runOnIdle { source.value = source.value.copy(availability = WorkspaceFileAvailability.MISSING) }
            compose.onNodeWithContentDescription("test.pdf").assertDoesNotExist()
            compose.onNodeWithText("2 / 2").assertDoesNotExist()
        } finally { file.delete() }
    }

    private fun compileExample(tag: String, source: String) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val turn = ConversationTurn("demo", "plot sample", "```$tag\n$source\n```", 1, "demo-chat",
            mapOf("commitId" to "demo-commit", "providerId" to "synthetic"))
        val owner = ScriptReviewOwner(app, { _, _ -> turn }, { true }, { { true } })
        val script = requireNotNull(TurnScript.from(turn))
        org.junit.Assume.assumeTrue("Optional Halo Compiler APK required", AndroidCompiler.installed(app))
        assertTrue(owner.available(script.language))
        val review = owner.open(script, script.version)
        try {
            runBlocking { owner.confirm(review, "4\n") }
            val result = requireNotNull(owner.status(script))
            assertEquals(result.output.take(600), CommandOutcome.FINISHED, result.outcome)
            assertEquals("Day,Sales,Costs\n1,4,1\n2,8,2\n3,12,3", result.output.trim())
            assertNotNull(consoleChart(result.output))
        } finally { owner.dismiss(review.id) }
    }

    @Test fun compileCOnAndroid() = compileExample("c", """
#include <stdio.h>
int main(void) {
    int rate;
    if (scanf("%d", &rate) != 1 || rate < 0 || rate > 10000) return 1;
    puts("Day,Sales,Costs");
    for (int i = 1; i <= 3; ++i) printf("%d,%d,%d\n", i, rate*i, i);
    return 0;
}
""")

    @Test fun compileCPPOnAndroid() = compileExample("cpp", """
#include <iostream>
int main() {
    int rate;
    if (!(std::cin >> rate) || rate < 0 || rate > 10000) return 1;
    std::cout << "Day,Sales,Costs\n";
    for (int i = 1; i <= 3; ++i) std::cout << i << ',' << i*rate << ',' << i << '\n';
}
""")

    @Test fun compileRUSTOnAndroid() = compileExample("rust", """
fn main() {
    let mut line = String::new();
    std::io::stdin().read_line(&mut line).unwrap();
    let rate: u32 = line.trim().parse().unwrap();
    assert!(rate <= 10000);
    println!("Day,Sales,Costs");
    for i in 1..=3 {
        println!("{},{},{}", i, rate * i, i);
    }
}
""")

    @Test fun compileGOOnAndroid() = compileExample("go", """
package main

import "fmt"

func main() {
	var rate int
	if _, err := fmt.Scan(&rate); err != nil || rate < 0 || rate > 10000 {
		panic("Invalid rate")
	}
	fmt.Println("Day,Sales,Costs")
	for i := 1; i <= 3; i++ {
		fmt.Printf("%d,%d,%d\n", i, rate*i, i)
	}
}
""")

    @Test fun reviewedCodeProducesAnInteractiveChartAndAnEditRequiresFreshConsent() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val turn = ConversationTurn("demo", "plot sample", "```python\nprint('Day,Sales,Costs')\n" +
            "for i in range(1,4): print(f'{i},{i*2},{i*3}')\n```", 1, "demo-chat",
            mapOf("commitId" to "demo-commit", "providerId" to "synthetic"))
        val owner = ScriptReviewOwner(app, { _, _ -> turn }, { true }, { { true } })
        val script = requireNotNull(TurnScript.from(turn))
        val review = owner.open(script, script.version)
        try {
            runBlocking { owner.confirm(review, "") }
            val finished = requireNotNull(owner.status(script))
            assertEquals(CommandOutcome.FINISHED, finished.outcome)
            val table = requireNotNull(consoleChart(finished.output))
            compose.setContent { MaterialTheme { Column { SeriesPlot(table) } } }
            compose.onNodeWithText("Sales").assertIsSelected()
            compose.onNodeWithText("2   →   4").assertExists()
            compose.onNodeWithText("Costs").performClick().assertIsSelected()
            compose.onNodeWithText("2   →   6").assertExists()
            compose.onNodeWithText(app.getString(R.string.plot_line)).performClick().assertIsSelected()
            owner.revise(finished)
            val next = requireNotNull(owner.status(script))
            assertNotEquals(finished.editVersion, next.editVersion)
            assertFalse(next.started)
            assertEquals("", next.output)
            assertTrue(runCatching { runBlocking { owner.confirm(review, "") } }.isFailure)
        } finally { owner.dismiss(review.id) }
    }
}
