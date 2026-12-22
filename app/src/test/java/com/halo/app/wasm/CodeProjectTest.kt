package com.halo.app.wasm

import com.halo.runtime.cognition.conversation.ConversationTurn
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class CodeProjectTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun namedLibraryAndDiffCardsKeepContentInTheAnswer() {
        val answer = "```py main.py\nimport sales\n```\n```py vendor/sales/__init__.py\nvalue = 7\n```"
        val turn = ConversationTurn("id", "q", answer, 1, "chat", mapOf("commitId" to "a", "providerId" to "local"))
        assertTrue(requireNotNull(projectAnswer(turn)).files.containsKey("sales/__init__.py"))
        assertNull(projectAnswer(turn.copy(assistantText = answer.replace("vendor/", "vendor/../"))))
        val diff = "```diff\n--- a/test.py\n+++ b/test.py\n@@ -1 +1 @@\n-1\n+2\n```"
        assertEquals(listOf("@@ -1 +1 @@", "-1", "+2"), com.halo.app.ui.screens.home.patchSections(diff)["test.py"])
        assertTrue(com.halo.app.ui.screens.home.patchSections(diff.dropLast(1)).isEmpty())
    }

    @Test fun gitTracksRealObjectsAndBlocksStaleWrites() {
        val store = ProjectStore(temp.root)
        val f = store.create("Local", { true }) {}
        val git = LocalGit(f.directory) { true }
        store.save(f, "main.py", null, "one") { true }
        val original = git.commit(git.status(), "First")
        val clean = git.status()
        assertTrue(clean.clean)
        assertEquals(original, clean.head)
        for (invalid in listOf("../escape", "main:other", "x.lock", "HEAD", "one//two", "bad\nref")) {
            assertFalse(validBranch(invalid))
        }
        git.createBranch(clean, "feature/work")
        val before = git.status()
        store.save(f, "main.py", "one", "two") { true }
        assertTrue(runCatching { git.commit(before, "Wrong") }.isFailure)
        assertTrue(runCatching { git.switch(git.status(), "main") }.isFailure)
        assertTrue(git.diff(git.status(), "main.py").contains("+ two"))
        git.commit(git.status(), "Second")
        val next = git.status()
        assertTrue(GitTransfer.push(git, next).size > 120)
        assertTrue(runCatching { GitTransfer.push(git, next.copy(tracking = "0".repeat(40))) }.isFailure)
        git.switch(next, "main")
        assertEquals("one", store.open(f, "main.py").text)
        git.switch(git.status(), "feature/work")
        assertEquals("two", store.open(f, "main.py").text)
        assertTrue(GitTransfer.confirmed("000eunpack ok\n0021ok refs/heads/feature/review\n0000".encodeToByteArray(), "feature/review"))
        assertFalse(GitTransfer.confirmed("000eunpack ok\n0000".encodeToByteArray(), "main"))
    }

    @Test fun changedLibraryRequiresReviewAndRepin() {
        val store = ProjectStore(temp.root)
        for (lang in CommandLanguage.entries) {
            val p = CodeProject.libraryExample(lang)
            val dir = store.createExample(lang.name, p) { true }
            val main = store.open(dir, p.entry)
            val first = store.build(main)
            val old = store.previewPins(dir)
            val path = "vendor/" + p.files.keys.first { '/' in it && !it.endsWith(".h") }
            val lib = store.open(dir, path)
            store.save(dir, path, lib.text, lib.text.replace("day * 4", "day * 6")) { true }
            assertTrue(runCatching { store.build(main) }.isFailure)
            assertTrue(runCatching { store.pin(old) { true } }.isFailure)
            store.pin(store.previewPins(dir)) { true }
            assertNotEquals(first.files, store.build(main).files)
        }
    }

    @Test fun namedFencesAreStrict() {
        val answer = "```py main.py\nimport util\n```\n\n```py util.py\nvalue = 1\n```"
        val turn = ConversationTurn("id", "q", answer, 1, "chat", mapOf("commitId" to "a", "providerId" to "local"))
        assertEquals(2, projectAnswer(turn)?.files?.size)
        for (bad in listOf(answer.dropLast(1), answer.replace("util.py", "../util.py"), answer.replace("util.py", "main.py"),
            answer.replace("py util.py", "js util.js"), answer + "\n```bash")) assertNull(projectAnswer(turn.copy(assistantText = bad)))
        assertNull(projectAnswer(turn.copy(metadata = emptyMap())))
    }

    @Test fun exactlyApprovedSiblingsOnly() {
        for (language in CommandLanguage.entries) {
            val project = CodeProject.example(language)
            val main = project.files.getValue(project.entry)
            assertTrue(language.title, "total(" in main)
            assertFalse(language.title, Regex("""\b(?:day|d)\s*\*\s*4\b""").containsMatchIn(main))
            val helper = "sales." + language.extension
            fun draft(p: CodeProject) = CommandDraft("chat", "v1", language, p.files.getValue(p.entry), "", p)
            val admission = CommandAdmission { 0 }
            val ticket = requireNotNull(admission.confirmed(draft(project)))
            val other = CodeProject(language, project.entry, project.files + (helper to "different"))
            assertNull(admission.consume(ticket, draft(other)))
            assertNull(admission.consume(ticket, draft(project)))
            assertFalse(CodeProject.accepts(language, "../" + project.entry))
        }
    }

    @Test fun privateCheckoutRejectsTraversalStaleEditsAndRevokedWrites() {
        val store = ProjectStore(temp.root)
        val folder = store.create("Local", { true }) {}
        val file = store.save(folder, "main.py", null, "import helper", { true })
        for (name in listOf(".git/config.py", "main.py", "../escape.py", "/root.py", "bad\\root.py", "other.exe")) {
            assertTrue(runCatching { store.save(folder, name, null, "x", { true }) }.isFailure)
        }
        store.save(folder, "helper.py", null, "print(2)", { true })
        assertEquals(2, ProjectStore(temp.root).build(file).files.size)
        assertTrue(runCatching { store.save(folder, file.path, file.text, "changed") { false } }.isFailure)
        store.save(folder, file.path, file.text, "updated") { true }
        assertTrue(runCatching { store.build(file) }.isFailure)
        assertTrue(runCatching { store.save(folder, file.path, file.text, "stale") { true } }.isFailure)
        assertEquals("updated", store.open(folder, file.path).text)
    }

    @Test fun gitOriginAndPackLimitsFailClosed() {
        assertTrue(validRepository("octocat/Hello-World"))
        for (bad in listOf("https://evil", "me/..", "me/test.git?x", "me/repo\nother", "x/y/z")) assertFalse(validRepository(bad))
        val store = ProjectStore(temp.root)
        assertTrue(runCatching {
            store.create("Test", { true }) {
                ShallowCheckout(it) { true }.unpack("a".repeat(40), ByteArray(100), "me/repo")
            }
        }.isFailure)
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }
}
