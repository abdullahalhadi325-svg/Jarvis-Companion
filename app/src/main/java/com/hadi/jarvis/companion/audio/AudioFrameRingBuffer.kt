package com.hadi.jarvis.companion.audio

/**
 * In-memory circular buffer storing up to [capacityFrames] PCM16 frames (default 2s @ 20ms/frame = 100 frames).
 * Never persists to disk; zeroes all stored sample arrays on [zeroAndClear].
 */
class AudioFrameRingBuffer(
    private val capacityFrames: Int = DEFAULT_CAPACITY_FRAMES,
    private val samplesPerFrame: Int = DEFAULT_SAMPLES_PER_FRAME,
) {

    init {
        require(capacityFrames > 0) { "capacityFrames must be positive" }
        require(samplesPerFrame > 0) { "samplesPerFrame must be positive" }
    }

    private val slots: Array<ShortArray> = Array(capacityFrames) { ShortArray(samplesPerFrame) }
    private val seqs = LongArray(capacityFrames)
    private val timestamps = LongArray(capacityFrames)

    private var writeIndex = 0
    private var size = 0
    private var nextSequence = 0L

    fun push(samples: ShortArray, monotonicMs: Long): Long {
        require(samples.size == samplesPerFrame) {
            "Expected $samplesPerFrame samples, got ${samples.size}"
        }
        nextSequence += 1L
        val seq = nextSequence
        System.arraycopy(samples, 0, slots[writeIndex], 0, samplesPerFrame)
        seqs[writeIndex] = seq
        timestamps[writeIndex] = monotonicMs
        writeIndex = (writeIndex + 1) % capacityFrames
        if (size < capacityFrames) {
            size += 1
        }
        return seq
    }

    fun snapshotPreRoll(maxFrames: Int = DEFAULT_PRE_ROLL_FRAMES): List<AudioFrame> {
        if (size == 0 || maxFrames <= 0) return emptyList()
        val takeCount = minOf(size, maxFrames)
        val result = ArrayList<AudioFrame>(takeCount)
        val startOffset = (writeIndex - takeCount + capacityFrames) % capacityFrames
        for (i in 0 until takeCount) {
            val idx = (startOffset + i) % capacityFrames
            result.add(
                AudioFrame(
                    samples = slots[idx].copyOf(),
                    sequence = seqs[idx],
                    monotonicMs = timestamps[idx],
                ),
            )
        }
        return result
    }

    fun currentCount(): Int = size

    fun latestSequence(): Long = nextSequence

    fun zeroAndClear() {
        for (slot in slots) {
            slot.fill(0)
        }
        seqs.fill(0L)
        timestamps.fill(0L)
        writeIndex = 0
        size = 0
    }

    /** Exposed strictly for unit tests verifying backing arrays were zeroed on stop. */
    internal fun maxAbsSampleInBackingSlots(): Int {
        var maxAbs = 0
        for (slot in slots) {
            for (sample in slot) {
                val abs = kotlin.math.abs(sample.toInt())
                if (abs > maxAbs) maxAbs = abs
            }
        }
        return maxAbs
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_COUNT = 1
        const val FRAME_DURATION_MS = 20
        const val DEFAULT_SAMPLES_PER_FRAME = 320
        const val RING_BUFFER_SECONDS = 2
        const val PRE_ROLL_SECONDS = 0.5
        const val DEFAULT_CAPACITY_FRAMES = 100 // 2.0 s / 20 ms
        const val DEFAULT_PRE_ROLL_FRAMES = 25 // 0.5 s / 20 ms
    }
}
