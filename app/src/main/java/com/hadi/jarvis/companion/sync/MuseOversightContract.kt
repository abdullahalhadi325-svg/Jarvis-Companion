package com.hadi.jarvis.companion.sync

import com.hadi.jarvis.companion.core.BrainTier

// README: Muse oversight reports/commands
class MuseOversightContract {
    fun sourceTier(): BrainTier = BrainTier.MUSE_OVERSIGHT

    fun isCommandAcceptable(commandName: String): Boolean = commandName.trim().isNotEmpty()
}
