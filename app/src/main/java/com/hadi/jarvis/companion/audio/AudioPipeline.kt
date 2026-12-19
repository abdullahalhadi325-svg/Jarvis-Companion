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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface AudioConsumerHandle : AutoCloseable {
    fun droppedFrames(): Long
}

/**
 * Single audio capture pipeline owning the app's single recorder source,
 * RAM-only 2-second ring buffer with 0.5-second pre-roll, isolated per-consumer
 * bounded queues (50 frames), RMS voice level metering (<= 20 Hz), and
 * bus-driven start/stop lifecycle.
 */
class AudioPipeline(
    private val eventBus: EventBus,
    private val frameSource: AudioFrameSource,
    private val journeyLog: JourneyLogSink,
    private val consumerScope: CoroutineScope,
    private val consumerDispatcher: CoroutineDispatcher,
    private val monotonicClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val ringBuffer: PcmRingBuffer = PcmRingBuffer(),
    private val consumerQueueCapacity: Int = AudioRecorderConfig.CONSUMER_QUEUE_CAPACITY,
    private val preRollFrames: Int = AudioRecorderConfig.PRE_ROLL_FRAMES,
) {
    private class ConsumerEntry(
        val onFrame: (AudioFrame) -> Unit,
    ) : AudioConsumerHandle {
        val queueLock = Any()
        val queue = ArrayDeque<AudioFrame>()
        var active = true
        var draining = false
        val drops = AtomicLong(0L)

        override fun droppedFrames(): Long = drops.get()

        override fun close() {
            synchronized(queueLock) {
                active = false
                queue.clear()
            }
        }
    }

    private val stateLock = Any()
    private val ringLock = Any()
    private val voiceLevelLock = Any()

    private val consumers = LinkedHashSet<ConsumerEntry>()
    private val cancelledTurnIds = LinkedHashSet<String>()

    private var activeTurnId: String? = null
    private var recording = false
    private var firstFrameRecorded = false
    private var lastVoiceLevelPublishedMs = -1L
    private var sessionEpoch = 0L
    private var ringActiveEpoch = -1L

    @Volatile
    private var activeVoiceEpoch = -1L

    internal var beforeRingWriteHookForTest: (() -> Unit)? = null

    private val totalDroppedFrames = AtomicLong(0L)

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _droppedFrameCount = MutableStateFlow(0L)
    val droppedFrameCount: StateFlow<Long> = _droppedFrameCount.asStateFlow()

    private val _effectsStatus = MutableStateFlow(AudioEffectsStatus())
    val effectsStatus: StateFlow<AudioEffectsStatus> = _effectsStatus.asStateFlow()

    /** Latest-only >=50 Hz mic envelope stream for the orb; never logged and never floods eventBus. */
    private val _highRateVoiceLevel = MutableStateFlow(0f)
    val highRateVoiceLevel: StateFlow<Float> = _highRateVoiceLevel.asStateFlow()

    /**
     * When true, the production voice loop (Sherpa VAD+STT, own AudioRecord)
     * owns the mic on Talk; this pipeline must not also open the recorder.
     * Frames/levels then come from the speech engine, not this pipeline.
     */
    @Volatile
    var externalVoiceLoopOwnsMic: Boolean = false

    fun attachToBus(): AutoCloseable = eventBus.subscribe(::onEnvelope)

    fun onEnvelope(envelope: BusEnvelope) {
        val turnId = envelope.turnId
        when (envelope.event) {
            is JarvisEvent.TurnCancelled -> {
                var shouldStop = false
                synchronized(stateLock) {
                    if (turnId != null) {
                        rememberCancelledTurnLocked(turnId)
                        if (recording && activeTurnId == turnId) {
                            shouldStop = true
                        }
                    }
                }
                if (shouldStop) {
                    stopRecording(reason = "turn_cancelled_${envelope.event.reason.name}")
                }
            }

            JarvisEvent.StopTriggered,
            JarvisEvent.Reset,
            -> {
                stopRecording(reason = "stop_triggered")
            }

            is JarvisEvent.TranscriptReady -> {
                val shouldStop = synchronized(stateLock) {
                    recording && turnId != null && activeTurnId == turnId
                }
                if (shouldStop) {
                    stopRecording(reason = "transcript_ready")
                }
            }

            JarvisEvent.TalkTriggered -> {
                if (externalVoiceLoopOwnsMic) {
                    return
                }
                if (turnId.isNullOrBlank()) {
                    return
                }
                var replaceOldTurn = false
                synchronized(stateLock) {
                    if (turnId in cancelledTurnIds) {
                        journeyLog.record(
                            JourneyEntry(
                                monotonicMs = monotonicClockMs(),
                                turnId = turnId,
                                kind = "AUDIO_SKIPPED_CANCELLED_TURN",
                                detail = "talk_after_cancel",
                            ),
                        )
                        return
                    }
                    if (recording && activeTurnId != null && activeTurnId != turnId) {
                        rememberCancelledTurnLocked(activeTurnId!!)
                        replaceOldTurn = true
                    }
                }
                if (replaceOldTurn) {
                    stopRecording(reason = "replaced_by_new_turn")
                }
                startRecording(turnId)
            }

            else -> Unit
        }
    }

    fun startRecording(turnId: String): Boolean {
        val startMs = monotonicClockMs()
        synchronized(stateLock) {
            if (recording) {
                journeyLog.record(
                    JourneyEntry(
                        monotonicMs = startMs,
                        turnId = turnId,
                        kind = "AUDIO_START_FAILED",
                        detail = "reason=already_running",
                    ),
                )
                eventBus.publish(
                    JarvisEvent.AudioFailed(AndroidAudioFrameSource.REASON_ALREADY_RUNNING_BN),
                    turnId = turnId,
                )
                return false
            }
            if (turnId in cancelledTurnIds) {
                journeyLog.record(
                    JourneyEntry(
                        monotonicMs = startMs,
                        turnId = turnId,
                        kind = "AUDIO_SKIPPED_CANCELLED_TURN",
                        detail = "start_after_cancel",
                    ),
                )
                return false
            }

            val captureEpoch = ++sessionEpoch
            synchronized(ringLock) {
                ringActiveEpoch = captureEpoch
            }
            activeVoiceEpoch = captureEpoch

            val result = frameSource.start(
                onFrame = { samples -> handleCapturedFrame(turnId, captureEpoch, samples) },
                onFailure = { reasonBn -> handleRuntimeFailure(turnId, captureEpoch, reasonBn) },
            )

            return when (result) {
                is AudioStartResult.Started -> {
                    recording = true
                    activeTurnId = turnId
                    firstFrameRecorded = false
                    lastVoiceLevelPublishedMs = -1L
                    _isRunning.value = true
                    _effectsStatus.value = result.effectsStatus
                    journeyLog.record(
                        JourneyEntry(
                            monotonicMs = startMs,
                            turnId = turnId,
                            kind = "AUDIO_STARTED",
                            detail = "aec=${result.effectsStatus.aecStatus} ns=${result.effectsStatus.nsStatus} agc=${result.effectsStatus.agcStatus}",
                        ),
                    )
                    true
                }

                is AudioStartResult.Failed -> {
                    recording = false
                    activeTurnId = null
                    sessionEpoch++
                    activeVoiceEpoch = -1L
                    synchronized(ringLock) {
                        ringActiveEpoch = -1L
                    }
                    _isRunning.value = false
                    _effectsStatus.value = AudioEffectsStatus()
                    journeyLog.record(
                        JourneyEntry(
                            monotonicMs = startMs,
                            turnId = turnId,
                            kind = "AUDIO_START_FAILED",
                            detail = "reason=${result.detail}",
                        ),
                    )
                    eventBus.publish(JarvisEvent.AudioFailed(result.reasonBn), turnId = turnId)
                    false
                }
            }
        }
    }

    fun stopRecording(reason: String = "stopped") {
        val stoppedTurnId: String?
        val stopMs = monotonicClockMs()
        synchronized(stateLock) {
            if (!recording) {
                return
            }
            recording = false
            stoppedTurnId = activeTurnId
            activeTurnId = null
            firstFrameRecorded = false
            lastVoiceLevelPublishedMs = -1L
            sessionEpoch++
            activeVoiceEpoch = -1L
            _isRunning.value = false
            _effectsStatus.value = AudioEffectsStatus()
        }

        synchronized(ringLock) {
            ringActiveEpoch = -1L
        }
        frameSource.stop()
        synchronized(ringLock) {
            ringBuffer.clear()
        }
        _highRateVoiceLevel.value = 0f
        synchronized(voiceLevelLock) {
            eventBus.publish(JarvisEvent.VoiceLevelChanged(0f), turnId = stoppedTurnId)
        }
        journeyLog.record(
            JourneyEntry(
                monotonicMs = stopMs,
                turnId = stoppedTurnId,
                kind = "AUDIO_STOPPED",
                detail = "reason=$reason",
            ),
        )
    }

    fun stopForExternalTakeover(reasonBn: String) {
        val stoppedTurnId: String?
        val stopMs = monotonicClockMs()
        synchronized(stateLock) {
            if (!recording) {
                return
            }
            recording = false
            stoppedTurnId = activeTurnId
            activeTurnId = null
            firstFrameRecorded = false
            lastVoiceLevelPublishedMs = -1L
            sessionEpoch++
            activeVoiceEpoch = -1L
            if (stoppedTurnId != null) {
                rememberCancelledTurnLocked(stoppedTurnId)
            }
            _isRunning.value = false
            _effectsStatus.value = AudioEffectsStatus()
        }

        synchronized(ringLock) {
            ringActiveEpoch = -1L
        }
        frameSource.stop()
        synchronized(ringLock) {
            ringBuffer.clear()
        }
        synchronized(voiceLevelLock) {
            eventBus.publish(JarvisEvent.VoiceLevelChanged(0f), turnId = stoppedTurnId)
        }
        journeyLog.record(
            JourneyEntry(
                monotonicMs = stopMs,
                turnId = stoppedTurnId,
                kind = "AUDIO_TAKEOVER_STOPPED",
                detail = "reason=external_takeover",
            ),
        )
        eventBus.publish(JarvisEvent.AudioFailed(reasonBn), turnId = stoppedTurnId)
    }

    fun registerConsumer(
        withPreRoll: Boolean,
        onFrame: (AudioFrame) -> Unit,
    ): AudioConsumerHandle {
        val entry = ConsumerEntry(onFrame)
        var shouldSchedule = false
        var preRollDropped = 0L
        val nowMs = monotonicClockMs()
        val currentTurn: String? = synchronized(stateLock) { activeTurnId }

        synchronized(ringLock) {
            if (withPreRoll) {
                val preRoll = ringBuffer.snapshotRecentFrames(preRollFrames)
                for (frame in preRoll) {
                    val (schedule, dropped) = enqueueToConsumer(entry, frame)
                    if (schedule) {
                        shouldSchedule = true
                    }
                    if (dropped) {
                        preRollDropped++
                    }
                }
            }
            consumers.add(entry)
        }

        if (preRollDropped > 0L) {
            val total = totalDroppedFrames.addAndGet(preRollDropped)
            _droppedFrameCount.value = total
            journeyLog.record(
                JourneyEntry(
                    monotonicMs = nowMs,
                    turnId = currentTurn,
                    kind = "AUDIO_FRAME_DROPPED",
                    detail = "preroll_dropped=$preRollDropped total=$total",
                ),
            )
        }

        if (shouldSchedule) {
            scheduleConsumerDrain(entry)
        }
        return object : AudioConsumerHandle {
            override fun droppedFrames(): Long = entry.droppedFrames()

            override fun close() {
                synchronized(ringLock) {
                    consumers.remove(entry)
                }
                entry.close()
            }
        }
    }

    private fun handleCapturedFrame(
        turnId: String,
        expectedEpoch: Long,
        samples: ShortArray,
    ) {
        if (samples.size != AudioRecorderConfig.SAMPLES_PER_FRAME) return
        val nowMs = monotonicClockMs()
        val isFirstFrame: Boolean
        val shouldPublishVoiceLevel: Boolean
        synchronized(stateLock) {
            if (!recording || activeTurnId != turnId || sessionEpoch != expectedEpoch) {
                return
            }
            if (!firstFrameRecorded) {
                firstFrameRecorded = true
                isFirstFrame = true
            } else {
                isFirstFrame = false
            }
            if (lastVoiceLevelPublishedMs < 0L ||
                (nowMs - lastVoiceLevelPublishedMs) >= AudioRecorderConfig.VOICE_LEVEL_MIN_INTERVAL_MS
            ) {
                lastVoiceLevelPublishedMs = nowMs
                shouldPublishVoiceLevel = true
            } else {
                shouldPublishVoiceLevel = false
            }
        }

        beforeRingWriteHookForTest?.invoke()

        val toSchedule = mutableListOf<ConsumerEntry>()
        var droppedOnFrame = 0L
        synchronized(ringLock) {
            if (ringActiveEpoch != expectedEpoch) {
                return
            }
            val stored = ringBuffer.writeFrame(samples, nowMs)
            val iter = consumers.iterator()
            while (iter.hasNext()) {
                val consumer = iter.next()
                val copy = AudioFrame(
                    sequence = stored.sequence,
                    samples = stored.samples.copyOf(),
                    monotonicMs = stored.monotonicMs,
                )
                val (schedule, dropped) = enqueueToConsumer(consumer, copy)
                if (dropped) {
                    droppedOnFrame++
                }
                if (schedule) {
                    toSchedule += consumer
                }
            }
        }

        if (isFirstFrame) {
            journeyLog.record(
                JourneyEntry(
                    monotonicMs = nowMs,
                    turnId = turnId,
                    kind = "AUDIO_FIRST_FRAME",
                    detail = "samples=${samples.size}",
                ),
            )
        }

        for (consumer in toSchedule) {
            scheduleConsumerDrain(consumer)
        }

        if (droppedOnFrame > 0L) {
            val total = totalDroppedFrames.addAndGet(droppedOnFrame)
            _droppedFrameCount.value = total
            journeyLog.record(
                JourneyEntry(
                    monotonicMs = nowMs,
                    turnId = turnId,
                    kind = "AUDIO_FRAME_DROPPED",
                    detail = "dropped=$droppedOnFrame total=$total",
                ),
            )
        }

        val frameLevel = normalizeVoiceLevel(computeRmsNormalized(samples))
        if (activeVoiceEpoch == expectedEpoch) {
            _highRateVoiceLevel.value = frameLevel
        }

        if (shouldPublishVoiceLevel) {
            synchronized(voiceLevelLock) {
                if (activeVoiceEpoch == expectedEpoch) {
                    eventBus.publish(JarvisEvent.VoiceLevelChanged(frameLevel), turnId = turnId)
                }
            }
        }
    }

    private fun handleRuntimeFailure(
        turnId: String,
        expectedEpoch: Long,
        reasonBn: String,
    ) {
        val nowMs = monotonicClockMs()
        synchronized(stateLock) {
            if (!recording || activeTurnId != turnId || sessionEpoch != expectedEpoch) {
                return
            }
            recording = false
            activeTurnId = null
            firstFrameRecorded = false
            lastVoiceLevelPublishedMs = -1L
            sessionEpoch++
            activeVoiceEpoch = -1L
            _isRunning.value = false
            _effectsStatus.value = AudioEffectsStatus()
        }

        synchronized(ringLock) {
            ringActiveEpoch = -1L
        }
        frameSource.stop()
        synchronized(ringLock) {
            ringBuffer.clear()
        }
        _highRateVoiceLevel.value = 0f
        synchronized(voiceLevelLock) {
            eventBus.publish(JarvisEvent.VoiceLevelChanged(0f), turnId = turnId)
        }
        journeyLog.record(
            JourneyEntry(
                monotonicMs = nowMs,
                turnId = turnId,
                kind = "AUDIO_RUNTIME_FAILED",
                detail = "runtime_error",
            ),
        )
        eventBus.publish(JarvisEvent.AudioFailed(reasonBn), turnId = turnId)
    }

    private fun enqueueToConsumer(
        consumer: ConsumerEntry,
        frame: AudioFrame,
    ): Pair<Boolean, Boolean> {
        synchronized(consumer.queueLock) {
            if (!consumer.active) {
                return false to false
            }
            var dropped = false
            if (consumer.queue.size >= consumerQueueCapacity) {
                consumer.queue.removeFirst()
                consumer.drops.incrementAndGet()
                dropped = true
            }
            consumer.queue.addLast(frame)
            val shouldSchedule = if (!consumer.draining) {
                consumer.draining = true
                true
            } else {
                false
            }
            return shouldSchedule to dropped
        }
    }

    private fun scheduleConsumerDrain(consumer: ConsumerEntry) {
        consumerScope.launch(consumerDispatcher) {
            while (true) {
                val frame = synchronized(consumer.queueLock) {
                    if (!consumer.active || consumer.queue.isEmpty()) {
                        consumer.draining = false
                        return@launch
                    }
                    consumer.queue.removeFirst()
                }
                val stillActive = synchronized(consumer.queueLock) { consumer.active }
                if (!stillActive) {
                    return@launch
                }
                try {
                    consumer.onFrame(frame)
                } catch (_: Throwable) {
                    // Consumer errors must never stop audio capture or other consumers.
                }
            }
        }
    }

    private fun rememberCancelledTurnLocked(turnId: String) {
        if (cancelledTurnIds.size >= MAX_CANCELLED_TURNS) {
            val eldest = cancelledTurnIds.firstOrNull()
            if (eldest != null) {
                cancelledTurnIds.remove(eldest)
            }
        }
        cancelledTurnIds.add(turnId)
    }

    companion object {
        private const val MAX_CANCELLED_TURNS = 256

        /**
         * Map raw mic RMS (normal speech ~0.02-0.10) into the 0..1 envelope
         * range the approved orb preview uses (~0.35-1.0), with a noise gate.
         * Without this the orb beat was ~1% and invisible (audit P0).
         */
        fun normalizeVoiceLevel(rms: Float): Float {
            val gated = (rms - 0.008f).coerceAtLeast(0f)
            return (gated * 7.0f).coerceIn(0f, 1f)
        }

        fun computeRmsNormalized(samples: ShortArray): Float {
            if (samples.isEmpty()) return 0f
            var sumSquares = 0.0
            for (s in samples) {
                val norm = s / 32768.0
                sumSquares += norm * norm
            }
            return sqrt(sumSquares / samples.size).toFloat().coerceIn(0f, 1f)
        }
    }
}
