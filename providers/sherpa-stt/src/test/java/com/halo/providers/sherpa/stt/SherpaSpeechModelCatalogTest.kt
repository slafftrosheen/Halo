package com.halo.providers.sherpa.stt

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SherpaSpeechModelCatalogTest {
    @Test fun largeWhisperModelsArePinnedAndRequireExplicitSelection() {
        val catalog = SherpaSpeechModelCatalog
        val sizes = mapOf("whisper-medium" to 946072270L, "whisper-turbo" to 1036613791L)
        for ((id, bytes) in sizes) {
            val spec = requireNotNull(catalog.byId(id))
            assertEquals(bytes, spec.expectedBytes)
            assertEquals(setOf("encoder", "decoder", "tokens"), spec.files.map { it.role }.toSet())
            assertTrue(spec.files.all { it.sha256?.matches(Regex("[a-f0-9]{64}")) == true })
            assertTrue(spec.sourceUrl.matches(Regex("https://huggingface.co/csukuangfj/sherpa-onnx-$id/tree/[a-f0-9]{40}")))
            assertEquals(spec, catalog.resolve(spec.providerId) { it.id == id })
        }
        assertTrue(catalog.resolve("AUTOMATIC") { it.id in sizes } == null)
    }

    @Test
    fun incompleteWhisperModelIsNotInstalled() {
        val directory = createTempDir(prefix = "halo-sherpa-")
        try {
            File(directory, "tiny-encoder.int8.onnx").writeBytes(ByteArray(10_000_001))
            assertFalse(
                SherpaSpeechModelCatalog.isInstalled(
                    directory,
                    SherpaSpeechModelCatalog.whisperTiny
                )
            )
            assertTrue(
                SherpaSpeechModelCatalog.missingFiles(
                    directory,
                    SherpaSpeechModelCatalog.whisperTiny
                ).contains("tiny-decoder.int8.onnx")
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun completeWhisperModelPassesValidation() {
        val directory = createTempDir(prefix = "halo-sherpa-")
        try {
            SherpaSpeechModelCatalog.whisperTiny.files.forEach { spec ->
                java.io.RandomAccessFile(File(directory, spec.name), "rw").use { it.setLength(spec.expectedBytes) }
            }
            assertTrue(
                SherpaSpeechModelCatalog.isInstalled(
                    directory,
                    SherpaSpeechModelCatalog.whisperTiny
                )
            )
            assertTrue(
                SherpaSpeechModelCatalog.missingFiles(
                    directory,
                    SherpaSpeechModelCatalog.whisperTiny
                ).isEmpty()
            )
        } finally {
            directory.deleteRecursively()
        }
    }
}
