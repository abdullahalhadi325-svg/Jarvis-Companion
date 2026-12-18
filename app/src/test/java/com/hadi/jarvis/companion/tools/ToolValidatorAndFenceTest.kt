package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ToolProposal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolValidatorAndFenceTest {

    private val testRegistry = ToolRegistry(
        listOf(
            ToolDefinition(
                name = FrozenToolSpec.TOOL_TELL_TIME,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
            ) { _, _ -> ToolExecutionOutcome.Verified("ok") },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_OPEN_APP,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.SINGLE_APP_KEY,
            ) { _, _ -> ToolExecutionOutcome.Unverified("dispatched") },
            ToolDefinition(
                name = "fake_confirm_tool",
                fence = FenceLevel.CONFIRM,
                paramSpec = ParamSpec.NO_PARAMS,
            ) { _, _ -> ToolExecutionOutcome.Verified("confirmed") },
            ToolDefinition(
                name = "fake_red_tool",
                fence = FenceLevel.RED,
                paramSpec = ParamSpec.NO_PARAMS,
            ) { _, _ -> ToolExecutionOutcome.Verified("red") },
        ),
    )

    private val validator = ToolValidator(testRegistry)
    private val fenceGate = ToolFenceGate()

    @Test
    fun `rejects unknown tool`() {
        val result = validator.validate(
            proposal = ToolProposal("p1", "send_sms", emptyMap(), "test", ProposalSource.L0),
            alreadyProcessed = false,
        )
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `rejects blank proposal id`() {
        val result = validator.validate(
            proposal = ToolProposal("   ", FrozenToolSpec.TOOL_TELL_TIME, emptyMap(), "test", ProposalSource.L0),
            alreadyProcessed = false,
        )
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `rejects duplicate proposal id`() {
        val result = validator.validate(
            proposal = ToolProposal("p1", FrozenToolSpec.TOOL_TELL_TIME, emptyMap(), "test", ProposalSource.L0),
            alreadyProcessed = true,
        )
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `rejects extra parameters on zero-param tool`() {
        val result = validator.validate(
            proposal = ToolProposal(
                id = "p2",
                tool = FrozenToolSpec.TOOL_TELL_TIME,
                params = mapOf("extra" to "secretValue"),
                reason = "test",
                source = ProposalSource.ONLINE,
            ),
            alreadyProcessed = false,
        )
        assertTrue(result is ValidationResult.Invalid)
        val invalid = result as ValidationResult.Invalid
        assertEquals(mapOf("extra" to ToolParamRedactor.REDACTED_MASK), invalid.redactedParams)
    }

    @Test
    fun `rejects open_app with missing param, extra param, or key outside frozen six`() {
        val missing = validator.validate(
            ToolProposal("p3", FrozenToolSpec.TOOL_OPEN_APP, emptyMap(), "r", ProposalSource.L0),
            alreadyProcessed = false,
        )
        assertTrue(missing is ValidationResult.Invalid)

        val extra = validator.validate(
            ToolProposal(
                "p4",
                FrozenToolSpec.TOOL_OPEN_APP,
                mapOf("app" to "facebook", "token" to "abc123"),
                "r",
                ProposalSource.LOCAL_LLM,
            ),
            alreadyProcessed = false,
        )
        assertTrue(extra is ValidationResult.Invalid)
        assertEquals(
            mapOf("app" to "facebook", "token" to ToolParamRedactor.REDACTED_MASK),
            (extra as ValidationResult.Invalid).redactedParams,
        )

        val outsideKey = validator.validate(
            ToolProposal(
                "p5",
                FrozenToolSpec.TOOL_OPEN_APP,
                mapOf("app" to "chrome"),
                "r",
                ProposalSource.SLM_ROUTER,
            ),
            alreadyProcessed = false,
        )
        assertTrue(outsideKey is ValidationResult.Invalid)
        assertEquals(
            mapOf("app" to ToolParamRedactor.REDACTED_MASK),
            (outsideKey as ValidationResult.Invalid).redactedParams,
        )
    }

    @Test
    fun `param redactor keeps only open_app app in frozen six and masks all else`() {
        val kept = ToolParamRedactor.redact(
            FrozenToolSpec.TOOL_OPEN_APP,
            mapOf("app" to "youtube"),
        )
        assertEquals(mapOf("app" to "youtube"), kept)

        val masked = ToolParamRedactor.redact(
            "send_money",
            mapOf("pin" to "1234", "otp" to "998877", "amount" to "500"),
        )
        assertEquals(
            mapOf("pin" to "***", "otp" to "***", "amount" to "***"),
            masked,
        )
        val safeLog = ToolParamRedactor.formatSafeLogParams("send_money", masked)
        assertFalse(safeLog.contains("1234"))
        assertFalse(safeLog.contains("998877"))
        assertFalse(safeLog.contains("500"))
    }

    @Test
    fun `fence gate evaluates registry fence and never yields success without execution`() {
        val safeDecision = fenceGate.evaluate(testRegistry.find(FrozenToolSpec.TOOL_TELL_TIME)!!)
        assertEquals(FenceDecision.ExecuteDirectly(FenceLevel.SAFE), safeDecision)
        assertFalse(fenceGate.requiresConfirmation(FenceLevel.SAFE))

        val confirmDecision = fenceGate.evaluate(testRegistry.find("fake_confirm_tool")!!)
        assertEquals(FenceDecision.RequireConfirmation(FenceLevel.CONFIRM), confirmDecision)
        assertTrue(fenceGate.requiresConfirmation(FenceLevel.CONFIRM))
        assertFalse(fenceGate.requiresFingerApproval(FenceLevel.CONFIRM))

        val redDecision = fenceGate.evaluate(testRegistry.find("fake_red_tool")!!)
        assertTrue(redDecision is FenceDecision.DenyRedTool)
        assertEquals(FenceLevel.RED, (redDecision as FenceDecision.DenyRedTool).fence)
        assertTrue(fenceGate.requiresConfirmation(FenceLevel.RED))
        assertTrue(fenceGate.requiresFingerApproval(FenceLevel.RED))
    }
}
