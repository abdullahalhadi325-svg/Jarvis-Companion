package com.hadi.jarvis.companion

import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.ProposalOrigin
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ToolProposal
import com.hadi.jarvis.companion.prayer.CalculationMethod
import com.hadi.jarvis.companion.prayer.PrayerCityPresets
import com.hadi.jarvis.companion.sync.MuseCommandFence
import com.hadi.jarvis.companion.tools.ExpandedToolSpec
import com.hadi.jarvis.companion.tools.ParamSpec
import com.hadi.jarvis.companion.tools.ToolDefinition
import com.hadi.jarvis.companion.tools.ToolExecutionOutcome
import com.hadi.jarvis.companion.tools.ToolRegistry
import com.hadi.jarvis.companion.tools.ToolValidator
import com.hadi.jarvis.companion.tools.ValidationResult
import com.hadi.jarvis.companion.ui.ModelsPresentation
import com.hadi.jarvis.companion.ui.SpikeModelEntryUi
import com.hadi.jarvis.companion.ui.SpikeModelStatus
import com.hadi.jarvis.companion.vault.JarvisBackupSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Final2PacketTests {

    @Test
    fun backupSerializerRoundTripsCollectionsAndHandlesBadJson() {
        val original = mapOf(
            "records" to listOf(
                linkedMapOf<String, Any?>(
                    "id" to "rem-1",
                    "collection" to "reminder",
                    "title" to "নামাজ পড়ুন\nএখনই",
                    "amount" to 250.5,
                    "done" to false,
                    "due_ms" to null,
                ),
            ),
            "settings" to listOf(
                linkedMapOf<String, Any?>("k" to "city", "v" to "dhaka"),
            ),
        )
        val json = JarvisBackupSerializer.encode(original)
        val decoded = JarvisBackupSerializer.decode(json)

        assertEquals(1, decoded["records"]?.size)
        val row = decoded["records"]!!.first()
        assertEquals("rem-1", row["id"])
        assertEquals("নামাজ পড়ুন\nএখনই", row["title"])
        assertEquals(250.5, (row["amount"] as Number).toDouble(), 0.001)
        assertEquals(false, row["done"])
        assertNull(row["due_ms"])
        assertEquals("dhaka", decoded["settings"]?.first()?.get("v"))

        assertTrue(JarvisBackupSerializer.decode("{invalid").isEmpty())
    }

    @Test
    fun museCommandFenceValidatesUrlsRedActionsAndCommandJson() {
        assertTrue(MuseCommandFence.isValidEndpointUrl("https://xyz.supabase.co/functions/v1/jarvis-api"))
        assertFalse(MuseCommandFence.isValidEndpointUrl("http://insecure.example.com/api"))
        assertFalse(MuseCommandFence.isValidEndpointUrl("https://bad url/api"))
        assertFalse(MuseCommandFence.isValidEndpointUrl(""))

        assertTrue(MuseCommandFence.requiresOwnerTapApproval("delete_permanently"))
        assertTrue(MuseCommandFence.requiresOwnerTapApproval("bkash_transfer"))
        assertTrue(MuseCommandFence.requiresOwnerTapApproval("payment_request"))
        assertFalse(MuseCommandFence.requiresOwnerTapApproval("tell_time"))
        assertFalse(MuseCommandFence.requiresOwnerTapApproval("create_reminder"))

        val parsed = MuseCommandFence.parseCommandJson(
            """{"command_id":"cmd-42","tool":"create_reminder","params":{"title":"Water"},"issued_at_ms":123456}""",
        )
        assertNotNull(parsed)
        assertEquals("cmd-42", parsed!!.commandId)
        assertEquals("create_reminder", parsed.tool)
        assertEquals("Water", parsed.params["title"])
        assertEquals(123456L, parsed.issuedAtMs)

        assertNull(MuseCommandFence.parseCommandJson("""{"tool":"tell_time"}"""))
        assertNull(MuseCommandFence.parseCommandJson("not-json"))

        val hb = MuseCommandFence.buildHeartbeatPayload("dev-1", 88, 4096L, "local", "1.0")
        assertTrue(hb.contains("\"action\":\"heartbeat\""))
        assertTrue(hb.contains("\"device_id\":\"dev-1\""))
        assertTrue(hb.contains("\"battery_pct\":88"))
    }

    @Test
    fun toolValidatorHandlesSafeTextParamsAndRedEscalation() {
        val registry = ToolRegistry(
            listOf(
                ToolDefinition(
                    name = ExpandedToolSpec.TOOL_CREATE_REMINDER,
                    fence = FenceLevel.CONFIRM,
                    paramSpec = ParamSpec.SAFE_TEXT_PARAMS,
                    handler = { _, _ -> ToolExecutionOutcome.Verified("ok") },
                ),
                ToolDefinition(
                    name = ExpandedToolSpec.TOOL_DELETE_PERMANENTLY,
                    fence = FenceLevel.CONFIRM, // intentionally lower; validator must escalate to RED
                    paramSpec = ParamSpec.SAFE_TEXT_PARAMS,
                    handler = { _, _ -> ToolExecutionOutcome.Verified("ok") },
                ),
                ToolDefinition(
                    name = ExpandedToolSpec.TOOL_PAYMENT_REQUEST,
                    fence = FenceLevel.RED,
                    paramSpec = ParamSpec.SAFE_TEXT_PARAMS,
                    handler = { _, _ -> ToolExecutionOutcome.Verified("ok") },
                ),
            ),
        )
        val validator = ToolValidator(registry)

        // Valid reminder stays CONFIRM
        val okReminder = validator.validate(
            ToolProposal(
                id = "p-1",
                tool = ExpandedToolSpec.TOOL_CREATE_REMINDER,
                params = mapOf("title" to "Drink water"),
                reason = "Owner asked for reminder",
                source = ProposalSource.L0,
                onlineProvider = null,
                origin = ProposalOrigin.USER_INSTRUCTION,
            ),
            alreadyProcessed = false,
        )
        assertTrue(okReminder is ValidationResult.Valid)
        assertEquals(FenceLevel.CONFIRM, (okReminder as ValidationResult.Valid).definition.fence)

        // Delete permanently escalated to RED even if registered as CONFIRM
        val deleteRes = validator.validate(
            ToolProposal(
                id = "p-2",
                tool = ExpandedToolSpec.TOOL_DELETE_PERMANENTLY,
                params = mapOf("target" to "note-1"),
                reason = "Owner delete request",
                source = ProposalSource.L0,
                onlineProvider = null,
                origin = ProposalOrigin.USER_INSTRUCTION,
            ),
            alreadyProcessed = false,
        )
        assertTrue(deleteRes is ValidationResult.Valid)
        assertEquals(FenceLevel.RED, (deleteRes as ValidationResult.Valid).definition.fence)

        // Payment request blocked when containing OTP/PIN/password keys
        val otpBlocked = validator.validate(
            ToolProposal(
                id = "p-3",
                tool = ExpandedToolSpec.TOOL_PAYMENT_REQUEST,
                params = mapOf("amount" to "500", "pin" to "1234"),
                reason = "Payment test",
                source = ProposalSource.L0,
                onlineProvider = null,
                origin = ProposalOrigin.USER_INSTRUCTION,
            ),
            alreadyProcessed = false,
        )
        assertTrue(otpBlocked is ValidationResult.Invalid)

        // Empty params rejected
        val emptyBlocked = validator.validate(
            ToolProposal(
                id = "p-4",
                tool = ExpandedToolSpec.TOOL_CREATE_REMINDER,
                params = emptyMap(),
                reason = "Empty params test",
                source = ProposalSource.L0,
                onlineProvider = null,
                origin = ProposalOrigin.USER_INSTRUCTION,
            ),
            alreadyProcessed = false,
        )
        assertTrue(emptyBlocked is ValidationResult.Invalid)

        // Oversized param rejected
        val hugeBlocked = validator.validate(
            ToolProposal(
                id = "p-5",
                tool = ExpandedToolSpec.TOOL_CREATE_REMINDER,
                params = mapOf("title" to "x".repeat(501)),
                reason = "Oversized params test",
                source = ProposalSource.L0,
                onlineProvider = null,
                origin = ProposalOrigin.USER_INSTRUCTION,
            ),
            alreadyProcessed = false,
        )
        assertTrue(hugeBlocked is ValidationResult.Invalid)
    }

    @Test
    fun modelsPresentationExposesReadyAndActiveFlagsAcrossStates() {
        val base = SpikeModelEntryUi(
            id = "stt-bn-zipformer",
            kind = "stt",
            license = "apache-2.0",
            source = "sherpa",
            sizeBytes = 42_000_000L,
            hasExpectedSha256 = true,
            status = SpikeModelStatus.NotDownloaded,
            isActive = false,
        )

        val notDl = ModelsPresentation.buildRow(base)
        assertFalse(notDl.isReady)
        assertFalse(notDl.isActive)

        val readyActive = ModelsPresentation.buildRow(
            base.copy(status = SpikeModelStatus.ReadyVerified("abc123"), isActive = true),
        )
        assertTrue(readyActive.isReady)
        assertTrue(readyActive.isActive)

        val readyInactive = ModelsPresentation.buildRow(
            base.copy(status = SpikeModelStatus.ReadyUnverified("abc123"), isActive = false),
        )
        assertTrue(readyInactive.isReady)
        assertFalse(readyInactive.isActive)

        val failed = ModelsPresentation.buildRow(
            base.copy(status = SpikeModelStatus.Failed("timeout"), isActive = true),
        )
        assertFalse(failed.isReady)
    }

    @Test
    fun prayerCityPresetsIncludeDhakaAndValidCoordinates() {
        val dhaka = PrayerCityPresets.byId("dhaka")
        assertEquals("dhaka", dhaka.id)
        assertEquals(CalculationMethod.KARACHI, dhaka.defaultMethod)
        assertEquals(6.0, dhaka.timezoneOffsetHours, 0.01)

        assertTrue(PrayerCityPresets.presets.size >= 5)
        for (city in PrayerCityPresets.presets) {
            assertTrue("lat in range for ${city.id}", city.latitude in -90.0..90.0)
            assertTrue("lon in range for ${city.id}", city.longitude in -180.0..180.0)
            assertTrue("tz in range for ${city.id}", city.timezoneOffsetHours in -12.0..14.0)
        }
    }
}
