package com.halo.app.wasm

import com.halo.runtime.cognition.conversation.ConversationTurn
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class CodeProjectTest {
    @get:Rule val temp = TemporaryFolder()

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
