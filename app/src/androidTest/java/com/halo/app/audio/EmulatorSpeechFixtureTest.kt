package com.halo.app.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.di.ManualDependencyGraph
import com.halo.cognition.language.ToolActionIntent
import com.halo.cognition.language.ToolActionReason
import com.halo.engines.interpretation.InterpretationEngine
import com.halo.providers.sherpa.stt.SherpaOfflineSpeechRecognitionProvider
import com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog
import com.halo.runtime.cognition.blackboard.DefaultBlackboard
import com.halo.runtime.events.DefaultEventBus
import com.halo.runtime.speech.SpeechPerceptionBridge
import com.halo.sdk.host.AudioBuffer
import com.halo.sdk.host.AudioFrame
import com.halo.sdk.provider.RecognitionResult
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.runtime.HaloEvent
import com.halo.sdk.runtime.Modality
import com.halo.sdk.runtime.Observation
import com.halo.sdk.runtime.ObservationCreated
import com.halo.sdk.runtime.Source
import com.halo.sdk.runtime.SpeechInputTurn
import com.halo.sdk.runtime.SpeechObservationPayload
import com.halo.sdk.runtime.SpeechRecognized
import com.halo.sdk.runtime.SpeechRejected
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Opt in with -e haloSpeechFixture tiny. Only synthetic 16 kHz mono test files are decoded.
 * The isolated speech bus never publishes to the app session or reads notes or places. */
@RunWith(AndroidJUnit4::class)
class EmulatorSpeechFixtureTest {
    @Test fun whisperTinyDecodesCalculatorAndRoutesNotebookSearch() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("haloSpeechFixture") == "tiny")
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "halo-voice-test")
        val spec = SherpaSpeechModelCatalog.whisperTiny
        for (file in spec.files) {
            val digest = MessageDigest.getInstance("SHA-256")
            File(dir, file.name).inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            assertEquals(file.sha256, digest.digest().joinToString("") { "%02x".format(it) })
        }
        val fixture = File(dir, "fixture.pcm")
        require(fixture.length() in 32000L..320000L && fixture.length() % 2 == 0L)
        val recognizer = SherpaOfflineSpeechRecognitionProvider(dir, language = "en")
        try {
            assertTrue(recognizer.health())
            val result = recognizer.recognize(audio(fixture.readBytes(), "fixture-calculator"))
            for (keyword in listOf("calculator", "time")) {
                assertEquals("Missing or repeated $keyword", 1,
                    Regex("\\b$keyword\\b", RegexOption.IGNORE_CASE).findAll(result.text).count())
            }

            checkWorkspaceRead(recognizer, "notes-music", "Show me my notes about music.",
                "halo_search_notebook", mapOf("compact" to true, "limit" to 5, "origin" to "NOTE", "query" to "music"))
            checkWorkspaceRead(recognizer, "saved-places", "Show me my saved places.",
                "halo_maps_saved_places", mapOf("compact" to true), nonCommand = "Show me my safe places")

            // Replay the original 300-frame decoder output separately from the fresh audio.
            val echo = admit(RecognitionResult(
                "Show me my safe places. Show me my safe places. Show me my safe", "en"), "fixture-loop")
            assertTrue("A looping transcript must not become an observation", echo is SpeechRejected)
            assertEquals("REPETITIVE_HALLUCINATION", (echo as SpeechRejected).reason)
            assertEquals("fixture-loop", echo.captureId)
            checkWorkspaceRead(recognizer, "places-retry", "List my saved places.",
                "halo_maps_saved_places", mapOf("compact" to true))
        } finally { recognizer.close() }
    }

    private fun audio(bytes: ByteArray, captureId: String): AudioBuffer {
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = ShortArray(data.remaining()).also { data.get(it) }
        return AudioBuffer(listOf(AudioFrame(samples, 16000, 1, 0L)), captureId)
    }

    private suspend fun recognizeFixture(recognizer: SherpaOfflineSpeechRecognitionProvider, fixture: String): HaloEvent {
        // Windows SAPI, Microsoft David Desktop, rate -1. Raw signed 16-bit little-endian PCM.
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("speech-$fixture-16000.pcm").use { it.readBytes() }
        val captureId = "fixture-$fixture"
        withTimeout(10_000) { recognizer.awaitQuiescent() }
        val result = recognizer.recognize(audio(bytes, captureId))
        return admit(result, captureId)
    }

    private suspend fun admit(result: RecognitionResult, captureId: String): HaloEvent {
        val bus = DefaultEventBus()
        return withTimeout(5_000) {
            val bridge = SpeechPerceptionBridge(bus, this)
            bridge.start()
            try {
                yield() // Start the bridge's collector before publishing to the non-replaying bus.
                val outcome = async(start = CoroutineStart.UNDISPATCHED) {
                    bus.events().first { it is ObservationCreated || it is SpeechRejected }
                }
                bus.publish(SpeechRecognized(timestamp = System.currentTimeMillis(), text = result.text,
                    locale = result.language, input = SpeechInputTurn(captureId), confidence = result.confidence,
                    quality = result.quality, metrics = result.metrics))
                outcome.await()
            } finally {
                bridge.stop()
            }
        }
    }

    private suspend fun checkWorkspaceRead(
        recognizer: SherpaOfflineSpeechRecognitionProvider,
        fixture: String,
        phrase: String,
        operation: String,
        arguments: Map<String, Any>,
        nonCommand: String? = null,
    ) {
        val captureId = "fixture-$fixture"
        val event = recognizeFixture(recognizer, fixture)
        if (event is SpeechRejected) error("Synthetic speech rejected: ${event.reason}")
        val observation = (event as ObservationCreated).observation
        val engine = InterpretationEngine(DefaultBlackboard(), DefaultEventBus())
        val spoken = engine.interpret(observation).interpretation
        assertEquals(Source.MICROPHONE, spoken.source)
        assertEquals("VOICE", spoken.metadata["inputModality"])
        val dispatcher = ManualDependencyGraph.nativeCapabilityDispatcher
        // A single "safe places" is still a misrecognition. It must not read saved locations.
        if (nonCommand != null && spoken.transcript.trimEnd('.', '!', '?').equals(nonCommand, ignoreCase = true)) {
            assertNull(fixture, dispatcher.requestFor(spoken))
            return
        }
        assertEquals(fixture, ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP), spoken.intent)
        val typed = engine.interpret(Observation(modality = Modality.TEXT, source = Source.USER,
            payload = SpeechObservationPayload(phrase, "en"))).interpretation
        val request = requireNotNull(dispatcher.requestFor(spoken)) { "Unresolved synthetic speech: $fixture" }
        assertEquals(captureId, request.interactionId)
        assertEquals(fixture, operation, request.operation)
        assertEquals(fixture, arguments, request.arguments)
        assertEquals(request, dispatcher.requestFor(typed)?.copy(interactionId = captureId))
        assertNull(ManualDependencyGraph.toolRegistry.validate(ToolCall(
            request.interactionId, request.operation, request.arguments)))
    }
}
