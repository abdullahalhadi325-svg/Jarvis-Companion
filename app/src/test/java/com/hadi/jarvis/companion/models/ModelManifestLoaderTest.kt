package com.hadi.jarvis.companion.models

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelManifestLoaderTest {

    @Test
    fun `parses bundled model_manifest json verbatim`() {
        val assetFile = locateManifestAsset()
        val entries = ModelManifestLoader.parse(assetFile.readText())

        assertEquals(5, entries.size)
        assertEquals(
            listOf(
                "kws-gigaspeech",
                "vad-silero",
                "stt-bn-zipformer",
                "tts-bn-piper",
                "tts-espeak-data",
            ),
            entries.map { it.id },
        )

        entries.forEach { entry ->
            assertNull("Expected null sizeBytes for ${entry.id}", entry.sizeBytes)
            assertNull("Expected null sha256 for ${entry.id}", entry.sha256)
        }

        assertEquals("kws", entries[0].kind)
        assertEquals(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2",
            entries[0].url,
        )
        assertEquals("vad", entries[1].kind)
        assertEquals("MIT", entries[1].license)
        assertEquals("stt", entries[2].kind)
        assertEquals("tts", entries[3].kind)
        assertEquals("tts-data", entries[4].kind)
        assertEquals("GPL-3.0-or-later (espeak-ng data)", entries[4].license)
    }

    @Test
    fun `parses non-null sizeBytes and normalized sha256`() {
        val validSha = "A".repeat(64)
        val json = """
            [
              {
                "id": "test-model",
                "kind": "vad",
                "url": "https://example.com/model.onnx",
                "sizeBytes": 2048,
                "sha256": "$validSha",
                "license": "MIT",
                "source": "unit-test"
              }
            ]
        """.trimIndent()

        val entries = ModelManifestLoader.parse(json)
        assertEquals(1, entries.size)
        assertEquals(2048L, entries[0].sizeBytes)
        assertEquals("a".repeat(64), entries[0].sha256)
    }

    @Test
    fun `rejects invalid sha256 format`() {
        val json = """
            [
              {
                "id": "bad-hash",
                "kind": "vad",
                "url": "https://example.com/model.onnx",
                "sizeBytes": 100,
                "sha256": "not-a-valid-sha",
                "license": "MIT",
                "source": "unit-test"
              }
            ]
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            ModelManifestLoader.parse(json)
        }
    }

    private fun locateManifestAsset(): File {
        val rel = "src/main/assets/model_manifest.json"
        return listOf(File(rel), File("app/$rel")).firstOrNull { it.isFile }
            ?: error("Could not find $rel")
    }
}
