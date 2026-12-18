package com.hadi.jarvis.companion.audio

data class AudioFrame(
    val sequence: Long,
    val samples: ShortArray,
    val monotonicMs: Long,
)

/**
 * RAM-only circular buffer storing up to [capacityFrames] PCM16 frames.
 * Zeroes all slots on [clear] so previous-turn audio can never leak.
 */
class PcmRingBuffer(
    private val capacityFrames: Int = AudioRecorderConfig.RING_BUFFER_FRAMES,
    private val frameSizeSamples: Int = AudioRecorderConfig.SAMPLES_PER_FRAME,
) {
    init {
        require(capacityFrames > 0) { "capacityFrames must be positive" }
        require(frameSizeSamples > 0) { "frameSizeSamples must be positive" }
    }

    private val sampleSlots = Array(capacityFrames) { ShortArray(frameSizeSamples) }
    private val seqSlots = LongArray(capacityFrames)
    private val timeSlots = LongArray(capacityFrames)

    private var writeIndex = 0
    private var frameCount = 0
    private var nextSequence = 0L

    fun writeFrame(samples: ShortArray, monotonicMs: Long): AudioFrame {
        require(samples.size == frameSizeSamples) {
            "Expected $frameSizeSamples samples, got ${samples.size}"
        }
        val seq = nextSequence++
        val slot = sampleSlots[writeIndex]
        samples.copyInto(slot)
        seqSlots[writeIndex] = seq
        timeSlots[writeIndex] = monotonicMs

        writeIndex = (writeIndex + 1) % capacityFrames
        if (frameCount < capacityFrames) {
            frameCount++
        }
        return AudioFrame(
            sequence = seq,
            samples = samples.copyOf(),
            monotonicMs = monotonicMs,
        )
    }

    fun snapshotRecentFrames(maxFrames: Int): List<AudioFrame> {
        if (frameCount == 0 || maxFrames <= 0) return emptyList()
        val takeCount = minOf(frameCount, maxFrames)
        val oldestIndex = (writeIndex - takeCount + capacityFrames) % capacityFrames
        val result = ArrayList<AudioFrame>(takeCount)
        for (i in 0 until takeCount) {
            val idx = (oldestIndex + i) % capacityFrames
            result += AudioFrame(
                sequence = seqSlots[idx],
                samples = sampleSlots[idx].copyOf(),
                monotonicMs = timeSlots[idx],
            )
        }
        return result
    }

    fun clear() {
        for (slot in sampleSlots) {
            slot.fill(0)
        }
        seqSlots.fill(0L)
        timeSlots.fill(0L)
        writeIndex = 0
        frameCount = 0
        nextSequence = 0L
    }

    fun currentFrameCount(): Int = frameCount

    internal fun inspectRawSlotForTest(slotIndex: Int): ShortArray = sampleSlots[slotIndex].copyOf()
}
