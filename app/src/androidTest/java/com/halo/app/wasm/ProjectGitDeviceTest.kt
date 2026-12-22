package com.halo.app.wasm

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.ui.cards.consoleChart
import com.halo.runtime.cognition.tools.ToolExecutionContext
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Disposable app cache only. No account lookup, real project discovery or upload. */
@RunWith(AndroidJUnit4::class)
class ProjectGitDeviceTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun localBranchesCommitsPushPacketAndFastForward() {
        val root = File(app.cacheDir, "local-git-" + UUID.randomUUID())
        try {
            val store = ProjectStore(root)
            val one = store.create("One", { true }) {}
            val git = LocalGit(one.directory) { true }
            store.save(one, "main.py", null, "one") { true }
            val first = git.commit(git.status(), "First")
            git.bind(git.status(), "isolated/fixture")
            val two = store.create("Two", { true }) { one.directory.copyRecursively(it) }
            val copy = LocalGit(two.directory) { true }
            LocalGit.attach(copy.git, "main", first)
            store.save(one, "main.py", "one", "two") { true }
            val next = git.commit(git.status(), "Second")
            val request = GitTransfer.push(git, git.status())
            val start = request.decodeToString(0, 4).toInt(16) + 4
            val pack = request.copyOfRange(start, request.size)
            assertEquals("PACK", pack.decodeToString(0, 4))
            copy.pull(copy.status(), next, pack)
            assertEquals(next, copy.status().tracking)
            assertEquals("two", store.open(two, "main.py").text)
            copy.createBranch(copy.status(), "feature/test")
            val old = copy.status()
            store.save(two, "lib.py", null, "print(2)") { true }
            assertTrue(runCatching { copy.switch(old, "main") }.isFailure)
            assertTrue(runCatching { copy.switch(copy.status(), "main") }.isFailure)
            copy.commit(copy.status(), "Feature")
            copy.switch(copy.status(), "main")
            assertFalse("lib.py" in store.files(two))
            copy.switch(copy.status(), "feature/test")
            assertTrue("lib.py" in store.files(two))
            assertTrue(copy.status().clean)
        } finally { root.deleteRecursively() }
    }

    @Test fun libraryBuildsUseReviewedPinsAndChangedOutput() = runBlocking {
        val root = File(app.cacheDir, "dependencies-" + UUID.randomUUID())
        try {
            val store = ProjectStore(root)
            val owner = ScriptReviewOwner(app, { _, _ -> error("Local only") }, { it.starter }, { { true } })
            val tool = CodeStarterTool(owner)
            val ctx = ToolExecutionContext(conversationId = "fixture", exactApproval = true)
            for (lang in CommandLanguage.entries) {
                val call = ToolCall("test", "halo_code_starter", mapOf("language" to lang.extension, "mode" to "library"))
                assertTrue(tool.execute(call) is ToolExecutionResult.Rejected)
                assertTrue(tool.execute(call, ctx) is ToolExecutionResult.Success)
                val desk = requireNotNull(owner.workspace.value)
                try {
                    val p = requireNotNull(desk.example)
                    val folder = store.createExample(lang.name, p, desk.allowed)
                    val main = store.open(folder, p.entry)
                    val libPath = "vendor/" + p.files.keys.first { '/' in it && !it.endsWith(".h") }
                    val helper = store.open(folder, libPath)
                    store.save(folder, libPath, helper.text, helper.text.replace("day * 4", "day * 6"), desk.allowed)
                    assertTrue(runCatching { store.build(main) }.isFailure)
                    store.pin(store.previewPins(folder), desk.allowed)
                    owner.reviewProject(desk, store.build(main))
                    val review = requireNotNull(owner.state.value)
                    assertFalse(review.started)
                    owner.confirm(review, "")
                    val result = requireNotNull(owner.status(review.script))
                    assertEquals(lang.name + result.output.take(300), CommandOutcome.FINISHED, result.outcome)
                    assertTrue(lang.name + result.output.take(300), result.output.contains("4,24,6"))
                    assertNotNull(consoleChart(result.output))
                    assertTrue(runCatching { owner.confirm(review, "") }.isFailure)
                } finally { owner.close(desk) }
            }
        } finally { root.deleteRecursively() }
    }
}
