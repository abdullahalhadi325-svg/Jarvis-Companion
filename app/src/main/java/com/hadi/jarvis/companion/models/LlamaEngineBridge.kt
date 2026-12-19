package com.hadi.jarvis.companion.models

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.SystemClock
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.withTimeoutOrNull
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
    fun cancelGeneration() {}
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
        if (_state.value is LlamaBridgeState.Generating) {
            _state.value = LlamaBridgeState.Error(modelId, "Generation in progress; stop it before loading another model")
            return false
        }
        // RAM headroom: mmap still needs working set + KV cache. Refuse honestly
        // instead of letting the native side OOM-kill the whole app.
        val availBytes = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            info.availMem
        }.getOrDefault(Long.MAX_VALUE)
        val neededBytes = (modelFile.length() * 3L / 4L) + 300L * 1024L * 1024L
        if (availBytes < neededBytes) {
            _state.value = LlamaBridgeState.Error(
                modelId,
                "Not enough free RAM to load safely (${availBytes / (1024 * 1024)} MB free, need about ${neededBytes / (1024 * 1024)} MB). Close other apps and retry.",
            )
            return false
        }

        unloadModel()
        _state.value = LlamaBridgeState.Loading(modelId)

        val startTime = clock()
        return try {
            // Native library init is async; wait for it instead of failing the
            // first Test with "Cannot load model in Initializing".
            val initState = withTimeoutOrNull(30_000L) {
                engine.state.first {
                    it is InferenceEngine.State.Initialized ||
                        it is InferenceEngine.State.ModelReady ||
                        it is InferenceEngine.State.Error
                }
            }
            if (initState == null || initState is InferenceEngine.State.Error) {
                val detail = (initState as? InferenceEngine.State.Error)?.exception?.message
                    ?: "native engine init timed out"
                throw IllegalStateException("Native engine not ready: $detail")
            }
            if (initState is InferenceEngine.State.ModelReady) {
                // A model is resident but bridge thought otherwise; unload first.
                runCatching { engine.cleanUp() }
            }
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
        // Vendor cleanUp() throws outside ModelReady/Error and runBlocking-waits
        // on its dispatcher; only call it when it is actually valid.
        val vendorState = runCatching { engine.state.value }.getOrNull()
        if (vendorState is InferenceEngine.State.ModelReady ||
            vendorState is InferenceEngine.State.Error
        ) {
            runCatching { engine.cleanUp() }
        }
        currentModelId = null
        lastColdLoadMs = null
        _state.value = LlamaBridgeState.Unloaded
    }

    override fun cancelGeneration() {
        // Cancel != unload: stop token generation, keep the model resident.
        runCatching { engine.cancelGeneration() }
    }

    override fun isLoaded(): Boolean {
        return currentModelId != null &&
            (_state.value is LlamaBridgeState.Ready || _state.value is LlamaBridgeState.Generating)
    }

    override fun generate(prompt: String, predictLength: Int): Flow<String> {
        val modelId = currentModelId
            ?: return kotlinx.coroutines.flow.flow {
                throw IllegalStateException("No model loaded")
            }
        _state.value = LlamaBridgeState.Generating(modelId)
        return engine.sendUserPrompt(prompt, predictLength).onCompletion {
            // Always return to Ready (success, error or cancel) so the next
            // turn does not unload+reload the whole model.
            if (currentModelId == modelId && _state.value is LlamaBridgeState.Generating) {
                _state.value = LlamaBridgeState.Ready(modelId, lastColdLoadMs ?: 0L)
            }
        }
    }

    override suspend fun benchmark(pp: Int, tg: Int, pl: Int, nr: Int): String {
        return engine.bench(pp, tg, pl, nr)
    }

    override fun getPssBytes(): Long {
        val pssKb = Debug.getPss()
        return pssKb * 1024L
    }
}
