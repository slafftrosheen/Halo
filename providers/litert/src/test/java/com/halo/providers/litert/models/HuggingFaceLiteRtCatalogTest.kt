package com.halo.providers.litert.models

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.halo.sdk.provider.LocalComputeBackend

@RunWith(RobolectricTestRunner::class)
@Config(manifest=Config.NONE, sdk=[33])
class HuggingFaceLiteRtCatalogTest {
    @Test fun hardwareSpecificAndWebArtifactsStayOutOfPortableDownloads() {
        for (variant in listOf("Google_Tensor_G5", "Intel_PTL", "sm8550", "Web")) {
            assertTrue(HuggingFaceLiteRtCatalog.project("litert-community/Test",
                details("model_$variant.litertlm")).isEmpty())
        }
    }

    private fun details(name: String="chat.litertlm", gated: Any=false, hash: String="a".repeat(64)): JSONObject =
        JSONObject().put("sha","b".repeat(40)).put("gated",gated).put("siblings",org.json.JSONArray().put(
            JSONObject().put("rfilename",name).put("lfs",JSONObject().put("sha256",hash).put("size",3000000))))
    @Test fun `discovery pins identity without inventing capabilities`() {
        val m=HuggingFaceLiteRtCatalog.project("litert-community/Test",details().put("cardData",JSONObject().put("license","apache-2.0"))).single()
        assertEquals("b".repeat(40),m.revision); assertEquals(3000000L,m.expectedBytes)
        assertFalse(m.supportsTools); assertFalse(m.supportsVision)
        assertEquals(LiteRtToolCallPreference.NONE,m.toolCallPreference)
        assertEquals(LocalComputeBackend.CPU,m.runtimeProfile.preferredBackend)
        assertEquals(listOf(m),HuggingFaceLiteRtCatalog.decode(HuggingFaceLiteRtCatalog.encode(listOf(m))))
    }
    @Test fun `oneBitBonsaiPoCIsNotOfferedAsAnExecutableDownload`() {
        assertTrue(LiteRtCommunityModelGuide.nonRunnableFingerprint(
            LiteRtCommunityModelGuide.BONSAI_INT1_UNRUNNABLE_SHA256))
        assertFalse(LiteRtCommunityModelGuide.nonRunnableFingerprint("a".repeat(64)))
        assertTrue(HuggingFaceLiteRtCatalog.project(
            "litert-community/1Bit-Bonsai-1.7B-PoC", details(name="bonsai-1.7b-int1-REAL.litertlm")
        ).isEmpty())
        val ternary = HuggingFaceLiteRtCatalog.project(
            "litert-community/Ternary-Bonsai-1.7B", details(name="bonsai-1.7b-int2.litertlm")
        ).single()
        assertEquals("Ternary INT2: GPU preferred; supported builds may run on CPU. Confirm the exact kernel/backend and device.",
            LiteRtCommunityModelGuide.guide(ternary.repoId, ternary.filename)?.description)
    }

    @Test fun `hybridModelsStayResearchUntilEngineIsolationIsProven`() {
        val lfm = HuggingFaceLiteRtCatalog.project("litert-community/LFM2.5-1.2B-Instruct",
            details(name="LFM2.5-1.2B-Instruct_int4.litertlm")).single()
        val granite = HuggingFaceLiteRtCatalog.project("litert-community/granite-4.0-h-1b",
            details(name="granite-4.0-h-1b_int8.litertlm")).single()
        assertTrue(LiteRtCommunityModelGuide.guide(lfm.repoId, lfm.filename)!!.needsConversationIsolation)
        assertTrue(LiteRtCommunityModelGuide.guide(granite.repoId, granite.filename)!!.needsConversationIsolation)
        assertTrue(LiteRtCommunityModelGuide.guide("", "my_LFM2.5-1.2B-Instruct_int4.litertlm")!!.needsConversationIsolation)
        assertFalse(LiteRtCommunityModelGuide.guide("", "Qwen3-0.6B.litertlm")?.needsConversationIsolation ?: false)
        assertFalse(lfm.supportsTools)
        assertFalse(granite.supportsTools)
    }

    @Test fun `embedding models stay out of the conversational model task`() {
        val source = details(name="embeddinggemma-2-740m.litertlm")
            .put("pipeline_tag", "feature-extraction")
        val embedding = HuggingFaceLiteRtCatalog.project(
            "litert-community/embeddinggemma-2-740m-litert-lm", source).single()
        assertEquals(LiteRtArtifactTask.EMBEDDING, embedding.task)
        assertFalse(LiteRtArtifactTaskClassifier.eligibleForConversation(embedding.task))
        assertEquals(listOf(embedding), HuggingFaceLiteRtCatalog.decode(
            HuggingFaceLiteRtCatalog.encode(listOf(embedding))))
    }

    @Test fun `model type is not confused with input modality`() {
        assertEquals(LiteRtArtifactTask.GENERATION,
            LiteRtArtifactTaskClassifier.fromSource("litert-community/gemma-4-e2b","vision-chat.litertlm","image-text-to-text"))
        assertEquals(LiteRtArtifactTask.NON_GENERATIVE,
            LiteRtArtifactTaskClassifier.fromSource("litert-community/speech","speech.litertlm","text-to-speech"))
        assertEquals(LiteRtArtifactTask.EMBEDDING,
            LiteRtArtifactTaskClassifier.fromSource("litert-community/embeddinggemma-2","emb.litertlm"))
    }

    @Test fun `gated models remain gated`() {
        assertFalse(HuggingFaceLiteRtCatalog.project("litert-community/Test",details(gated="manual")).single().directDownloadAllowed)
    }
    @Test fun `unsafe formats accelerator variants and missing pins are excluded`() {
        for(name in listOf("chat.gguf","../chat.litertlm","chat.mediatek.mt6993.litertlm","chat.qnn.litertlm"))
            assertTrue(HuggingFaceLiteRtCatalog.project("litert-community/Test",details(name)).isEmpty())
        assertTrue(HuggingFaceLiteRtCatalog.project("litert-community/Test",details(hash="unverified")).isEmpty())
        assertTrue(HuggingFaceLiteRtCatalog.project("litert-community/Test",details().put("sha","main")).isEmpty())
    }
    @Test fun `Hub discovery resolves file metadata rather than downloading moving main`() = kotlinx.coroutines.runBlocking {
        val server=okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("[{\"id\":\"litert-community/Test\"}]"))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(details().put("pipeline_tag","text-generation").toString()))
            val models=HuggingFaceLiteRtCatalog(client=okhttp3.OkHttpClient(),endpoint=server.url("/").toString().trimEnd('/')).discover("Test & model")
            assertEquals(1,models.size)
            assertEquals("Test & model",server.takeRequest().requestUrl?.queryParameter("search"))
            assertTrue(server.takeRequest().path!!.endsWith("?blobs=true"))
            assertTrue(models.single().downloadUrl.contains("/resolve/"+"b".repeat(40)+"/"))
        } finally { server.shutdown() }
    }

    @Test fun `read token format rejects header injection and non ASCII secrets`() {
        assertTrue(isHuggingFaceReadToken("hf_test123"))
        for(value in listOf("hf_secret\r\nAuthorization: leaked","hf_😀","hf_","hf_"+"a".repeat(501)))
            assertFalse(isHuggingFaceReadToken(value))
    }

}
