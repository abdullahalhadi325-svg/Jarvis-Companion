package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.FenceLevel

object FrozenToolSpec {
    const val TOOL_TELL_TIME = "tell_time"
    const val TOOL_TELL_DATE = "tell_date"
    const val TOOL_TORCH_ON = "torch_on"
    const val TOOL_TORCH_OFF = "torch_off"
    const val TOOL_VOLUME_UP = "volume_up"
    const val TOOL_VOLUME_DOWN = "volume_down"
    const val TOOL_VOLUME_MUTE = "volume_mute"
    const val TOOL_OPEN_APP = "open_app"
    const val TOOL_TELL_BATTERY = "tell_battery"

    val FROZEN_TOOL_NAMES: Set<String> = linkedSetOf(
        TOOL_TELL_TIME,
        TOOL_TELL_DATE,
        TOOL_TORCH_ON,
        TOOL_TORCH_OFF,
        TOOL_VOLUME_UP,
        TOOL_VOLUME_DOWN,
        TOOL_VOLUME_MUTE,
        TOOL_OPEN_APP,
        TOOL_TELL_BATTERY,
    )

    val FROZEN_APP_KEYS: Set<String> = linkedSetOf(
        "facebook",
        "whatsapp",
        "messenger",
        "youtube",
        "camera",
        "gallery",
    )
}

enum class ParamSpec {
    NO_PARAMS,
    SINGLE_APP_KEY,
}

enum class LockBehavior {
    EXECUTE_WHEN_LOCKED,
    REFUSE_WHEN_LOCKED,
    HOLD_WHEN_LOCKED,
}

enum class CapabilityStatus {
    CAN_DO,
    OPENS_PANEL,
    CANNOT_DO,
}

data class ToolCapability(
    val tool: String,
    val fence: FenceLevel,
    val status: CapabilityStatus,
    val reasonBn: String,
    val appCapabilities: Map<String, CapabilityStatus> = emptyMap(),
)

sealed class ToolExecutionOutcome {
    data class Verified(val proofBn: String) : ToolExecutionOutcome()
    data class Unverified(val proofBn: String) : ToolExecutionOutcome()
    data class Failed(val reasonBn: String) : ToolExecutionOutcome()
    data class Refused(val reasonBn: String) : ToolExecutionOutcome()
}

interface ToolExecutionContext {
    fun markIrreversibleStepDispatched()
}

fun interface ToolHandler {
    suspend fun execute(
        params: Map<String, String>,
        context: ToolExecutionContext,
    ): ToolExecutionOutcome
}

data class ToolDefinition(
    val name: String,
    val fence: FenceLevel,
    val paramSpec: ParamSpec = ParamSpec.NO_PARAMS,
    val lockBehavior: LockBehavior = LockBehavior.EXECUTE_WHEN_LOCKED,
    val confirmationSummaryProvider: (Map<String, String>) -> String = { "কাজটি ($name) চালানোর অনুমতি দিন।" },
    val handler: ToolHandler,
)

class ToolRegistry(
    definitions: List<ToolDefinition>,
) {
    private val definitionsByName: Map<String, ToolDefinition> =
        definitions.associateBy { it.name }

    fun find(toolName: String): ToolDefinition? = definitionsByName[toolName]

    fun allDefinitions(): List<ToolDefinition> = definitionsByName.values.toList()
}
