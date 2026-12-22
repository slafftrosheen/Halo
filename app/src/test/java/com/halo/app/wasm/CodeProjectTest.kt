package com.halo.app.wasm

import com.halo.runtime.cognition.conversation.ConversationTurn
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class CodeProjectTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun packageSelectionRangesAndSourceLocksAreBounded() {
        val group = requireNotNull(PackageSpec.commandPackages("npm install @babel/helper-validator-identifier@7.25.9 is-odd"))
        assertEquals("@babel/helper-validator-identifier", group[0].name)
        assertEquals("7.25.9", group[0].version)
        assertNull(PackageSpec.fromCommand("npm install a b"))
        assertNull(PackageSpec.commandPackages("npm install @x/../y"))
        assertNull(PackageSpec.commandPackages("npm install a --unsafe"))
        assertNull(PackageSpec.commandPackages("pip install -r file"))
        val range = PackageSpec.parse(Registry.PYPI, "peppercorn>=0.5, !=0.5.1, <1")
        assertTrue(range.accepts("0.6"))
        assertFalse(range.accepts("0.5.1"))
        assertFalse(range.accepts("1.0"))
        assertEquals("0.6", range.lockedBy(listOf("PyPI peppercorn@0.6 abc")).version)
        assertTrue(runCatching { range.lockedBy(listOf("PyPI peppercorn@2.0 abc")) }.isFailure)
        val cargo = PackageSpec.manifest(Registry.CARGO, "[dependencies]\ninstant = { version = \"0.1\" }").single()
        assertTrue(cargo.accepts("0.1.13"))
        assertFalse(cargo.accepts("0.2.0"))
        assertTrue(runCatching { PackageSpec.manifest(Registry.CARGO, "[dependencies]\na = { path = \"../\" }") }.isFailure)
        assertTrue(runCatching { CodeProject(CommandLanguage.RUST, "main.rs", mapOf(
            "main.rs" to "fn main() {}", "a/lib.rs" to "", "b/lib.rs" to "",
            "a/crate.deps" to "b\n", "b/crate.deps" to "a\n")) }.isFailure)
        assertFalse(CodeProject.libraryFile(CommandLanguage.JAVASCRIPT, "@acme/pkg/../other.js"))
        assertFalse(CodeProject.libraryFile(CommandLanguage.PYTHON, "demo/../bad.py"))
    }

    @Test fun pinReviewDetectsAndRecoversMissingSourceWithoutAcceptingDifferentBytes() {
        val store = ProjectStore(temp.root)
        val folder = store.createExample("Local", CodeProject.libraryExample(CommandLanguage.PYTHON)) { true }
        val path = "sales/__init__.py"
        val body = store.open(folder, "vendor/$path").text
        assertEquals(1, store.verifyPins(folder).matching)
        val packages = ProjectPackages(store, folder)
        val spec = PackageSpec(Registry.PYPI, "sales", "1")
        fun review(text: String) = packages.plan(listOf(spec)) { true }.let {
            ProjectPackages.Plan(folder, it.snapshot, it.requests, listOf(PackageDownload(spec, "digest",
                mapOf(path to text), emptyMap(), emptyList())))
        }
        assertTrue(java.io.File(folder.directory, "vendor/$path").delete())
        assertEquals(setOf(path), store.verifyPins(folder).missing)
        assertTrue(runCatching { packages.install(review("other")) { true } }.isFailure)
        assertEquals(setOf(path), store.verifyPins(folder).missing)
        packages.install(review(body)) { true }
        assertEquals(1, store.verifyPins(folder).matching)
        store.save(folder, "vendor/$path", body, "edited") { true }
        store.save(folder, "vendor/sales/new.py", null, "new") { true }
        assertEquals(listOf(path), store.verifyPins(folder).changed)
        assertEquals(setOf("sales/new.py"), store.verifyPins(folder).extra)
    }

    @Test fun wheelMetadataResolvesRequiredLibrariesAndNestedModules() {
        val archives = listOf("small", "child").associateWith { name ->
            val bytes = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(bytes).use { archive ->
                for (file in listOf("__init__.py", "sub/__init__.py", "sub/helper.py")) {
                    archive.putNextEntry(java.util.zip.ZipEntry("$name/$file"))
                    archive.write("n = 4".toByteArray())
                    archive.closeEntry()
                }
            }
            bytes.toByteArray()
        }
        val client = PublicPackages { url, _ ->
            val name = if ("small" in url) "small" else "child"
            val archive = archives.getValue(name)
            when {
                url.endsWith(".whl") -> archive
                url.endsWith("/child/json") ->
                    """{"releases":{"2.0":[{"filename":"child-2.0-py3-none-any.whl","yanked":false}],"1.5":[{"filename":"child-1.5-py3-none-any.whl","yanked":false}]}}""".toByteArray()
                else -> {
                    val v = if (name == "small") "1.0" else "1.5"
                    val filename = "$name-$v-py3-none-any.whl"
                    val sha = java.security.MessageDigest.getInstance("SHA-256").digest(archive).gitHex()
                    val deps = if (name == "small") """["child (>=1.2,<2)", "other; extra == 'dev'"]""" else "[]"
                    """{"info":{"name":"$name","version":"$v","requires_dist":$deps},"urls":[{"url":"https://files.pythonhosted.org/packages/aa/$filename","filename":"$filename","digests":{"sha256":"$sha"},"yanked":false}]}""".toByteArray()
                }
            }
        }
        val result = client.resolve(listOf(PackageSpec(Registry.PYPI, "small", "1.0")), { true })
        assertEquals(listOf("small", "child"), result.map { it.spec.name })
        assertEquals("1.5", result.last().spec.version)
        assertTrue("child/sub/helper.py" in result.last().sources)
    }

    @Test fun packageCommandsAndCardsAcceptOnlyDeclarativeInputs() {
        val chat = ConversationTurn("id", "q", "```bash\nnpm install is-odd@3.0.1\npip install peppercorn==0.6\ncargo add maplit@1.0.2\n```",
            1, "chat", mapOf("commitId" to "a", "providerId" to "local"))
        assertEquals(listOf("npm is-odd@3.0.1", "PyPI peppercorn@0.6", "Cargo maplit@1.0.2"),
            requireNotNull(packageAnswer(chat)).map { it.label })
        assertNull(packageAnswer(chat.copy(metadata = emptyMap())))
        assertNull(packageAnswer(chat.copy(assistantText = chat.assistantText.replace("cargo add", "echo"))))
        assertNull(packageAnswer(chat.copy(assistantText = chat.assistantText.dropLast(1))))
        for (bad in listOf("npm install ../path", "pip install a && echo", "npm install a;", "pip install https://example.com", "cargo add foo --git foo"))
            assertNull(PackageSpec.fromCommand(bad))
        val cargo = PackageSpec.manifest(Registry.CARGO, "[dependencies]\nmaplit = \"1.0\"").single()
        assertTrue(cargo.accepts("1.0.2"))
        assertFalse(cargo.accepts("2.0.0"))
        val npm = PackageSpec.manifest(Registry.NPM, """{"dependencies":{"is-odd":"~3.0.0"}}""").single()
        assertTrue(npm.accepts("3.0.1"))
        assertFalse(npm.accepts("3.1.0"))
        assertEquals("0.6", PackageSpec.manifest(Registry.PYPI, "peppercorn==0.6 # test").single().version)
    }

    @Test fun publicDownloadRejectsTamperAndLostAuthority() {
        val request = PackageSpec(Registry.NPM, "tiny", "1.0.0")
        var count = 0
        val client = PublicPackages { _, _ ->
            count++
            if (count == 1) """{"name":"tiny","version":"1.0.0","dist":{"integrity":"sha512-AAAA","tarball":"https://registry.npmjs.org/tiny/-/tiny-1.0.0.tgz"}}""".toByteArray()
            else "wrong".toByteArray()
        }
        assertTrue(runCatching { client.resolve(listOf(request), { false }) }.isFailure)
        assertEquals(0, count)
        val problem = runCatching { client.resolve(listOf(request), { true }) }.exceptionOrNull()
        assertEquals("Archive integrity mismatch", problem?.message)
        assertEquals(2, count)
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use {
            it.putNextEntry(java.util.zip.ZipEntry("../tiny.py"))
            it.write(65)
            it.closeEntry()
        }
        assertTrue(runCatching { unpackLibrary(PackageSpec(Registry.PYPI, "tiny", "1"), "hash", bytes.toByteArray()) }.isFailure)
    }

    @Test fun packageReviewIsAtomicStaleSafeAndRetainsOtherPins() {
        val store = ProjectStore(temp.root)
        val folder = store.createExample("Local", CodeProject.libraryExample(CommandLanguage.PYTHON)) { true }
        val packages = ProjectPackages(store, folder)
        val spec = PackageSpec(Registry.PYPI, "small", "1")
        store.save(folder, "requirements.txt", null, "small==1") { true }
        fun review() = packages.plan(null) { true }.let {
            ProjectPackages.Plan(folder, it.snapshot, it.requests, listOf(PackageDownload(spec, "digest",
                mapOf("small/__init__.py" to "from .helper import inc", "small/helper.py" to "inc = 1"), emptyMap(), emptyList())))
        }
        val stale = review()
        store.save(folder, "README", null, "new") { true }
        assertTrue(runCatching { packages.install(stale) { true } }.isFailure)
        assertFalse("halo.packages" in store.files(folder))
        val ready = review()
        assertTrue(runCatching { packages.install(ready) { false } }.isFailure)
        packages.install(ready) { true }
        assertTrue(runCatching { packages.install(ready) { true } }.isFailure)
        val project = store.build(store.open(folder, "main.py"))
        assertTrue(project.program().contains("'small.helper'"))
        assertTrue("sales/__init__.py" in project.files)
        assertEquals(listOf("PyPI small@1 digest"), packages.records())
        val locks = store.open(folder, "halo.deps").text
        store.save(folder, "vendor/small/helper.py", "inc = 1", "inc = 2") { true }
        assertTrue(runCatching { packages.install(review()) { true } }.isFailure)
        assertEquals(locks, store.open(folder, "halo.deps").text)
    }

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
