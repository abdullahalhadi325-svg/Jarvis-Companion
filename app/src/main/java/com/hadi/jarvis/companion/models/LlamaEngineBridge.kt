package com.hadi.jarvis.companion.models

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class LlamaBridgeState {
    data object Unloaded : LlamaBridgeState()
    data class Loading(val modelId: String) : LlamaBridgeState()
    data class Ready(val modelId: String, val coldLoadTimeMs: Long) : LlamaBridgeState()
    data class Generating(val modelId: String) : LlamaBridgeState()
    data class Error(val modelId: String?, val message: String) : LlamaBridgeState()
}

interface LlamaEngineBridge {
    val state: StateFlow<LlamaBridgeState>
    val loadedModelId: String?
    val coldLoadTimeMs: Long?

    suspend fun loadModel(modelId: String, modelFile: File): Boolean
    fun unloadModel()
    fun isLoaded(): Boolean
    fun generate(prompt: String, predictLength: Int = 512): Flow<String>
    suspend fun benchmark(pp: Int = 16, tg: Int = 16, pl: Int = 16, nr: Int = 1): String
    fun getPssBytes(): Long
}

class RealLlamaEngineBridge(
    private val context: Context,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) : LlamaEngineBridge {

    private val _state = MutableStateFlow<LlamaBridgeState>(LlamaBridgeState.Unloaded)
    override val state: StateFlow<LlamaBridgeState> = _state.asStateFlow()

    private var currentModelId: String? = null
    private var lastColdLoadMs: Long? = null

    override val loadedModelId: String? get() = currentModelId
    override val coldLoadTimeMs: Long? get() = lastColdLoadMs

    private val engine: InferenceEngine by lazy {
        AiChat.getInferenceEngine(context)
    }

    override suspend fun loadModel(modelId: String, modelFile: File): Boolean {
        if (!modelFile.isFile || modelFile.length() < 4L) {
            _state.value = LlamaBridgeState.Error(modelId, "Model file not found or truncated: ${modelFile.path}")
            return false
        }

        // Validate GGUF magic header ("GGUF" in ASCII: 0x47, 0x47, 0x55, 0x46)
        val header = ByteArray(4)
        val readBytes = modelFile.inputStream().use { it.read(header) }
        if (readBytes < 4 ||
            header[0] != 'G'.code.toByte() ||
            header[1] != 'G'.code.toByte() ||
            header[2] != 'U'.code.toByte() ||
            header[3] != 'F'.code.toByte()
        ) {
            _state.value = LlamaBridgeState.Error(modelId, "Corrupt model: invalid GGUF magic header")
            return false
        }

        if (currentModelId == modelId && isLoaded()) {
            return true
        }

        unloadModel()
        _state.value = LlamaBridgeState.Loading(modelId)

        val startTime = clock()
        return try {
            engine.loadModel(modelFile.absolutePath)
            val loadTime = clock() - startTime
            lastColdLoadMs = loadTime
            currentModelId = modelId
            _state.value = LlamaBridgeState.Ready(modelId, loadTime)
            true
        } catch (t: Throwable) {
            currentModelId = null
            lastColdLoadMs = null
            _state.value = LlamaBridgeState.Error(modelId, t.message ?: "Failed to load native model")
            false
        }
    }

    override fun unloadModel() {
        try {
            engine.cleanUp()
        } catch (_: Throwable) {
        }
        currentModelId = null
        _state.value = LlamaBridgeState.Unloaded
    }

    override fun isLoaded(): Boolean {
        return currentModelId != null && _state.value is LlamaBridgeState.Ready
    }

    override fun generate(prompt: String, predictLength: Int): Flow<String> {
        val modelId = currentModelId ?: error("No model loaded")
        _state.value = LlamaBridgeState.Generating(modelId)
        return engine.sendUserPrompt(prompt, predictLength)
    }

    override suspend fun benchmark(pp: Int, tg: Int, pl: Int, nr: Int): String {
        return engine.bench(pp, tg, pl, nr)
    }

    override fun getPssBytes(): Long {
        val pssKb = Debug.getPss()
        return pssKb * 1024L
    }
}
