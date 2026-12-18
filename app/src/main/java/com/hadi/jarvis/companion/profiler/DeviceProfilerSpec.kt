package com.hadi.jarvis.companion.profiler

// README: device measurement and model suggestion
class DeviceProfilerSpec {
    enum class HardwareTier {
        COMPACT,
        BALANCED,
        HIGH_MEMORY,
    }

    fun classifyRamMb(totalRamMb: Long): HardwareTier {
        require(totalRamMb > 0L) { "totalRamMb must be positive" }
        return when {
            totalRamMb < 4_096L -> HardwareTier.COMPACT
            totalRamMb < 8_192L -> HardwareTier.BALANCED
            else -> HardwareTier.HIGH_MEMORY
        }
    }
}
