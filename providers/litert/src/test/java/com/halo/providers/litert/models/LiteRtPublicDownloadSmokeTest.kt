package com.halo.providers.litert.models

import com.halo.sdk.provider.withModelDownloadPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Opt in with HALO_TEST_PUBLIC_DOWNLOAD=1. Uses 143 MB of data and no account credentials. */
@RunWith(RobolectricTestRunner::class)
class LiteRtPublicDownloadSmokeTest {
    @Test fun pinnedPublicFileSurvivesGuardedCdnRedirectAndIntegrityChecks() = runBlocking {
        assumeTrue(System.getenv("HALO_TEST_PUBLIC_DOWNLOAD") == "1")
        val model = LiteRtModelCatalog.SMOLLM2_135M_INSTRUCT
        val client = OkHttpLiteRtModelDownloader.defaultClient().withModelDownloadPolicy(TestDownloadPolicy)
        val part = File.createTempFile("halo-public-model", ".part")
        try {
            val result = OkHttpLiteRtModelDownloader(client, expectedRevision = TestDownloadPolicy.revision)
                .download(model, part, {})
            val failure = result as? DownloadResult.Failure
            assertTrue("${failure?.kind} ${failure?.cause?.javaClass?.simpleName}", result is DownloadResult.Success)
            assertEquals(model.expectedBytes, part.length())
            assertEquals(model.sha256, (result as DownloadResult.Success).sha256)
        } finally {
            part.delete()
        }
    }
}
