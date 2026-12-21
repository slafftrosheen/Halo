package com.halo.app.ai

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.host.android.AndroidStorage
import com.halo.providers.litert.models.DownloadResult
import com.halo.providers.litert.models.LiteRtModelCatalog
import com.halo.providers.litert.models.OkHttpLiteRtModelDownloader
import com.halo.providers.sherpa.stt.SherpaModelInstaller
import com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog
import com.halo.providers.sherpa.stt.SpeechModelInstaller
import com.halo.sdk.provider.withModelDownloadPolicy
import com.halo.sdk.provider.RemoteRequestRevision
import okhttp3.Request
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Opt-in network exercise with a private test profile. No tokens or user inventory. */
@RunWith(AndroidJUnit4::class)
class EmulatorModelTransferTest {
    private fun exercise(block: suspend (PrivacyModeStore, File) -> Unit) = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("publicModelTransfers") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val storage = AndroidStorage(context, "emulator_model_download_checks")
        val folder = File(context.cacheDir, "public-transfer-${UUID.randomUUID()}")
        check(folder.mkdir())
        try {
            storage.clear()
            val policy = PrivacyModeStore(storage).apply {
                remoteAllowed = { true }
                edit(PrivacyMode.CLOUD) { it.copy(onlineFeatures = setOf(OnlineFeature.CONNECTED_SERVICES)) }
                acknowledgeSharing()
                set(PrivacyMode.CLOUD)
            }
            block(policy, folder)
        } finally {
            storage.clear()
            folder.deleteRecursively()
        }
    }

    @Test fun downloadAndVerifySmallTextModel() = exercise { policy, root ->
        val model = LiteRtModelCatalog.SMOLLM2_135M_INSTRUCT
        val part = File(root, "text.part")
        val client = OkHttpLiteRtModelDownloader.defaultClient().withModelDownloadPolicy(policy)
        // Begin with a real partial file, then exercise the production Range and digest path.
        val prefix = Request.Builder().url(model.downloadUrl)
            .tag(RemoteRequestRevision::class.java, RemoteRequestRevision(policy.revision))
            .header("Accept-Encoding", "identity").header("Range", "bytes=0-65535").build()
        client.newCall(prefix).execute().use { response ->
            assertEquals(206, response.code)
            val source = requireNotNull(response.body).source()
            part.writeBytes(source.readByteArray(65536L))
        }
        val result = OkHttpLiteRtModelDownloader(client, expectedRevision = policy.revision)
            .download(model, part, {}, resumeFrom = part.length())
        val failure = result as? DownloadResult.Failure
        assertTrue("Transfer failed ${failure?.kind} ${failure?.cause?.javaClass?.simpleName}", result is DownloadResult.Success)
        assertEquals(model.expectedBytes, part.length())
        assertEquals(model.sha256, (result as DownloadResult.Success).sha256)
        assertEquals(65536L, result.resumedFrom)
    }

    @Test fun publicGemmaSourceMatchesCatalogSize() = exercise { policy, _ ->
        val client = OkHttpLiteRtModelDownloader.defaultClient().withModelDownloadPolicy(policy)
        for (model in listOf(LiteRtModelCatalog.GEMMA4_E2B, LiteRtModelCatalog.GEMMA4_E4B)) {
            val range = Request.Builder().url(model.downloadUrl)
                .tag(RemoteRequestRevision::class.java, RemoteRequestRevision(policy.revision))
                .header("Accept-Encoding", "identity").header("Range", "bytes=0-4095").build()
            client.newCall(range).execute().use { response ->
                assertEquals(model.id, 206, response.code)
                assertEquals(model.id, "bytes 0-4095/${model.expectedBytes}", response.header("Content-Range"))
                assertEquals(4096, requireNotNull(response.body).source().readByteArray(4096L).size)
            }
        }
    }

    @Test fun downloadAndVerifyWhisperTiny() = exercise { policy, root ->
        val model = SherpaSpeechModelCatalog.whisperTiny
        val result = SpeechModelInstaller.install(model, root, dispatchPolicy = policy)
        assertTrue("Speech transfer failed ${result.exceptionOrNull()?.javaClass?.simpleName}", result.isSuccess)
        assertTrue(SherpaModelInstaller.verifyPinnedFiles(root, model))
    }

    @Test fun downloadAndVerifyVoiceActivityFiles() = exercise { policy, root ->
        val model = SherpaSpeechModelCatalog.sileroVad
        val result = SpeechModelInstaller.install(model, root, dispatchPolicy = policy)
        assertTrue("Voice transfer failed ${result.exceptionOrNull()?.javaClass?.simpleName}", result.isSuccess)
        assertTrue(SherpaModelInstaller.verifyPinnedFiles(root, model))
    }

    @Test fun resumeInterruptedVoiceActivityDownloadAndVerifyPinnedBytes() = exercise { policy, root ->
        val model = SherpaSpeechModelCatalog.sileroVad
        val pause = runCatching {
            SpeechModelInstaller.install(model, root, dispatchPolicy = policy) { progress ->
                if (progress.downloadedBytes in 65536L until model.expectedBytes) {
                    throw kotlinx.coroutines.CancellationException("Test pause")
                }
            }
        }.exceptionOrNull()
        assertTrue(pause is kotlinx.coroutines.CancellationException)
        val remaining = SpeechModelInstaller.remainingBytes(model, root)
        val saved = model.expectedBytes - remaining
        assertTrue(saved in 65536L until model.expectedBytes)
        var verifiedRange = false
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            verifiedRange = request.header("Range") == "bytes=$saved-" && response.code == 206 &&
                response.header("Content-Range")?.startsWith("bytes $saved-") == true
            response
        }.build().withModelDownloadPolicy(policy)
        val finished = SpeechModelInstaller.install(model, root, dispatchPolicy = policy, transferClient = client)
        assertTrue(finished.isSuccess)
        assertTrue("Server must confirm the retained prefix", verifiedRange)
        assertTrue(SherpaModelInstaller.verifyPinnedFiles(root, model))
        assertEquals(0L, SpeechModelInstaller.remainingBytes(model, root))
    }
}
