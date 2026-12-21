package com.halo.providers.sherpa.stt

import com.halo.sdk.provider.MODEL_DOWNLOAD_OWNER
import com.halo.sdk.provider.RemoteDispatchLease
import com.halo.sdk.provider.RemoteDispatchOutcome
import com.halo.sdk.provider.RemoteDispatchPolicy
import com.halo.sdk.provider.RemoteDispatchRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Opt in with HALO_TEST_PUBLIC_DOWNLOAD=1. The three public files total about 104 MB. */
class WhisperPublicDownloadSmokeTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun whisperTinyInstallsFromThePublicHubAndCanBeReopenedOffline() = runBlocking {
        assumeTrue(System.getenv("HALO_TEST_PUBLIC_DOWNLOAD") == "1")
        val directory = temporary.newFolder()
        val spec = SherpaSpeechModelCatalog.whisperTiny
        val policy = object : RemoteDispatchPolicy {
            override val revision = 1L
            override fun acquire(request: RemoteDispatchRequest, expectedRevision: Long, recordActivity: Boolean,
                cancel: () -> Unit): RemoteDispatchLease {
                check(request.providerId == MODEL_DOWNLOAD_OWNER && expectedRevision == revision)
                return object : RemoteDispatchLease {
                    override fun requireCurrent() = Unit
                    override fun finish(outcome: RemoteDispatchOutcome, providerReportedCostUsd: String?) = Unit
                }
            }
        }

        SpeechModelInstaller.install(spec, directory, dispatchPolicy = policy).getOrThrow()
        assertTrue(SherpaModelInstaller.verifyPinnedFiles(directory, spec))
        assertEquals(spec.expectedBytes, spec.files.sumOf { directory.resolve(it.name).length() })

        // A second install uses the default offline policy and must reuse the verified files.
        SpeechModelInstaller.install(spec, directory).getOrThrow()
        assertTrue(SherpaSpeechModelCatalog.isInstalled(directory, spec))
    }
}
