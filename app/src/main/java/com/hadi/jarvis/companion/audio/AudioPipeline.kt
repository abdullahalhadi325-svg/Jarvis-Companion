package com.hadi.jarvis.companion.audio

import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.EventBus
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.JourneyEntry
import com.hadi.jarvis.companion.core.JourneyLogSink
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Single audio capture & fan-out pipeline for Jarvis Companion.
 * Owns one [AudioFrameSource], 2-second RAM ring buffer with 0.5s pre-roll,
 * per-consumer 50-frame bounded queues, and RMS voice level metering (<= 20 Hz).
 */
class AudioPipeline(
    private val scope: CoroutineScope,
    private val frameSource: AudioFrameSource,
    private val bus: EventBus,
    private val journeyLogSink: JourneyLogSink? = null,
    private val captureDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val consumerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {

    private class ConsumerSlot(
        val consumer: AudioFrameConsumer,
        val dispatcher: CoroutineDispatcher,
    ) {
        val lock = Any()
        val queue = ArrayDeque<AudioFrame>(CONSUMER_QUEUE_CAPACITY)
        var draining = false
        var closed = false
        var droppedCount = 0L
    }

    private val stateLock = Any()
    private val ringBuffer = AudioFrameRingBuffer(
        capacityFrames = AudioFrameRingBuffer.DEFAULT_CAPACITY_FRAMES,
        samplesPerFrame = AudioFrameRingBuffer.DEFAULT_SAMPLES_PER_FRAME,
    )
    private val consumers = LinkedHashSet<ConsumerSlot>()
    private val cancelledTurnIds = LinkedHashSet<String>()

    private var activeTurnId: String? = null
    private var captureJob: Job? = null
    private var sessionToken: Long = 0L
    private var busSubscription: AutoCloseable? = null

    private val totalDropped = AtomicLong(0L)

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _droppedFrameCount = MutableStateFlow(0L)
    val droppedFrameCount: StateFlow<Long> = _droppedFrameCount.asStateFlow()

    private val _effectsStatus = MutableStateFlow(AudioEffectsStatus())
    val effectsStatus: StateFlow<AudioEffectsStatus> = _effectsStatus.asStateFlow()

    private val _hasRecordPermission = MutableStateFlow(frameSource.hasRecordPermission())
    val hasRecordPermission: StateFlow<Boolean> = _hasRecordPermission.asStateFlow()

    fun refreshPermissionState(): Boolean {
        val granted = frameSource.hasRecordPermission()
        _hasRecordPermission.value = granted
        return granted
    }

    fun attachToBus(): AutoCloseable {
        busSubscription?.close()
        val handle = bus.subscribe { envelope ->
            onBusEnvelope(envelope)
        }
        busSubscription = handle
        return handle
    }

    fun detachFromBus() {
        busSubscription?.close()
        busSubscription = null
    }

    fun onBusEnvelope(envelope: BusEnvelope) {
        val turnId = envelope.turnId
        when (envelope.event) {
            is JarvisEvent.TurnCancelled -> {
                if (turnId != null) {
                    val shouldStop = synchronized(stateLock) {
                        recordCancelledTurnLocked(turnId)
                        activeTurnId == turnId
                    }
                    if (shouldStop) {
                        stopRecording(reason = "turn_cancelled")
                    }
                }
            }

            is JarvisEvent.TalkTriggered -> {
                if (turnId.isNullOrBlank()) return
                val alreadyCancelled = synchronized(stateLock) { turnId in cancelledTurnIds }
                if (alreadyCancelled) {
                    logJourney(
                        monotonicMs = monotonicClockMs(),
                        turnId = turnId,
                        kind = "AUDIO_SKIPPED_CANCELLED",
                        detail = "event=TalkTriggered",
                    )
                    return
                }
                startRecording(turnId)
            }

            JarvisEvent.StopTriggered,
            JarvisEvent.Reset,
            -> {
                stopRecording(reason = "stop_triggered")
            }

            is JarvisEvent.TranscriptReady -> {
                val shouldStop = synchronized(stateLock) {
                    turnId != null && activeTurnId == turnId
                }
                if (shouldStop) {
                    stopRecording(reason = "transcript_ready")
                }
            }

            else -> Unit
        }
    }

    fun startRecording(turnId: String): Boolean {
        val granted = refreshPermissionState()
        val startMs = monotonicClockMs()

        if (!granted) {
            logJourney(startMs, turnId, "AUDIO_START_FAILED", "reason=permission_denied")
            bus.publish(JarvisEvent.AudioFailed(ERR_NO_PERMISSION_BN), turnId)
            return false
        }

        val myToken: Long
        synchronized(stateLock) {
            if (activeTurnId != null || _isRunning.value) {
                logJourney(startMs, turnId, "AUDIO_SECOND_START_REJECTED", "activeTurn=${activeTurnId != null}")
                bus.publish(JarvisEvent.AudioFailed(ERR_ALREADY_RUNNING_BN), turnId)
                return false
            }
            if (turnId in cancelledTurnIds) {
                logJourney(startMs, turnId, "AUDIO_SKIPPED_CANCELLED", "reason=cancelled_before_start")
                return false
            }
            sessionToken += 1L
            myToken = sessionToken
            activeTurnId = turnId
        }

        val openResult = frameSource.open(
            sampleRateHz = AudioFrameRingBuffer.SAMPLE_RATE_HZ,
            channelCount = AudioFrameRingBuffer.CHANNEL_COUNT,
            samplesPerFrame = AudioFrameRingBuffer.DEFAULT_SAMPLES_PER_FRAME,
        )

        when (openResult) {
            is AudioSourceOpenResult.Failed -> {
                synchronized(stateLock) {
                    if (sessionToken == myToken) {
                        activeTurnId = null
                    }
                }
                _effectsStatus.value = AudioEffectsStatus()
                val reasonBn = when (openResult.kind) {
                    AudioSourceFailureKind.PERMISSION_DENIED -> ERR_NO_PERMISSION_BN
                    AudioSourceFailureKind.MIC_BUSY -> ERR_MIC_BUSY_BN
                    AudioSourceFailureKind.INIT_FAILED,
                    AudioSourceFailureKind.READ_FAILED,
                    -> ERR_INIT_FAILED_BN
                }
                logJourney(startMs, turnId, "AUDIO_START_FAILED", "kind=${openResult.kind.name}")
                bus.publish(JarvisEvent.AudioFailed(reasonBn), turnId)
                return false
            }

            is AudioSourceOpenResult.Opened -> {
                synchronized(stateLock) {
                    if (sessionToken != myToken || turnId in cancelledTurnIds) {
                        frameSource.close()
                        if (sessionToken == myToken) {
                            activeTurnId = null
                        }
                        return false
                    }
                    _effectsStatus.value = openResult.effectsStatus
                    _isRunning.value = true
                    logJourney(
                        monotonicClockMs(),
                        turnId,
                        "AUDIO_STARTED",
                        "aec=${openResult.effectsStatus.echoCanceler};ns=${openResult.effectsStatus.noiseSuppressor}",
                    )
                    captureJob = scope.launch(captureDispatcher) {
                        runCaptureLoop(turnId, myToken)
                    }
                }
                return true
            }
        }
    }

    fun stopRecording(reason: String = "stopped") {
        val stoppedTurn: String?
        val jobToCancel: Job?
        val shouldEmitStopFinalize: Boolean
        synchronized(stateLock) {
            stoppedTurn = activeTurnId
            jobToCancel = captureJob
            shouldEmitStopFinalize = stoppedTurn != null || _isRunning.value
            if (!shouldEmitStopFinalize) return
            sessionToken += 1L
            activeTurnId = null
            captureJob = null
            _isRunning.value = false
            _effectsStatus.value = AudioEffectsStatus()
            ringBuffer.zeroAndClear()
        }

        frameSource.close()
        jobToCancel?.cancel()

        bus.publish(JarvisEvent.VoiceLevelChanged(0.0f), stoppedTurn)
        logJourney(monotonicClockMs(), stoppedTurn, "AUDIO_STOPPED", "reason=$reason")
    }

    fun registerConsumer(
        consumer: AudioFrameConsumer,
        withPreRoll: Boolean = false,
        customDispatcher: CoroutineDispatcher = consumerDispatcher,
    ): AutoCloseable {
        val slot = ConsumerSlot(consumer, customDispatcher)
        var shouldDrain = false
        synchronized(stateLock) {
            if (withPreRoll) {
                val preRoll = ringBuffer.snapshotPreRoll(AudioFrameRingBuffer.DEFAULT_PRE_ROLL_FRAMES)
                synchronized(slot.lock) {
                    for (frame in preRoll) {
                        slot.queue.addLast(frame)
                    }
                    if (slot.queue.isNotEmpty() && !slot.draining) {
                        slot.draining = true
                        shouldDrain = true
                    }
                }
            }
            consumers.add(slot)
        }
        if (shouldDrain) {
            launchConsumerDrain(slot)
        }
        return AutoCloseable {
            synchronized(stateLock) {
                consumers.remove(slot)
            }
            synchronized(slot.lock) {
                slot.closed = true
                slot.queue.clear()
                slot.draining = false
            }
        }
    }

    /** Exposed strictly for unit tests verifying ring-buffer zeroing after stop. */
    internal fun backingRingMaxAbsForTest(): Int = synchronized(stateLock) {
        ringBuffer.maxAbsSampleInBackingSlots()
    }

    private fun runCaptureLoop(turnId: String, myToken: Long) {
        val sampleBuf = ShortArray(AudioFrameRingBuffer.DEFAULT_SAMPLES_PER_FRAME)
        var firstFrameLogged = false
        var lastVoiceLevelEmitMs = Long.MIN_VALUE

        try {
            while (true) {
                val stillActive = synchronized(stateLock) {
                    sessionToken == myToken && activeTurnId == turnId && _isRunning.value
                }
                if (!stillActive) break

                val read = frameSource.readFrame(sampleBuf)
                val nowMs = monotonicClockMs()

                val activeAfterRead = synchronized(stateLock) {
                    sessionToken == myToken && activeTurnId == turnId && _isRunning.value
                }
                if (!activeAfterRead) break

                if (read < 0) {
                    handleCaptureFailure(turnId, myToken, nowMs, "read_error=$read")
                    return
                }
                if (read == 0) {
                    // Clean EOF from frame source
                    break
                }
                if (read < sampleBuf.size) {
                    for (i in read until sampleBuf.size) {
                        sampleBuf[i] = 0
                    }
                }

                if (!firstFrameLogged) {
                    firstFrameLogged = true
                    logJourney(nowMs, turnId, "AUDIO_FIRST_FRAME", "samples=$read")
                }

                fanOutFrame(sampleBuf, nowMs, turnId)

                if (lastVoiceLevelEmitMs == Long.MIN_VALUE ||
                    nowMs - lastVoiceLevelEmitMs >= VOICE_LEVEL_MIN_INTERVAL_MS
                ) {
                    lastVoiceLevelEmitMs = nowMs
                    val level = computeNormalizedRms(sampleBuf)
                    bus.publish(JarvisEvent.VoiceLevelChanged(level), turnId)
                }
            }
        } catch (_: Throwable) {
            handleCaptureFailure(turnId, myToken, monotonicClockMs(), "capture_exception")
            return
        }

        // If loop exited cleanly without stopRecording having already finalized this token:
        val exitedThisSession = synchronized(stateLock) {
            if (sessionToken == myToken && _isRunning.value) {
                sessionToken += 1L
                activeTurnId = null
                captureJob = null
                _isRunning.value = false
                _effectsStatus.value = AudioEffectsStatus()
                ringBuffer.zeroAndClear()
                true
            } else {
                false
            }
        }
        if (exitedThisSession) {
            frameSource.close()
            bus.publish(JarvisEvent.VoiceLevelChanged(0.0f), turnId)
            logJourney(monotonicClockMs(), turnId, "AUDIO_STOPPED", "reason=eof")
        }
    }

    private fun handleCaptureFailure(
        turnId: String,
        myToken: Long,
        nowMs: Long,
        detail: String,
    ) {
        val handledHere = synchronized(stateLock) {
            if (sessionToken == myToken) {
                sessionToken += 1L
                activeTurnId = null
                captureJob = null
                _isRunning.value = false
                _effectsStatus.value = AudioEffectsStatus()
                ringBuffer.zeroAndClear()
                true
            } else {
                false
            }
        }
        if (handledHere) {
            frameSource.close()
            bus.publish(JarvisEvent.VoiceLevelChanged(0.0f), turnId)
            logJourney(nowMs, turnId, "AUDIO_FAILED", detail)
            bus.publish(JarvisEvent.AudioFailed(ERR_MIC_READ_FAILED_BN), turnId)
        }
    }

    private fun fanOutFrame(samples: ShortArray, monotonicMs: Long, turnId: String) {
        val seq: Long
        val consumerSnapshot: List<ConsumerSlot>
        synchronized(stateLock) {
            seq = ringBuffer.push(samples, monotonicMs)
            consumerSnapshot = consumers.toList()
        }

        for (slot in consumerSnapshot) {
            var shouldDrain = false
            var droppedForConsumer: Long? = null
            synchronized(slot.lock) {
                if (slot.closed) return@synchronized
                if (slot.queue.size >= CONSUMER_QUEUE_CAPACITY) {
                    slot.queue.removeFirst()
                    slot.droppedCount += 1L
                    droppedForConsumer = slot.droppedCount
                }
                // Dedicated ShortArray copy per consumer so consumers cannot mutate each other's frames.
                slot.queue.addLast(
                    AudioFrame(
                        samples = samples.copyOf(),
                        sequence = seq,
                        monotonicMs = monotonicMs,
                    ),
                )
                if (!slot.draining) {
                    slot.draining = true
                    shouldDrain = true
                }
            }
            if (droppedForConsumer != null) {
                val total = totalDropped.incrementAndGet()
                _droppedFrameCount.value = total
                runCatching { slot.consumer.onDropped(droppedForConsumer!!) }
                logJourney(
                    monotonicMs = monotonicMs,
                    turnId = turnId,
                    kind = "AUDIO_FRAME_DROPPED",
                    detail = "consumerDropped=$droppedForConsumer;total=$total",
                )
            }
            if (shouldDrain) {
                launchConsumerDrain(slot)
            }
        }
    }

    private fun launchConsumerDrain(slot: ConsumerSlot) {
        scope.launch(slot.dispatcher) {
            while (true) {
                val frame = synchronized(slot.lock) {
                    if (slot.closed || slot.queue.isEmpty()) {
                        slot.draining = false
                        return@launch
                    }
                    slot.queue.removeFirst()
                }
                try {
                    slot.consumer.onFrame(frame)
                } catch (_: Throwable) {
                    // Isolate failing consumer from recorder and sibling consumers.
                }
            }
        }
    }

    private fun recordCancelledTurnLocked(turnId: String) {
        if (cancelledTurnIds.size >= MAX_CANCELLED_TURNS) {
            val oldest = cancelledTurnIds.firstOrNull()
            if (oldest != null) cancelledTurnIds.remove(oldest)
        }
        cancelledTurnIds.add(turnId)
    }

    private fun logJourney(
        monotonicMs: Long,
        turnId: String?,
        kind: String,
        detail: String,
    ) {
        journeyLogSink?.record(
            JourneyEntry(
                monotonicMs = monotonicMs,
                turnId = turnId,
                kind = kind,
                detail = detail,
            ),
        )
    }

    companion object {
        const val CONSUMER_QUEUE_CAPACITY = 50
        const val MAX_VOICE_LEVEL_EVENTS_PER_SEC = 20
        const val VOICE_LEVEL_MIN_INTERVAL_MS = 1_000L / MAX_VOICE_LEVEL_EVENTS_PER_SEC // 50 ms
        private const val MAX_CANCELLED_TURNS = 256

        const val ERR_NO_PERMISSION_BN = "মাইক্রোফোন ব্যবহারের অনুমতি দেওয়া হয়নি।"
        const val ERR_ALREADY_RUNNING_BN = "মাইক্রোফোন আগে থেকেই চালু আছে।"
        const val ERR_MIC_BUSY_BN = "মাইক্রোফোন এখন অন্য কাজে ব্যস্ত আছে।"
        const val ERR_INIT_FAILED_BN = "মাইক্রোফোন চালু করা যায়নি।"
        const val ERR_MIC_READ_FAILED_BN = "মাইক্রোফোন থেকে অডিও পাওয়া যায়নি।"

        fun computeNormalizedRms(samples: ShortArray): Float {
            if (samples.isEmpty()) return 0f
            var sumSq = 0.0
            for (s in samples) {
                val d = s.toDouble()
                sumSq += d * d
            }
            val rms = sqrt(sumSq / samples.size.toDouble())
            return (rms / 32768.0).toFloat().coerceIn(0f, 1f)
        }
    }
}
