package com.halo.app.wasm

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in public network smoke only. No account, prompt, source execution or user project directory. */
@RunWith(AndroidJUnit4::class)
class ProjectCheckoutDeviceTest {
    @Test fun clonePublicExampleThenSaveAndReopen() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("publicGitHub") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "public-git-test-" + java.util.UUID.randomUUID())
        try {
            val store = ProjectStore(root)
            val folder = GitHubProjects().clone(store, "octocat/Hello-World", null) { true }
            assertEquals(40, folder.head?.length)
            assertTrue(File(folder.directory, ".git/index").isFile)
            val git = LocalGit(folder.directory) { true }
            val snapshot = git.status()
            assertTrue(snapshot.clean)
            assertEquals(folder.head, snapshot.tracking)
            assertEquals("octocat/Hello-World", snapshot.origin)
            val readme = store.open(folder, "README")
            assertTrue(readme.text.isNotBlank())
            store.save(folder, readme.path, readme.text, "Hello from Halo\n") { true }
            val reopened = ProjectStore(root)
            assertEquals("Hello from Halo\n", reopened.open(reopened.list().single(), "README").text)
        } finally { root.deleteRecursively() }
    }
}
