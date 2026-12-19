package com.hadi.jarvis.companion

import com.hadi.jarvis.companion.core.CompletenessResult
import com.hadi.jarvis.companion.core.CrashBreadcrumb
import com.hadi.jarvis.companion.core.EngineId
import com.hadi.jarvis.companion.core.EngineOpResult
import com.hadi.jarvis.companion.core.FileCrashBreadcrumbStore
import com.hadi.jarvis.companion.core.GlobalEngineLock
import com.hadi.jarvis.companion.core.InMemoryCrashBreadcrumbStore
import com.hadi.jarvis.companion.core.MemoryGuardDecision
import com.hadi.jarvis.companion.core.MemoryGuardPolicy
import com.hadi.jarvis.companion.core.ModelFileCompleteness
import com.hadi.jarvis.companion.core.PcmPlaybackMath
import com.hadi.jarvis.companion.core.QuarantineEntry
import com.hadi.jarvis.companion.core.ResidentEngineUsage
import com.hadi.jarvis.companion.router.L0Result
import com.hadi.jarvis.companion.router.L0RuleEngine
import com.hadi.jarvis.companion.ui.ModelsPresentation
import com.hadi.jarvis.companion.ui.SpikeModelEntryUi
import com.hadi.jarvis.companion.ui.SpikeModelStatus
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineFixPacketTest {

    @Test
    fun `crash breadcrumb round-trips and survives file persistence`() {
        val tempDir = Files.createTempDirectory("jarvis-bc-test").toFile()
        try {
            val bcFile = File(tempDir, "engine_breadcrumb.txt")
            val qFile = File(tempDir, "engine_quarantine.txt")
            val store = FileCrashBreadcrumbStore(bcFile, qFile)

            val bc = CrashBreadcrumb(
                engineId = EngineId.LLM,
                action = "load|generate",
                modelId = "qwen3-1.7b-q4_k_m",
                startedAtEpochMs = 1_700_000_000_000L,
            )
            store.persistBefore(bc)
            val stale = store.consumeStaleOnStartup()
            assertNotNull(stale)
            assertEquals(EngineId.LLM, stale!!.engineId)
            assertEquals("qwen3-1.7b-q4_k_m", stale.modelId)
            assertEquals(1_700_000_000_000L, stale.startedAtEpochMs)
            assertNull(store.peek())

            val qEntries = listOf(
                QuarantineEntry(
                    engineId = EngineId.LLM,
                    modelId = "qwen3-1.7b-q4_k_m",
                    reason = "Previous load exited unexpectedly",
                    crashedAtEpochMs = 1_700_000_000_500L,
                ),
            )
            store.saveQuarantine(qEntries)
            val loaded = store.loadQuarantine()
            assertEquals(1, loaded.size)
            assertEquals(EngineId.LLM, loaded.first().engineId)
            assertEquals("qwen3-1.7b-q4_k_m", loaded.first().modelId)

            store.saveQuarantine(emptyList())
            assertTrue(store.loadQuarantine().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `in-memory breadcrumb store consumes stale crash once`() {
        val initial = CrashBreadcrumb(EngineId.STT, "decode", "stt-bn-zipformer", 123L)
        val store = InMemoryCrashBreadcrumbStore(initial)
        assertEquals(initial, store.consumeStaleOnStartup())
        assertNull(store.consumeStaleOnStartup())
    }

    @Test
    fun `memory guard refuses oversized llama working set and suggests LRU idle eviction`() {
        val modelBytes = 1_100L * MemoryGuardPolicy.MB // ~1.1 GB Q4_K_M
        val estWorking = MemoryGuardPolicy.estimateLlamaWorkingSetBytes(modelBytes)
        // 880 MB (4/5) + 512 MB KV + 256 MB overhead = 1648 MB
        assertEquals(1_648L * MemoryGuardPolicy.MB, estWorking)

        val resident = listOf(
            ResidentEngineUsage(EngineId.KWS, MemoryGuardPolicy.SHERPA_KWS_EST_BYTES, lastUsedEpochMs = 500L, isBusy = true),
            ResidentEngineUsage(EngineId.STT, MemoryGuardPolicy.SHERPA_STT_EST_BYTES, lastUsedEpochMs = 100L, isBusy = false),
            ResidentEngineUsage(EngineId.TTS, MemoryGuardPolicy.SHERPA_TTS_EST_BYTES, lastUsedEpochMs = 200L, isBusy = false),
        )

        val tightAvail = 1_900L * MemoryGuardPolicy.MB // less than 1648 + 512 = 2160 MB
        val decision = MemoryGuardPolicy.evaluate(EngineId.LLM, estWorking, tightAvail, resident)
        assertTrue(decision is MemoryGuardDecision.Refuse)
        val refuse = decision as MemoryGuardDecision.Refuse
        assertTrue(refuse.reasonEn.contains("Low RAM"))
        assertTrue(refuse.reasonBn.contains("RAM"))
        // Should suggest oldest idle first (STT, then TTS) and NEVER busy KWS
        assertEquals(listOf(EngineId.STT, EngineId.TTS), refuse.suggestedEvictions)

        val evictions = MemoryGuardPolicy.selectEvictionsForHeadroom(EngineId.LLM, estWorking, tightAvail, resident)
        assertEquals(listOf(EngineId.STT, EngineId.TTS), evictions)

        val generousAvail = 2_600L * MemoryGuardPolicy.MB
        assertTrue(MemoryGuardPolicy.evaluate(EngineId.LLM, estWorking, generousAvail, resident) is MemoryGuardDecision.Allow)
    }

    @Test
    fun `model completeness rejects leftover archives, partial transducer, empty onnx, bad gguf, and incomplete espeak`() {
        val root = Files.createTempDirectory("jarvis-complete-test").toFile()
        try {
            // 1. Leftover archive without extracted transducer
            val sttLeftover = File(root, "stt-leftover").apply { mkdirs() }
            File(sttLeftover, "model.tar.bz2").writeBytes(ByteArray(64))
            val r1 = ModelFileCompleteness.check(sttLeftover, "stt")
            assertTrue(r1 is CompletenessResult.Incomplete)
            assertTrue((r1 as CompletenessResult.Incomplete).reason.contains("not extracted", ignoreCase = true))

            // 2. Partial transducer missing joiner & tokens.txt
            val sttPartial = File(root, "stt-partial").apply { mkdirs() }
            File(sttPartial, "encoder.int8.onnx").writeBytes(ByteArray(16))
            File(sttPartial, "decoder.int8.onnx").writeBytes(ByteArray(16))
            val r2 = ModelFileCompleteness.check(sttPartial, "stt")
            assertTrue(r2 is CompletenessResult.Incomplete)
            assertTrue((r2 as CompletenessResult.Incomplete).missing.contains("tokens.txt"))

            // 3. Complete transducer
            val sttOk = File(root, "stt-ok").apply { mkdirs() }
            File(sttOk, "encoder.int8.onnx").writeBytes(ByteArray(16))
            File(sttOk, "decoder.int8.onnx").writeBytes(ByteArray(16))
            File(sttOk, "joiner.int8.onnx").writeBytes(ByteArray(16))
            File(sttOk, "tokens.txt").writeText("a 0\n")
            assertTrue(ModelFileCompleteness.check(sttOk, "stt").isComplete)

            // 4. Empty VAD .onnx rejected; non-empty accepted
            val vadDir = File(root, "vad").apply { mkdirs() }
            File(vadDir, "silero_vad.onnx").writeBytes(ByteArray(0))
            assertFalse(ModelFileCompleteness.check(vadDir, "vad").isComplete)
            File(vadDir, "silero_vad.onnx").writeBytes(ByteArray(32))
            assertTrue(ModelFileCompleteness.check(vadDir, "vad").isComplete)

            // 5. Piper TTS needs onnx + (tokens.txt or .onnx.json)
            val ttsDir = File(root, "tts").apply { mkdirs() }
            File(ttsDir, "bn_BD.onnx").writeBytes(ByteArray(32))
            assertFalse(ModelFileCompleteness.check(ttsDir, "tts").isComplete)
            File(ttsDir, "tokens.txt").writeText("a 0\n")
            assertTrue(ModelFileCompleteness.check(ttsDir, "tts").isComplete)

            // 6. eSpeak data needs phontab + phondata + lang/ or voices/
            val espeak = File(root, "espeak").apply { mkdirs() }
            val espeakData = File(espeak, "espeak-ng-data").apply { mkdirs() }
            File(espeakData, "phontab").writeBytes(ByteArray(8))
            assertFalse(ModelFileCompleteness.check(espeak, "tts-data").isComplete)
            File(espeakData, "phondata").writeBytes(ByteArray(8))
            assertFalse(ModelFileCompleteness.check(espeak, "tts-data").isComplete)
            File(espeakData, "lang").mkdirs()
            assertTrue(ModelFileCompleteness.check(espeak, "tts-data").isComplete)

            // 7. GGUF bad magic & truncation
            val ggufDir = File(root, "gguf").apply { mkdirs() }
            val ggufFile = File(ggufDir, "qwen3.gguf")
            ggufFile.writeBytes("NOPE1234".toByteArray())
            assertFalse(ModelFileCompleteness.check(ggufDir, "local-llm").isComplete)
            ggufFile.writeBytes("GGUF0001".toByteArray())
            assertFalse(ModelFileCompleteness.check(ggufDir, "local-llm", expectedMinBytes = 1024L).isComplete)
            assertTrue(ModelFileCompleteness.check(ggufDir, "local-llm", expectedMinBytes = 4L).isComplete)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `pcm playback math sanitizes nan inf, detects silence, and produces audible 440hz tone`() {
        val dirty = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0.5f, -0.5f, 2.0f)
        val pcm = PcmPlaybackMath.floatToPcm16(dirty)
        assertEquals(0.toShort(), pcm[0])
        assertEquals(0.toShort(), pcm[1])
        assertEquals(0.toShort(), pcm[2])
        assertTrue(pcm[3] > 16000)
        assertTrue(pcm[4] < -16000)
        assertEquals(Short.MAX_VALUE, pcm[5])

        val silent = PcmPlaybackMath.computeStats(FloatArray(512), 22_050)
        assertTrue(silent.isNearSilence)

        val tone = PcmPlaybackMath.generateSineTone(freqHz = 440f, durationMs = 600, sampleRateHz = 22_050, amplitude = 0.35f)
        val toneStats = PcmPlaybackMath.computeStatsPcm16(tone, 22_050)
        assertEquals(13_230, toneStats.sampleCount)
        assertFalse(toneStats.isNearSilence)
        assertTrue(toneStats.peak in 0.30f..0.40f)
        assertTrue(toneStats.rms in 0.20f..0.30f)
        assertEquals(0, toneStats.clippedCount)
        println(
            "SOUND_PROOF_SINE_440HZ sampleRate=${toneStats.sampleRateHz} samples=${toneStats.sampleCount} " +
                "durationMs=${toneStats.durationMs} peak=${"%.4f".format(toneStats.peak)} rms=${"%.4f".format(toneStats.rms)}",
        )

        val pulse = PcmPlaybackMath.generateTestSpeechPulse(durationMs = 800, sampleRateHz = 16_000)
        val pulseStats = PcmPlaybackMath.computeStats(pulse, 16_000)
        assertEquals(12_800, pulseStats.sampleCount)
        assertFalse(pulseStats.isNearSilence)

        // Attack/release envelope matches 0.55 attack / 0.14 release
        val attacked = PcmPlaybackMath.attackReleaseEnvelope(current = 0f, target = 1f)
        val released = PcmPlaybackMath.attackReleaseEnvelope(current = 1f, target = 0f)
        assertEquals(0.55f, attacked, 0.001f)
        assertEquals(0.86f, released, 0.001f)

        val chunkLevel = PcmPlaybackMath.computeChunkLevel(tone, 1000, 1024)
        assertTrue(chunkLevel in 0.5f..1.0f)
    }

    @Test
    fun `global engine lock serializes concurrent ops, handles timeout, and releases after failure`() = runBlocking {
        val lock = GlobalEngineLock(defaultTimeoutMs = 1_000L)
        val active = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)

        val j1 = async {
            lock.withLockTimeout("op1") {
                val now = active.incrementAndGet()
                maxConcurrent.updateAndGet { maxOf(it, now) }
                delay(120L)
                active.decrementAndGet()
                EngineOpResult.Success("one")
            }
        }
        val j2 = async {
            lock.withLockTimeout("op2") {
                val now = active.incrementAndGet()
                maxConcurrent.updateAndGet { maxOf(it, now) }
                delay(80L)
                active.decrementAndGet()
                EngineOpResult.Success("two")
            }
        }
        assertTrue(j1.await().isSuccess)
        assertTrue(j2.await().isSuccess)
        assertEquals(1, maxConcurrent.get())

        // Timeout returns Refused instead of deadlock
        val holder = async {
            lock.withLockTimeout("slow") {
                delay(300L)
                EngineOpResult.Success("slow")
            }
        }
        delay(30L)
        val timedOut = lock.withLockTimeout<String>("impatient", timeoutMs = 60L) {
            EngineOpResult.Success("never")
        }
        assertTrue(timedOut is EngineOpResult.Refused)
        assertTrue(holder.await().isSuccess)

        // Exception becomes Failed and unlocks cleanly
        val failed = lock.withLockTimeout<String>("boom") {
            throw IllegalStateException("simulated native crash guard")
        }
        assertTrue(failed is EngineOpResult.Failed)
        assertFalse(lock.isLocked())
        val after = lock.withLockTimeout("recover") { EngineOpResult.Success("ok") }
        assertTrue(after.isSuccess)
    }

    @Test
    fun `question chain greeting stays instant, unknown escalates cleanly, and models wording clarifies load`() {
        val l0 = L0RuleEngine()
        val greet = l0.evaluate("hi jarvis")
        assertTrue(greet is L0Result.DirectReply)

        val unknown = l0.evaluate("What is the distance to Andromeda galaxy in parsecs?")
        assertTrue(unknown is L0Result.NoMatch)

        val activeRow = ModelsPresentation.buildRow(
            SpikeModelEntryUi(
                id = "stt-bn-zipformer",
                kind = "stt",
                license = "Apache-2.0",
                source = "sherpa-onnx",
                hasExpectedSha256 = true,
                status = SpikeModelStatus.ReadyVerified(sha256 = "abc123"),
                isActive = true,
            ),
        )
        assertTrue(activeRow.stateLabel.contains("loads on first use", ignoreCase = true))
    }
}
