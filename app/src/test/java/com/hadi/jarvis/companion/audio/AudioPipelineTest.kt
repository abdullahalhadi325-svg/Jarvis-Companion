package com.hadi.jarvis.companion.audio

import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.CancelReason
import com.hadi.jarvis.companion.core.JarvisEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioPipelineTest {

    private class FakeFrameSource(
        var permissionGranted: Boolean = true,
        var failResult: AudioStartResult.Failed? = null,
        var effectsStatus: AudioEffectsStatus = AudioEffectsStatus(
            aecStatus = EffectStatus.ON,
            nsStatus = EffectStatus.UNAVAILABLE,
        ),
    ) : AudioFrameSource {
        var startCalls = 0
        var stopCalls = 0
        private var frameSink: ((ShortArray) -> Unit)? = null
        private var failureSink: ((String) -> Unit)? = null

        override fun hasRecordPermission(): Boolean = permissionGranted

        override fun start(
            onFrame: (ShortArray) -> Unit,
            onFailure: (String) -> Unit,
        ): AudioStartResult {
            startCalls++
            if (!permissionGranted) {
                return AudioStartResult.Failed(
                    reasonBn = AndroidAudioFrameSource.REASON_NO_PERMISSION_BN,
                    detail = "permission_denied",
                )
            }
            failResult?.let { return it }
            frameSink = onFrame
            failureSink = onFailure
            return AudioStartResult.Started(effectsStatus)
        }

        override fun stop() {
            stopCalls++
            frameSink = null
            failureSink = null
        }

        fun emitFrame(value: Short) {
            val samples = ShortArray(AudioRecorderConfig.SAMPLES_PER_FRAME) { value }
            frameSink?.invoke(samples)
        }

        fun emitFrame(samples: ShortArray) {
            frameSink?.invoke(samples)
        }

        fun emitFailure(reasonBn: String) {
            failureSink?.invoke(reasonBn)
        }
    }

    @Test
    fun `ring buffer wraps correctly and pre-roll joins live stream with zero gap or duplicate`() = runTest {
        var nowMs = 1_000L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { nowMs }, journey)
        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { nowMs },
        )

        assertTrue(pipeline.startRecording("t1"))

        // Emit 120 frames (> 100 frame 2s ring buffer) so the ring buffer wraps cleanly.
        for (i in 0 until 120) {
            nowMs += 20L
            source.emitFrame(i.toShort())
        }

        val received = mutableListOf<AudioFrame>()
        val handle = pipeline.registerConsumer(withPreRoll = true) { received += it }
        runCurrent()

        // Emit 10 more live frames after registration (120..129).
        for (i in 120 until 130) {
            nowMs += 20L
            source.emitFrame(i.toShort())
        }
        runCurrent()

        // Pre-roll is 25 frames (95..119) + 10 live frames (120..129) = 35 frames cleanly in sequence.
        assertEquals(35, received.size)
        val observedMarkers = received.map { it.samples[0].toInt() }
        assertEquals((95 until 130).toList(), observedMarkers)
        assertEquals((95L until 130L).toList(), received.map { it.sequence })
        handle.close()
        pipeline.stopRecording()
    }

    @Test
    fun `stop zeroes ring buffer so old audio never leaks into next turn`() = runTest {
        var nowMs = 500L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { nowMs }, journey)
        val source = FakeFrameSource()
        val ringBuffer = PcmRingBuffer()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { nowMs },
            ringBuffer = ringBuffer,
        )

        assertTrue(pipeline.startRecording("t1"))
        repeat(30) { idx ->
            nowMs += 20L
            source.emitFrame((idx + 1000).toShort())
        }
        pipeline.stopRecording()

        assertEquals(0, ringBuffer.currentFrameCount())
        val expectedZero = ShortArray(AudioRecorderConfig.SAMPLES_PER_FRAME) { 0 }
        for (slot in 0 until AudioRecorderConfig.RING_BUFFER_FRAMES) {
            assertArrayEquals(expectedZero, ringBuffer.inspectRawSlotForTest(slot))
        }

        // Start a second turn and ensure pre-roll sees only new turn frames
        assertTrue(pipeline.startRecording("t2"))
        repeat(5) { idx ->
            nowMs += 20L
            source.emitFrame((idx + 1).toShort())
        }
        val received = mutableListOf<AudioFrame>()
        val handle = pipeline.registerConsumer(withPreRoll = true) { received += it }
        runCurrent()
        assertEquals(listOf(1, 2, 3, 4, 5), received.map { it.samples[0].toInt() })
        handle.close()
        pipeline.stopRecording()
    }

    @Test
    fun `fan-out gives each consumer independent copy so mutations do not bleed across consumers`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L }, journey)
        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )

        val frames1 = mutableListOf<AudioFrame>()
        val frames2 = mutableListOf<AudioFrame>()
        val h1 = pipeline.registerConsumer(withPreRoll = false) { frame ->
            frame.samples[0] = 9999
            frames1 += frame
        }
        val h2 = pipeline.registerConsumer(withPreRoll = false) { frame ->
            frames2 += frame
        }

        assertTrue(pipeline.startRecording("t1"))
        source.emitFrame(42)
        runCurrent()

        assertEquals(1, frames1.size)
        assertEquals(1, frames2.size)
        assertEquals(9999.toShort(), frames1[0].samples[0])
        assertEquals(42.toShort(), frames2[0].samples[0])
        h1.close()
        h2.close()
        pipeline.stopRecording()
    }

    @Test
    fun `slow consumer drops from its own 50-frame queue without blocking fast consumer`() = runTest {
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, Dispatchers.Default, { 100L }, journey)
        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = Dispatchers.Default,
            monotonicClockMs = { 100L },
        )

        val blockSlow = CountDownLatch(1)
        val slowEntered = CountDownLatch(1)
        val fastFrame0 = CountDownLatch(1)
        val fastBatch1 = CountDownLatch(36)
        val fastBatch2 = CountDownLatch(71)
        val fastFrames = mutableListOf<AudioFrame>()

        val slowHandle = pipeline.registerConsumer(withPreRoll = false) {
            slowEntered.countDown()
            blockSlow.await(3, TimeUnit.SECONDS)
        }
        val fastHandle = pipeline.registerConsumer(withPreRoll = false) { frame ->
            synchronized(fastFrames) {
                fastFrames += frame
            }
            fastFrame0.countDown()
            fastBatch1.countDown()
            fastBatch2.countDown()
        }

        assertTrue(pipeline.startRecording("t1"))
        source.emitFrame(0)
        assertTrue(slowEntered.await(2, TimeUnit.SECONDS))
        assertTrue(fastFrame0.await(2, TimeUnit.SECONDS))

        // Emit frames 1..35 (under 50-frame cap) and ensure fast consumer drains them while slow is blocked.
        for (i in 1..35) {
            source.emitFrame(i.toShort())
        }
        assertTrue(fastBatch1.await(2, TimeUnit.SECONDS))

        // Emit frames 36..70 (another 35 frames -> total 70 queued for blocked slow consumer, cap=50).
        for (i in 36..70) {
            source.emitFrame(i.toShort())
        }
        assertTrue(fastBatch2.await(2, TimeUnit.SECONDS))
        blockSlow.countDown()

        assertEquals(71, fastFrames.size)
        assertEquals(0L, fastHandle.droppedFrames())
        assertTrue(slowHandle.droppedFrames() >= 20L)
        assertTrue(pipeline.droppedFrameCount.value >= 20L)
        assertTrue(journey.snapshot().any { it.kind == "AUDIO_FRAME_DROPPED" })

        slowHandle.close()
        fastHandle.close()
        pipeline.stopRecording()
    }

    @Test
    fun `double start fails honestly with AudioFailed and does not open second recorder`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L }, journey)
        val published = mutableListOf<BusEnvelope>()
        bus.subscribe { published += it }

        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )

        assertTrue(pipeline.startRecording("t1"))
        assertTrue(pipeline.isRunning.value)
        assertFalse(pipeline.startRecording("t2"))
        runCurrent()

        assertEquals(1, source.startCalls)
        assertTrue(pipeline.isRunning.value)
        assertTrue(
            published.any {
                it.turnId == "t2" &&
                    it.event is JarvisEvent.AudioFailed &&
                    it.event.reasonBn == AndroidAudioFrameSource.REASON_ALREADY_RUNNING_BN
            },
        )
        pipeline.stopRecording()
    }

    @Test
    fun `permission missing and mic busy fail honestly with AudioFailed`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L }, journey)
        val published = mutableListOf<BusEnvelope>()
        bus.subscribe { published += it }

        // Permission missing
        val permSource = FakeFrameSource(permissionGranted = false)
        val permPipeline = AudioPipeline(
            eventBus = bus,
            frameSource = permSource,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )
        assertFalse(permPipeline.startRecording("t-perm"))
        runCurrent()
        assertFalse(permPipeline.isRunning.value)
        assertTrue(
            published.any {
                it.turnId == "t-perm" &&
                    it.event == JarvisEvent.AudioFailed(AndroidAudioFrameSource.REASON_NO_PERMISSION_BN)
            },
        )

        // Mic busy (e.g. phone call)
        val busySource = FakeFrameSource(
            permissionGranted = true,
            failResult = AudioStartResult.Failed(
                reasonBn = AndroidAudioFrameSource.REASON_MIC_BUSY_BN,
                detail = "mic_busy",
            ),
        )
        val busyPipeline = AudioPipeline(
            eventBus = bus,
            frameSource = busySource,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )
        assertFalse(busyPipeline.startRecording("t-busy"))
        runCurrent()
        assertFalse(busyPipeline.isRunning.value)
        assertTrue(
            published.any {
                it.turnId == "t-busy" &&
                    it.event == JarvisEvent.AudioFailed(AndroidAudioFrameSource.REASON_MIC_BUSY_BN)
            },
        )
    }

    @Test
    fun `voice level is normalized in 0 to 1, rate limited to 20 per sec, and emits single 0 on stop`() = runTest {
        var nowMs = 1_000L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { nowMs }, journey)
        val levels = mutableListOf<Float>()
        bus.subscribe { env ->
            if (env.event is JarvisEvent.VoiceLevelChanged) {
                levels += env.event.level
            }
        }

        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { nowMs },
        )

        assertTrue(pipeline.startRecording("t1"))
        // Emit 10 frames every 20 ms over 200 ms -> at most 5 level events (0, 60, 120, 180)
        repeat(10) {
            source.emitFrame(Short.MAX_VALUE)
            nowMs += 20L
        }
        runCurrent()

        assertTrue(levels.size in 3..5)
        assertTrue(levels.all { it in 0f..1f })
        assertTrue(levels.all { it > 0.9f })

        pipeline.stopRecording()
        runCurrent()
        assertEquals(0f, levels.last(), 0.0001f)
        assertEquals(1, levels.count { it == 0f })
    }

    @Test
    fun `repeated start stop cycles and bus cancellation rules stay clean`() = runTest {
        var nowMs = 100L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { nowMs }, journey)
        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { nowMs },
        )
        val sub = pipeline.attachToBus()

        // 55 start/stop cycles cleanly reset state
        repeat(55) { i ->
            val turnId = "cycle-$i"
            bus.publish(JarvisEvent.TalkTriggered, turnId)
            runCurrent()
            assertTrue(pipeline.isRunning.value)
            nowMs += 20L
            source.emitFrame(500)
            bus.publish(JarvisEvent.StopTriggered, turnId)
            runCurrent()
            assertFalse(pipeline.isRunning.value)
        }
        assertEquals(55, source.startCalls)
        assertEquals(55, source.stopCalls)

        // TalkTriggered arriving after TurnCancelled for the same turnId must NOT start mic
        bus.publish(JarvisEvent.TurnCancelled(CancelReason.STOP), "cancelled-turn")
        runCurrent()
        bus.publish(JarvisEvent.TalkTriggered, "cancelled-turn")
        runCurrent()
        assertFalse(pipeline.isRunning.value)
        assertEquals(55, source.startCalls)

        // TranscriptReady stops recording for active turn
        bus.publish(JarvisEvent.TalkTriggered, "live-turn")
        runCurrent()
        assertTrue(pipeline.isRunning.value)
        bus.publish(JarvisEvent.TranscriptReady("torch on"), "live-turn")
        runCurrent()
        assertFalse(pipeline.isRunning.value)

        sub.close()
    }

    @Test
    fun `pre-roll overflow drops count toward droppedFrameCount and journey log`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L }, journey)
        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
            consumerQueueCapacity = 10,
            preRollFrames = 25,
        )

        assertTrue(pipeline.startRecording("t-preroll"))
        repeat(25) { idx ->
            source.emitFrame(idx.toShort())
        }

        val received = mutableListOf<AudioFrame>()
        val handle = pipeline.registerConsumer(withPreRoll = true) { received += it }
        runCurrent()

        assertEquals(10, received.size)
        assertEquals(15L, handle.droppedFrames())
        assertEquals(15L, pipeline.droppedFrameCount.value)
        assertTrue(journey.snapshot().any { it.kind == "AUDIO_FRAME_DROPPED" && it.detail.contains("preroll_dropped=15") })
        handle.close()
        pipeline.stopRecording()
    }

    @Test
    fun `in-flight frame paused before write never leaks into ring buffer consumers or voice level after stopRecording`() = runTest {
        var nowMs = 1_000L
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, Dispatchers.Default, { nowMs }, journey)
        val voiceLevels = mutableListOf<Float>()
        val expectedSyncEvent = CountDownLatch(1)
        val busSub = bus.subscribe { env ->
            when (env.event) {
                is JarvisEvent.VoiceLevelChanged -> {
                    synchronized(voiceLevels) {
                        voiceLevels += env.event.level
                    }
                }
                is JarvisEvent.CaptionChanged -> {
                    if (env.event.textBn == "sync") {
                        expectedSyncEvent.countDown()
                    }
                }
                else -> Unit
            }
        }

        val source = FakeFrameSource()
        val ringBuffer = PcmRingBuffer()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = Dispatchers.Default,
            monotonicClockMs = { nowMs },
            ringBuffer = ringBuffer,
        )

        val consumerFrames = mutableListOf<AudioFrame>()
        val handle = pipeline.registerConsumer(withPreRoll = false) { frame ->
            synchronized(consumerFrames) { consumerFrames += frame }
        }

        val hookReached = CountDownLatch(1)
        val allowFrameProceed = CountDownLatch(1)
        pipeline.beforeRingWriteHookForTest = {
            hookReached.countDown()
            allowFrameProceed.await(3, TimeUnit.SECONDS)
        }

        assertTrue(pipeline.startRecording("t-leak"))
        val frameThread = Thread {
            source.emitFrame(Short.MAX_VALUE)
        }.apply { start() }

        assertTrue(hookReached.await(2, TimeUnit.SECONDS))

        // Stop recording and zero buffer BEFORE the paused frame resumes
        pipeline.stopRecording("stop_during_inflight_frame")
        allowFrameProceed.countDown()
        frameThread.join(3_000L)

        // Publish a trailing marker on the same busSub to flush prior per-subscriber FIFO deliveries
        bus.publish(JarvisEvent.CaptionChanged("sync"), null)
        assertTrue(expectedSyncEvent.await(2, TimeUnit.SECONDS))

        assertEquals(0, ringBuffer.currentFrameCount())
        val expectedZero = ShortArray(AudioRecorderConfig.SAMPLES_PER_FRAME) { 0 }
        for (slot in 0 until AudioRecorderConfig.RING_BUFFER_FRAMES) {
            assertArrayEquals(expectedZero, ringBuffer.inspectRawSlotForTest(slot))
        }
        assertEquals(0, consumerFrames.size)
        synchronized(voiceLevels) {
            assertEquals(listOf(0f), voiceLevels)
        }
        handle.close()
        busSub.close()
    }

    @Test
    fun `effects status starts UNKNOWN updates on start and resets to UNKNOWN on stop`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L }, journey)
        val source = FakeFrameSource(
            effectsStatus = AudioEffectsStatus(
                aecStatus = EffectStatus.ON,
                nsStatus = EffectStatus.OFF,
                agcStatus = EffectStatus.UNAVAILABLE,
            ),
        )
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )

        assertEquals(
            AudioEffectsStatus(EffectStatus.UNKNOWN, EffectStatus.UNKNOWN, EffectStatus.UNKNOWN),
            pipeline.effectsStatus.value,
        )

        assertTrue(pipeline.startRecording("t-fx"))
        assertEquals(
            AudioEffectsStatus(EffectStatus.ON, EffectStatus.OFF, EffectStatus.UNAVAILABLE),
            pipeline.effectsStatus.value,
        )

        pipeline.stopRecording()
        assertEquals(
            AudioEffectsStatus(EffectStatus.UNKNOWN, EffectStatus.UNKNOWN, EffectStatus.UNKNOWN),
            pipeline.effectsStatus.value,
        )
    }

    @Test
    fun `bus TalkTriggered replaces different turn cleanly while duplicate same turn fails with AudioFailed`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val journey = InMemoryJourneyLog()
        val bus = JarvisEventBus(backgroundScope, dispatcher, { 100L }, journey)
        val published = mutableListOf<BusEnvelope>()
        bus.subscribe { published += it }
        val source = FakeFrameSource()
        val pipeline = AudioPipeline(
            eventBus = bus,
            frameSource = source,
            journeyLog = journey,
            consumerScope = backgroundScope,
            consumerDispatcher = dispatcher,
            monotonicClockMs = { 100L },
        )
        val sub = pipeline.attachToBus()

        // Same-turn duplicate TalkTriggered fails honestly
        bus.publish(JarvisEvent.TalkTriggered, "t1")
        runCurrent()
        bus.publish(JarvisEvent.TalkTriggered, "t1")
        runCurrent()
        assertTrue(
            published.any {
                it.turnId == "t1" &&
                    it.event == JarvisEvent.AudioFailed(AndroidAudioFrameSource.REASON_ALREADY_RUNNING_BN)
            },
        )
        assertEquals(1, source.startCalls)

        // Different-turn TalkTriggered stops t1 cleanly and starts t2
        bus.publish(JarvisEvent.TalkTriggered, "t2")
        runCurrent()
        assertTrue(pipeline.isRunning.value)
        assertEquals(2, source.startCalls)
        assertEquals(1, source.stopCalls)
        assertFalse(published.any { it.turnId == "t2" && it.event is JarvisEvent.AudioFailed })

        // External takeover stops cleanly and emits AudioFailed + single 0f
        pipeline.stopForExternalTakeover("অন্য ফিচার মাইক্রোফোন নিয়েছে।")
        runCurrent()
        assertFalse(pipeline.isRunning.value)
        assertTrue(
            published.any {
                it.turnId == "t2" && it.event == JarvisEvent.AudioFailed("অন্য ফিচার মাইক্রোফোন নিয়েছে।")
            },
        )
        assertEquals(0f, (published.last { it.event is JarvisEvent.VoiceLevelChanged }.event as JarvisEvent.VoiceLevelChanged).level)

        sub.close()
    }

    @Test
    fun `CaptureSessionHandle defers release on join timeout and cannot be revived by new session`() {
        var releasedSession1 = 0
        val session1 = CaptureSessionHandle { releasedSession1++ }

        assertTrue(session1.isRunning())
        // Simulate join timeout (stopAndJoin returns false -> thread still blocked in read())
        session1.stopAndAwaitJoin { false }
        assertFalse(session1.isRunning())
        assertEquals(0, releasedSession1)

        // Starting a new session has its own independent running token and never revives session1
        var releasedSession2 = 0
        val session2 = CaptureSessionHandle { releasedSession2++ }
        assertTrue(session2.isRunning())
        assertFalse(session1.isRunning())

        // When hung thread eventually exits, session1 releases resources exactly once
        session1.onCaptureThreadExited()
        session1.onCaptureThreadExited()
        assertEquals(1, releasedSession1)
        assertEquals(0, releasedSession2)

        // Clean join releases immediately on stop
        session2.stopAndAwaitJoin { true }
        session2.onCaptureThreadExited()
        assertEquals(1, releasedSession2)
    }
}
