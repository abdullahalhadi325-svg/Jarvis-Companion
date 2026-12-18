package com.hadi.jarvis.companion.models

import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BrainModelManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var fakeBridge: FakeLlamaEngineBridge

    private class FakeLlamaEngineBridge : LlamaEngineBridge {
        private val _state = MutableStateFlow<LlamaBridgeState>(LlamaBridgeState.Unloaded)
        override val state: StateFlow<LlamaBridgeState> = _state
        override var loadedModelId: String? = null
        override var coldLoadTimeMs: Long? = null

        var loadAttempts = 0
        var unloadCalls = 0

        override suspend fun loadModel(modelId: String, modelFile: File): Boolean {
            loadAttempts++
            if (!modelFile.isFile || modelFile.length() < 4L) {
                _state.value = LlamaBridgeState.Error(modelId, "Truncated")
                return false
            }
            // Check GGUF magic header
            val header = ByteArray(4)
            val read = modelFile.inputStream().use { it.read(header) }
            if (read < 4 ||
                header[0] != 'G'.code.toByte() ||
                header[1] != 'G'.code.toByte() ||
                header[2] != 'U'.code.toByte() ||
                header[3] != 'F'.code.toByte()
            ) {
                _state.value = LlamaBridgeState.Error(modelId, "Corrupt model: invalid GGUF magic header")
                return false
            }
            loadedModelId = modelId
            coldLoadTimeMs = 45L
            _state.value = LlamaBridgeState.Ready(modelId, 45L)
            return true
        }

        override fun unloadModel() {
            unloadCalls++
            loadedModelId = null
            _state.value = LlamaBridgeState.Unloaded
        }

        override fun isLoaded(): Boolean = loadedModelId != null && _state.value is LlamaBridgeState.Ready

        override fun generate(prompt: String, predictLength: Int): Flow<String> = flowOf("token1", "token2")

        override suspend fun benchmark(pp: Int, tg: Int, pl: Int, nr: Int): String = "15.2 tok/s"

        override fun getPssBytes(): Long = 250L * 1024L * 1024L
    }

    @Before
    fun setUp() {
        filesDir = tempFolder.newFolder("files")
        fakeBridge = FakeLlamaEngineBridge()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun createValidGgufBytes(payload: String = "valid-model-content"): ByteArray {
        val magic = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())
        return magic + payload.toByteArray()
    }

    @Test
    fun `import verifies SHA-256 against catalog and renames atomically on match`() = runBlocking {
        val validBytes = createValidGgufBytes("qwen3-slm-data")
        val expectedHash = sha256Hex(validBytes)

        val entry = ModelManifestEntry(
            id = "qwen3-0.6b-q4_0",
            kind = "slm-router",
            url = "https://example.com/models/Qwen3-0.6B-Q4_0.gguf",
            sizeBytes = validBytes.size.toLong(),
            sha256 = expectedHash,
            license = "Apache-2.0",
            source = "test",
        )

        val manager = BrainModelManager(filesDir, fakeBridge, listOf(entry))
        val stream = ByteArrayInputStream(validBytes)
        val success = manager.importModelFromStream("qwen3-0.6b-q4_0", stream, "imported.gguf")

        assertTrue("Import must succeed with matching hash", success)
        val state = manager.modelStates.value["qwen3-0.6b-q4_0"]
        assertTrue(state is BrainModelState.Ready)
        val ready = state as BrainModelState.Ready
        assertTrue(ready.verified)
        assertTrue(ready.file.isFile)
        assertFalse("Part file must not remain", File(ready.file.parentFile, "${ready.file.name}.part").exists())
    }

    @Test
    fun `import refuses on SHA-256 mismatch and deletes part file`() = runBlocking {
        val bytes = createValidGgufBytes("mismatch-data")
        val wrongHash = "0000000000000000000000000000000000000000000000000000000000000000"

        val entry = ModelManifestEntry(
            id = "qwen3-0.6b-q4_0",
            kind = "slm-router",
            url = "https://example.com/models/Qwen3-0.6B-Q4_0.gguf",
            sizeBytes = bytes.size.toLong(),
            sha256 = wrongHash,
            license = "Apache-2.0",
            source = "test",
        )

        val manager = BrainModelManager(mockContext, fakeBridge, listOf(entry))
        val stream = ByteArrayInputStream(bytes)
        val success = manager.importModelFromStream("qwen3-0.6b-q4_0", stream, "imported.gguf")

        assertFalse("Import must fail on SHA-256 mismatch", success)
        val state = manager.modelStates.value["qwen3-0.6b-q4_0"]
        assertTrue(state is BrainModelState.Failed)
        val failed = state as BrainModelState.Failed
        assertTrue(failed.reason.contains("SHA-256 mismatch"))

        val targetFile = manager.getModelFile(entry)
        assertFalse(targetFile.exists())
        assertFalse(File(targetFile.parentFile, "${targetFile.name}.part").exists())
    }

    @Test
    fun `loadModel checks GGUF magic header and refuses corrupted file honestly without crash`() = runBlocking {
        val corruptBytes = "NOT_GGUF_DATA".toByteArray()
        val corruptHash = sha256Hex(corruptBytes)

        val entry = ModelManifestEntry(
            id = "qwen3-1.7b-q4_k_m",
            kind = "local-llm",
            url = "https://example.com/models/Qwen3-1.7B-Q4_K_M.gguf",
            sizeBytes = corruptBytes.size.toLong(),
            sha256 = corruptHash,
            license = "Apache-2.0",
            source = "test",
        )

        val manager = BrainModelManager(mockContext, fakeBridge, listOf(entry))
        manager.importModelFromStream("qwen3-1.7b-q4_k_m", ByteArrayInputStream(corruptBytes), "corrupt.gguf")

        val loaded = manager.loadModel("qwen3-1.7b-q4_k_m")
        assertFalse("Corrupt model must fail to load", loaded)
        val bridgeState = fakeBridge.state.value
        assertTrue(bridgeState is LlamaBridgeState.Error)
        val err = bridgeState as LlamaBridgeState.Error
        assertTrue(err.message.contains("invalid GGUF magic header"))
    }

    @Test
    fun `delete requires explicit confirmation and clears files`() = runBlocking {
        val validBytes = createValidGgufBytes("content")
        val entry = ModelManifestEntry(
            id = "qwen3-0.6b-q4_0",
            kind = "slm-router",
            url = "https://example.com/models/Qwen3-0.6B-Q4_0.gguf",
            sizeBytes = validBytes.size.toLong(),
            sha256 = sha256Hex(validBytes),
            license = "Apache-2.0",
            source = "test",
        )
        val manager = BrainModelManager(mockContext, fakeBridge, listOf(entry))
        manager.importModelFromStream("qwen3-0.6b-q4_0", ByteArrayInputStream(validBytes), "model.gguf")

        // Without confirmation -> refuses delete
        val unconfirmed = manager.deleteModel("qwen3-0.6b-q4_0", confirmed = false)
        assertFalse(unconfirmed)
        assertTrue(manager.getModelFile(entry).exists())

        // With confirmation -> deletes
        val confirmed = manager.deleteModel("qwen3-0.6b-q4_0", confirmed = true)
        assertTrue(confirmed)
        assertFalse(manager.getModelFile(entry).exists())
        assertEquals(BrainModelState.NotDownloaded, manager.modelStates.value["qwen3-0.6b-q4_0"])
    }

    @Test
    fun `swapToModel unloads current and loads target with progress caption`() = runBlocking {
        val slmBytes = createValidGgufBytes("slm")
        val llmBytes = createValidGgufBytes("llm")

        val slmEntry = ModelManifestEntry(
            id = "qwen3-0.6b-q4_0",
            kind = "slm-router",
            url = "https://example.com/models/Qwen3-0.6B-Q4_0.gguf",
            sizeBytes = slmBytes.size.toLong(),
            sha256 = sha256Hex(slmBytes),
            license = "Apache-2.0",
            source = "test",
        )
        val llmEntry = ModelManifestEntry(
            id = "qwen3-1.7b-q4_k_m",
            kind = "local-llm",
            url = "https://example.com/models/Qwen3-1.7B-Q4_K_M.gguf",
            sizeBytes = llmBytes.size.toLong(),
            sha256 = sha256Hex(llmBytes),
            license = "Apache-2.0",
            source = "test",
        )

        val manager = BrainModelManager(mockContext, fakeBridge, listOf(slmEntry, llmEntry))
        manager.importModelFromStream("qwen3-0.6b-q4_0", ByteArrayInputStream(slmBytes), "slm.gguf")
        manager.importModelFromStream("qwen3-1.7b-q4_k_m", ByteArrayInputStream(llmBytes), "llm.gguf")

        manager.loadModel("qwen3-0.6b-q4_0")
        assertEquals("qwen3-0.6b-q4_0", fakeBridge.loadedModelId)

        val captions = mutableListOf<String>()
        val swapped = manager.swapToModel("qwen3-1.7b-q4_k_m") { captions += it }
        assertTrue(swapped)
        assertEquals("qwen3-1.7b-q4_k_m", fakeBridge.loadedModelId)
        assertTrue(captions.any { it.contains("মডেল পরিবর্তন") })
        assertTrue(captions.any { it.contains("মডেল প্রস্তুত") })
    }
}
