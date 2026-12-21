package com.halo.app.ai

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.host.android.AndroidStorage
import com.halo.providers.openrouter.OpenRouterProvider
import com.halo.providers.openrouter.OpenRouterRecognitionProvider
import com.halo.providers.openrouter.OpenRouterSpeechProvider
import com.halo.sdk.host.AudioBuffer
import com.halo.sdk.host.AudioFrame
import com.halo.sdk.provider.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.toList
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class EmulatorCloudRequestTest {
    @Test fun transcriptionChecksAudioSharingAndCaptureRevisionBeforeAnyUpload() = runBlocking {
        val disk = AndroidStorage(InstrumentationRegistry.getInstrumentation().targetContext, "voice_policy_loopback")
        val server = MockWebServer()
        server.start()
        try {
            disk.clear()
            val id = OpenRouterRecognitionProvider.ID
            val policy = PrivacyModeStore(disk).apply {
                remoteAllowed = { true }
                configuredProviders = { setOf(id) }
                edit(PrivacyMode.CLOUD) { it.copy(booleans = it.booleans + (KEY_AUDIO to false)) }
                acknowledgeSharing()
                set(PrivacyMode.CLOUD)
            }
            disk.putString(OpenRouterSpeechProvider.KEY, "loopback-fixture")
            disk.putString(OpenRouterRecognitionProvider.MODEL, "fixture/speech")
            val client = OpenRouterSpeechProvider.defaultClient().withRemoteDispatchPolicy(policy) {
                RemoteDispatchRequest(id, RemoteOperation.HOSTED_SPEECH, setOf(RemoteDataCategory.AUDIO))
            }
            val provider = OpenRouterRecognitionProvider(disk, { "lv-LV" }, policy, client, server.url("/").toString())
            val sample = AudioBuffer(listOf(AudioFrame(shortArrayOf(123, 0, -123), 16000, 1, 0)), "synthetic")
            val blocked = provider.captureContext()
            server.enqueue(MockResponse().setHeader("Content-Type", "Application/JSON; charset=UTF-8")
                .setBody("""{"text":"Labdien!"}"""))
            val refused = runCatching { withContext(blocked.context) { provider.recognize(sample) } }.exceptionOrNull()
            assertTrue(refused is java.io.IOException)
            assertEquals(0, server.requestCount)
            policy.edit(PrivacyMode.CLOUD) { it.copy(booleans = it.booleans + (KEY_AUDIO to true)) }
            val stale = runCatching { withContext(blocked.context) { provider.recognize(sample) } }.exceptionOrNull()
            assertTrue(stale is RemoteDispatchBlocked)
            assertEquals(0, server.requestCount)
            val fresh = withContext(provider.captureContext().context) { provider.recognize(sample) }
            assertEquals("Labdien!", fresh.text)
            assertEquals("lv", fresh.language)
            val request = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("/audio/transcriptions", request.path)
            assertEquals("Bearer loopback-fixture", request.getHeader("Authorization"))
            val payload = request.body.readUtf8()
            assertTrue(payload.contains("speech.wav") && payload.contains("RIFF") && payload.contains("fixture/speech"))
            assertTrue(payload.contains("\r\n\r\nlv\r\n"))
            for ((status, code) in listOf(401 to SpeechErrorCode.AUTHENTICATION_FAILED,
                402 to SpeechErrorCode.INSUFFICIENT_CREDITS, 404 to SpeechErrorCode.MODEL_NOT_AVAILABLE,
                408 to SpeechErrorCode.NETWORK_ERROR, 429 to SpeechErrorCode.RATE_LIMITED)) {
                server.enqueue(MockResponse().setResponseCode(status).setBody("private-fixture-message"))
                val issue = runCatching {
                    withContext(provider.captureContext().context) { provider.recognize(sample) }
                }.exceptionOrNull()
                assertEquals(code, (issue as? SpeechProviderException)?.code)
                assertFalse(issue?.message.orEmpty().contains("private-fixture-message"))
            }
            provider.close()
            assertEquals(6, server.requestCount)
        } finally {
            disk.clear()
            server.shutdown()
        }
    }

    @Test fun speechAcceptsMixedCasePcmAndRejectsAnUnavailableVoiceModel() = runBlocking {
        val disk = AndroidStorage(InstrumentationRegistry.getInstrumentation().targetContext, "voice_synthesis_loopback")
        val server = MockWebServer()
        server.start()
        try {
            disk.clear()
            disk.putString(OpenRouterSpeechProvider.KEY, "loopback-fixture")
            val provider = OpenRouterSpeechProvider(disk, { error("Expected raw PCM") },
                baseUrl = server.url("/").toString())
            val samples = byteArrayOf(0, 0, -1, 127, 0, -128)
            server.enqueue(MockResponse().setHeader("Content-Type", "Audio/PCM; rate=24000")
                .setBody(okio.Buffer().write(samples)))
            val request = SpeechRequest("Hello", modelId = "google/gemini-2.5-flash-tts", voiceId = "Kore")
            val pcm = provider.synthesizeToPcm(request)
            assertEquals(24000, pcm.sampleRateHz)
            assertArrayEquals(samples, pcm.chunks.single())
            val sent = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("/audio/speech", sent.path)
            assertEquals("pcm", JSONObject(sent.body.readUtf8()).getString("response_format"))
            server.enqueue(MockResponse().setResponseCode(404).setBody("fixture"))
            val error = runCatching { provider.synthesizeToPcm(request) }.exceptionOrNull()
            assertEquals(SpeechErrorCode.MODEL_NOT_AVAILABLE, (error as? SpeechProviderException)?.code)
            provider.close()
            assertEquals(2, server.requestCount)
        } finally {
            disk.clear()
            server.shutdown()
        }
    }

    @Test fun streamedSpeechStopsAtAPartialPcmSampleAndRecoversOnANewRequest() = runBlocking {
        val disk = AndroidStorage(InstrumentationRegistry.getInstrumentation().targetContext, "speech_stream_loopback")
        val server = MockWebServer()
        server.start()
        val provider = OpenRouterSpeechProvider(disk, { error("Expected raw PCM") },
            baseUrl = server.url("/").toString())
        try {
            disk.clear()
            disk.putString(OpenRouterSpeechProvider.KEY, "loopback-fixture")
            fun pcm(vararg bytes: Byte) = MockResponse().setHeader("Content-Type", "audio/pcm")
                .setChunkedBody(okio.Buffer().write(bytes), 1)
            server.enqueue(pcm(1, 0, 2, 0))
            server.enqueue(pcm(3, 0, 4)) // The second sample is missing a byte.
            // Only half of the HTTP body arrives. Those four bytes alone would be valid PCM.
            server.enqueue(MockResponse().setHeader("Content-Type", "audio/pcm")
                .setBody(okio.Buffer().write(byteArrayOf(6, 0, 7, 0, 8, 0, 9, 0)))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            server.enqueue(pcm(5, 0))
            val first = "Rīga ".repeat(600).trimEnd()
            val second = "Music ".repeat(500).trimEnd()
            val request = SpeechRequest("$first\n\n$second\n\nDo not send this paragraph.",
                modelId = "google/gemini-2.5-flash-tts", voiceId = "Kore")
            val emitted = mutableListOf<PcmSpeech>()
            val failure = runCatching { provider.streamPcm(request).toList(emitted) }.exceptionOrNull()
            assertEquals(SpeechErrorCode.INVALID_AUDIO_RESPONSE, (failure as? SpeechProviderException)?.code)
            assertArrayEquals(byteArrayOf(1, 0, 2, 0), emitted.single().chunks.single())
            assertEquals(2, server.requestCount)

            val interrupted = mutableListOf<PcmSpeech>()
            val dropped = runCatching {
                provider.streamPcm(request.copy(text = "Interrupted phrase.")).toList(interrupted)
            }.exceptionOrNull()
            assertEquals(SpeechErrorCode.NETWORK_ERROR, (dropped as? SpeechProviderException)?.code)
            assertTrue(interrupted.isEmpty())
            assertEquals(3, server.requestCount)

            val recovered = provider.streamPcm(request.copy(text = "Fresh phrase.")).toList().single()
            assertArrayEquals(byteArrayOf(5, 0), recovered.chunks.single())
            assertEquals(4, server.requestCount)
            for (expected in listOf(first, second, "Interrupted phrase.", "Fresh phrase.")) {
                val sent = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                assertEquals("/audio/speech", sent.path)
                val body = JSONObject(sent.body.readUtf8())
                assertEquals(expected, body.getString("input"))
                assertEquals(request.voiceId, body.getString("voice"))
                assertEquals(request.modelId, body.getString("model"))
            }
        } finally {
            provider.close()
            disk.clear()
            server.shutdown()
        }
    }

    private fun loopbackChat(storage: AndroidStorage, server: MockWebServer): OpenRouterProvider {
        storage.clear()
        storage.putString("openrouter_api_key", "loopback-fixture")
        val client = OpenRouterProvider.defaultClient().newBuilder().callTimeout(5, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
            }.build()
        return OpenRouterProvider(storage, client)
    }

    @Test fun throttledChatHonorsRetryAfterWithoutSendingAgain() = runBlocking {
        val storage = AndroidStorage(InstrumentationRegistry.getInstrumentation().targetContext, "cloud_rate_fixture")
        val server = MockWebServer()
        server.start()
        try {
            val provider = loopbackChat(storage, server)
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "30")
                .setBody("""{"error":{"code":429,"message":"fixture-limit"}}"""))
            repeat(2) {
                val failure = runCatching {
                    provider.generate(AiRequest(text = "Say hello", modelId = "fixture/chat"), AiContext.EMPTY)
                }.exceptionOrNull() as? AiProviderException
                assertEquals(AiErrorType.RATE_LIMITED, failure?.type)
                assertTrue((failure?.details?.retryAfterMs ?: 0L) in 1L..30000L)
            }
            assertEquals(1, server.requestCount)
        } finally {
            storage.clear()
            server.shutdown()
        }
    }

    @Test fun truncatedToolStreamNeverCompletesAndFreshDeltasKeepTheirOwnIdentity() = runBlocking {
        val storage = AndroidStorage(InstrumentationRegistry.getInstrumentation().targetContext, "cloud_tool_stream_fixture")
        val server = MockWebServer()
        server.start()
        try {
            val provider = loopbackChat(storage, server)
            val request = AiRequest(text = "Find music notes", modelId = "fixture/chat", toolUseMode = ToolUseMode.REQUIRED)
            val tool = ToolDefinition("halo_search_notebook", "halo_search_notebook", "Search notes",
                mapOf("type" to "object", "properties" to mapOf("query" to mapOf("type" to "string")),
                    "required" to listOf("query"), "additionalProperties" to false))
            val context = AiContext(availableTools = listOf(tool))
            fun start(id: String) = """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"$id","function":{"name":"halo_search_notebook","arguments":"{\"query\":\""}}]}}]}""" + "\n\n"
            fun stream(body: String) = MockResponse().setHeader("Content-Type", "text/event-stream")
                .setChunkedBody(body, 3)
            server.enqueue(stream(start("abandoned")))
            val incomplete = provider.stream(request, context).toList()
            assertEquals("abandoned", incomplete.filterIsInstance<AiStreamEvent.ToolCallDelta>().single().id)
            assertTrue(incomplete.none { it is AiStreamEvent.Completed })
            val failure = incomplete.filterIsInstance<AiStreamEvent.Failed>().single().error as AiProviderException
            assertEquals(AiErrorType.NETWORK_ERROR, failure.type)
            assertEquals(1, server.requestCount)

            // Android's JSONObject must treat null identity fields as absent on later SSE deltas.
            val end = """data: {"choices":[{"delta":{"content":null,"tool_calls":[{"index":0,"id":null,"function":{"name":null,"arguments":"mūzika\"}"}}]},"finish_reason":"tool_calls"}]}"""
            server.enqueue(stream(start("fresh") + end + "\n\ndata: [DONE]\n\n"))
            val events = provider.stream(request, context).toList()
            assertTrue(events.none { it is AiStreamEvent.Failed })
            val answer = events.filterIsInstance<AiStreamEvent.Completed>().single().response
            assertEquals("", answer.text)
            assertEquals("tool_calls", answer.finishReason)
            assertEquals(ToolCall("fresh", tool.id, mapOf("query" to "mūzika")), answer.toolCalls.single())
            assertEquals(ProviderStatus.State.READY, provider.status.value.state)
            assertEquals(2, server.requestCount)
            repeat(2) {
                val body = JSONObject(requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)).body.readUtf8())
                assertTrue(body.getBoolean("stream"))
                assertEquals("required", body.getString("tool_choice"))
                assertEquals(tool.id, body.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("name"))
            }
        } finally {
            storage.clear()
            server.shutdown()
        }
    }

    @Test fun chatRoundTripAndRejectedKeyOnLoopback() = runBlocking {
        val storage = AndroidStorage(InstrumentationRegistry.getInstrumentation().targetContext, "cloud_round_trip_fixture")
        val server = MockWebServer()
        server.start()
        try {
            val provider = loopbackChat(storage, server)
            val request = AiRequest(text = "Say hello", modelId = "fixture/chat")
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"Hello"},"finish_reason":"stop"}]}"""))
            assertEquals("Hello", provider.generate(request, AiContext.EMPTY).text)
            val sent = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("/api/v1/chat/completions", sent.path)
            assertEquals("Bearer loopback-fixture", sent.getHeader("Authorization"))
            assertEquals("fixture/chat", JSONObject(sent.body.readUtf8()).getString("model"))
            // Deliberately split UTF-8 bytes and SSE delimiters across transport chunks.
            val response = listOf("Sveiki, ", "Rīga!").joinToString("") { part ->
                """data: {"choices":[{"delta":{"content":"$part"}}]}""" + "\n\n"
            } + "data: [DONE]\n\n"
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                .setChunkedBody(response, 1))
            val streamed = provider.stream(request, AiContext.EMPTY).toList()
            assertEquals("Sveiki, Rīga!", streamed.filterIsInstance<AiStreamEvent.Completed>().single().response.text)
            assertTrue(JSONObject(requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)).body.readUtf8()).getBoolean("stream"))
            val interrupted = """{"choices":[{"finish_reason":"error","error":{"code":503,"message":"fixture"}}]}"""
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody("data: $interrupted\n\ndata: [DONE]\n\n"))
            val events = provider.stream(request, AiContext.EMPTY).toList()
            assertTrue(events.none { it is AiStreamEvent.Completed })
            val failure = events.filterIsInstance<AiStreamEvent.Failed>().single().error as AiProviderException
            assertEquals(AiErrorType.PROVIDER_UNAVAILABLE, failure.type)
            assertEquals(503, failure.details.httpStatus)
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Unauthorized","code":401}}"""))
            val denied = runCatching { provider.generate(request, AiContext.EMPTY) }.exceptionOrNull()
            assertEquals(AiErrorType.AUTHENTICATION_FAILED, (denied as? AiProviderException)?.type)
        } finally {
            storage.clear()
            server.shutdown()
        }
    }

    @Test fun liveCatalogAndKeylessChatReachOpenRouter() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("publicCloudCheck") == "true")
        val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
        val url = "https://openrouter.ai/api/v1"
        val textCatalog = Request.Builder().url("$url/models?output_modalities=text").build()
        client.newCall(textCatalog).execute().use {
            assertEquals(200, it.code)
            val entries = JSONObject(it.peekBody(12 * 1024 * 1024L).string()).getJSONArray("data")
            assertTrue(entries.length() > 0)
            Log.i("HALO_CLOUD_TEST", "textCatalog=200 entries=${entries.length()}")
        }
        val catalog = Request.Builder().url("$url/models?output_modalities=speech").build()
        client.newCall(catalog).execute().use {
            assertEquals(200, it.code)
            val models = JSONObject(it.peekBody(4 * 1024 * 1024L).string()).getJSONArray("data")
            assertTrue(models.length() > 0)
            Log.i("HALO_CLOUD_TEST", "speechCatalog=200 entries=${models.length()}")
        }
        val recognition = Request.Builder().url("$url/models?output_modalities=transcription").build()
        client.newCall(recognition).execute().use {
            assertEquals(200, it.code)
            val entries = JSONObject(it.peekBody(4 * 1024 * 1024L).string()).getJSONArray("data")
            val usable = (0 until entries.length()).count { i ->
                val item = entries.optJSONObject(i) ?: return@count false
                val outputs = item.optJSONObject("architecture")?.optJSONArray("output_modalities") ?: return@count false
                item.optString("id").isNotBlank() && (0 until outputs.length()).any { index ->
                    outputs.optString(index) == "transcription"
                }
            }
            assertTrue(usable > 0)
            Log.i("HALO_CLOUD_TEST", "transcriptionCatalog=200 entries=$usable")
        }
        val emptyChat = Request.Builder().url("$url/chat/completions")
            .post("{}".toRequestBody("application/json".toMediaType())).build()
        client.newCall(emptyChat).execute().use {
            assertEquals(401, it.code)
            Log.i("HALO_CLOUD_TEST", "keylessChat=${it.code}")
        }
    }
}
