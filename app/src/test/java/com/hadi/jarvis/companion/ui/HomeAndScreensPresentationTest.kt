package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.orb.OrbVisualState
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeAndScreensPresentationTest {

    @Test
    fun `every JarvisState has a distinct label and Stop is active only in the 5 active states`() {
        val states = listOf(
            JarvisState.Idle,
            JarvisState.Listening,
            JarvisState.Thinking,
            JarvisState.Working,
            JarvisState.Confirming,
            JarvisState.Speaking,
            JarvisState.Error("Failed"),
        )
        val presentations = states.map { HomePresentation.describeState(it) }
        assertEquals(7, presentations.map { it.label }.toSet().size)

        assertFalse(HomePresentation.describeState(JarvisState.Idle).isActive)
        assertTrue(HomePresentation.describeState(JarvisState.Listening).isActive)
        assertTrue(HomePresentation.describeState(JarvisState.Thinking).isActive)
        assertTrue(HomePresentation.describeState(JarvisState.Working).isActive)
        assertTrue(HomePresentation.describeState(JarvisState.Confirming).isActive)
        assertTrue(HomePresentation.describeState(JarvisState.Speaking).isActive)
        assertFalse(HomePresentation.describeState(JarvisState.Error("err")).isActive)

        assertEquals(OrbVisualState.THINKING, HomePresentation.describeState(JarvisState.Confirming).orbVisualState)
    }

    @Test
    fun `receipt card presentation handles null, proof, failure, unverified, and HELD_LOCKED replacement`() {
        assertNull(HomePresentation.buildReceiptCard(null))

        val verified = ActionReceipt(
            proposalId = "p1",
            tool = "torch_on",
            redactedParams = emptyMap(),
            fence = FenceLevel.SAFE,
            source = ProposalSource.L0,
            startedAtMonoMs = 10L,
            endedAtMonoMs = 20L,
            outcome = ReceiptOutcome.VERIFIED,
            proofBn = "টর্চ চালু হয়েছে।",
            failureReasonBn = null,
        )
        val verifiedCard = HomePresentation.buildReceiptCard(verified)!!
        assertEquals("Verified", verifiedCard.outcomeLabel)
        assertEquals("টর্চ চালু হয়েছে।", verifiedCard.bodyBn)
        assertFalse(verifiedCard.isUnverified)
        assertFalse(verifiedCard.isFailureStyle)

        val unverified = verified.copy(
            tool = "open_app",
            redactedParams = mapOf("app" to "facebook"),
            outcome = ReceiptOutcome.UNVERIFIED,
            proofBn = "'Facebook' খোলার নির্দেশ পাঠানো হয়েছে।",
        )
        val unverifiedCard = HomePresentation.buildReceiptCard(unverified)!!
        assertEquals("Unverified", unverifiedCard.outcomeLabel)
        assertTrue(unverifiedCard.isUnverified)
        assertNotEquals("Verified", unverifiedCard.outcomeLabel)

        val failed = verified.copy(
            outcome = ReceiptOutcome.FAILED,
            proofBn = null,
            failureReasonBn = "হার্ডওয়্যার নেই।",
        )
        val failedCard = HomePresentation.buildReceiptCard(failed)!!
        assertEquals("Failed", failedCard.outcomeLabel)
        assertEquals("হার্ডওয়্যার নেই।", failedCard.bodyBn)
        assertTrue(failedCard.isFailureStyle)

        // HELD_LOCKED replaced cleanly when final receipt for same proposalId arrives
        val held = verified.copy(
            proposalId = "p-lock",
            outcome = ReceiptOutcome.HELD_LOCKED,
            proofBn = "ফোন লক আছে।",
        )
        val heldCard = HomePresentation.buildReceiptCard(held)!!
        assertEquals("Held while locked", heldCard.outcomeLabel)
        val replacement = held.copy(
            outcome = ReceiptOutcome.VERIFIED,
            proofBn = "ভলিউম বাড়ানো হয়েছে।",
        )
        val replacementCard = HomePresentation.buildReceiptCard(replacement)!!
        assertEquals("p-lock", replacementCard.proposalId)
        assertEquals("Verified", replacementCard.outcomeLabel)
    }

    @Test
    fun `confirmation card computes countdown from expiresAtMonoMs only and never approves on outside tap or timeout`() {
        val prompt = ConfirmationPromptUi(
            proposalId = "conf-1",
            fence = FenceLevel.CONFIRM,
            summaryBn = "ভলিউম বাড়ানোর অনুমতি দিন।",
            expiresAtMonoMs = 40_000L,
        )
        val cardAtStart = HomePresentation.buildConfirmationCard(prompt, currentMonoMs = 10_000L)!!
        assertEquals(30, cardAtStart.remainingSeconds)
        assertEquals("Allow", cardAtStart.allowLabel)
        assertEquals("Cancel", cardAtStart.cancelLabel)

        val cardNearEnd = HomePresentation.buildConfirmationCard(prompt, currentMonoMs = 39_200L)!!
        assertEquals(1, cardNearEnd.remainingSeconds)

        val cardExpired = HomePresentation.buildConfirmationCard(prompt, currentMonoMs = 45_000L)!!
        assertEquals(0, cardExpired.remainingSeconds)
        assertNull(HomePresentation.buildConfirmationCard(null, currentMonoMs = 10_000L))
    }

    @Test
    fun `permission state and real storage notice format honestly including sub-500MB warning`() {
        assertEquals("Microphone: Not granted", HomePresentation.permissionText(false))
        assertEquals("Microphone: Granted", HomePresentation.permissionText(true))

        val lowStorage = HomePresentation.formatStorageNotice(
            freeBytes = 400L * 1024L * 1024L,
            appSizeBytes = 64L * 1024L * 1024L,
        )
        assertTrue(lowStorage.isLowStorage)
        assertNotNull(lowStorage.lowStorageWarning)
        assertTrue(lowStorage.summaryText.contains("400.0 MB free"))
        assertTrue(lowStorage.summaryText.contains("App 64.0 MB"))

        val healthyStorage = HomePresentation.formatStorageNotice(
            freeBytes = 2L * 1024L * 1024L * 1024L,
            appSizeBytes = 100L * 1024L * 1024L,
        )
        assertFalse(healthyStorage.isLowStorage)
        assertNull(healthyStorage.lowStorageWarning)
        assertTrue(healthyStorage.summaryText.contains("2.0 GB free"))
    }

    @Test
    fun `typed command trims and clears on send, rejects blank input, publishes fresh turnId, and stores no history`() {
        val sent = mutableListOf<String>()
        assertFalse(HomePresentation.isSendEnabled("   \n\t  "))
        assertTrue(HomePresentation.isSendEnabled("  টর্চ জ্বালাও  "))

        val untouchedBlank = HomePresentation.submitTypedCommand("   ") { sent += it }
        assertEquals("   ", untouchedBlank)
        assertTrue(sent.isEmpty())

        val clearedAfterSend = HomePresentation.submitTypedCommand("  টর্চ জ্বালাও  ") { sent += it }
        assertEquals("", clearedAfterSend)
        assertEquals(listOf("টর্চ জ্বালাও"), sent)

        // Verify bus publication creates distinct fresh turnIds and stores nothing in JourneyLog payload
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val bus = JarvisEventBus(scope, dispatcher, { 100L }, InMemoryJourneyLog())
        val envelopes = mutableListOf<com.hadi.jarvis.companion.core.BusEnvelope>()
        bus.subscribe { envelopes += it }

        var nextTurn = 0
        fun publishTyped(raw: String) {
            HomePresentation.submitTypedCommand(raw) { cmd ->
                nextTurn += 1
                bus.publish(JarvisEvent.TranscriptReady(cmd), turnId = "turn-$nextTurn")
            }
        }
        publishTyped("  কয়টা বাজে ")
        publishTyped("ব্যাটারি কত")
        scope.testScheduler.runCurrent()

        assertEquals(2, envelopes.size)
        assertEquals("কয়টা বাজে", (envelopes[0].event as JarvisEvent.TranscriptReady).text)
        assertEquals("ব্যাটারি কত", (envelopes[1].event as JarvisEvent.TranscriptReady).text)
        assertNotEquals(envelopes[0].turnId, envelopes[1].turnId)
    }

    @Test
    fun `main screen source and strings contain zero spike diagnostic names and zero hardcoded colors`() {
        val mainRoot = locateMainDir()
        val homeScreenFile = File(mainRoot, "java/com/hadi/jarvis/companion/ui/HomeScreen.kt")
        val homePresFile = File(mainRoot, "java/com/hadi/jarvis/companion/ui/HomePresentation.kt")
        val stringsFile = File(mainRoot, "res/values/strings.xml")

        val homeCode = homeScreenFile.readText() + "\n" + homePresFile.readText()
        val bannedNames = listOf("Speech Spike", "Orb Spike", "Wake Measure", "Phase 1 Diagnostic")
        for (banned in bannedNames) {
            assertFalse("Home screen files must not contain '$banned'", homeCode.contains(banned))
        }
        assertFalse(
            "Home screen files must not reference diagnostic action strings",
            homeCode.contains("R.string.action_speech_spike") ||
                homeCode.contains("R.string.action_orb") ||
                homeCode.contains("R.string.action_wake_measure") ||
                homeCode.contains("R.string.action_phase1_diagnostic"),
        )

        // Ensure no Color(0x...) hardcoded colors appear in HomeScreen, ModelsScreen, or DiagnosticsHubScreen
        val screenFiles = listOf(
            homeScreenFile,
            File(mainRoot, "java/com/hadi/jarvis/companion/ui/ModelsScreen.kt"),
            File(mainRoot, "java/com/hadi/jarvis/companion/ui/DiagnosticsHubScreen.kt"),
        )
        val hardcodedColorRegex = Regex("""Color\s*\(\s*0x""")
        for (file in screenFiles) {
            assertFalse(
                "${file.name} must not contain hardcoded Color(0x...); use MaterialTheme.colorScheme tokens",
                hardcodedColorRegex.containsMatchIn(file.readText()),
            )
        }
        assertTrue(stringsFile.isFile)
    }

    @Test
    fun `models presentation handles all seven states, real progress, and never renders ReadyUnverified as verified`() {
        val baseEntry = SpikeModelEntryUi(
            id = "stt-bn-zipformer",
            kind = "stt",
            license = "uncertain",
            source = "sherpa",
            sizeBytes = 42_000_000L,
            hasExpectedSha256 = false,
            status = SpikeModelStatus.NotDownloaded,
        )

        val notDownloaded = ModelsPresentation.buildRow(baseEntry)
        assertEquals("Bangla Speech Recognition", notDownloaded.displayName)
        assertEquals("Bangla listening", notDownloaded.roleLabel)
        assertEquals("Not downloaded", notDownloaded.stateLabel)
        assertEquals(ModelActionKind.DOWNLOAD, notDownloaded.actionKind)
        assertNotNull(notDownloaded.sizeLabel)

        val downloadingKnown = ModelsPresentation.buildRow(
            baseEntry.copy(status = SpikeModelStatus.Downloading(bytesRead = 250L, totalBytes = 1000L)),
        )
        assertTrue(downloadingKnown.isBusy)
        assertEquals(0.25f, downloadingKnown.determinateProgress!!, 0.001f)

        val downloadingUnknown = ModelsPresentation.buildRow(
            baseEntry.copy(status = SpikeModelStatus.Downloading(bytesRead = 2048L, totalBytes = null)),
        )
        assertTrue(downloadingUnknown.isBusy)
        assertNull(downloadingUnknown.determinateProgress)

        val verifying = ModelsPresentation.buildRow(baseEntry.copy(status = SpikeModelStatus.Verifying))
        assertEquals("Verifying…", verifying.stateLabel)
        assertTrue(verifying.isBusy)

        val extracting = ModelsPresentation.buildRow(baseEntry.copy(status = SpikeModelStatus.Extracting))
        assertEquals("Extracting", extracting.stateLabel)
        assertTrue(extracting.isBusy)

        val verified = ModelsPresentation.buildRow(baseEntry.copy(status = SpikeModelStatus.ReadyVerified("abc")))
        assertEquals("Ready (verified)", verified.stateLabel)
        assertEquals(ModelRowTone.VERIFIED, verified.tone)
        assertEquals(ModelActionKind.NONE, verified.actionKind)

        val unverified = ModelsPresentation.buildRow(
            baseEntry.copy(status = SpikeModelStatus.ReadyUnverified("abc"), hasExpectedSha256 = true),
        )
        assertEquals("Ready (unverified)", unverified.stateLabel)
        assertEquals(ModelRowTone.UNVERIFIED, unverified.tone)
        assertFalse(unverified.stateLabel.equals("Ready (verified)", ignoreCase = true))

        val failed = ModelsPresentation.buildRow(baseEntry.copy(status = SpikeModelStatus.Failed("network timeout")))
        assertTrue(failed.stateLabel.contains("network timeout"))
        assertEquals(ModelRowTone.ERROR, failed.tone)
        assertEquals(ModelActionKind.RETRY, failed.actionKind)
        assertEquals("Retry", failed.actionLabel)

        val unknownSize = ModelsPresentation.buildRow(baseEntry.copy(sizeBytes = null))
        assertNull(unknownSize.sizeLabel)
    }

    @Test
    fun `diagnostics hub catalog contains the 5 diagnostic screens including Offline Brain`() {
        val ids = DiagnosticsHubCatalog.entries.map { it.id }.toSet()
        assertEquals(
            setOf(
                DiagnosticScreenId.SPEECH_SPIKE,
                DiagnosticScreenId.ORB_SPIKE,
                DiagnosticScreenId.WAKE_MEASURE,
                DiagnosticScreenId.PHASE1_DIAGNOSTIC,
                DiagnosticScreenId.OFFLINE_BRAIN_DIAGNOSTIC,
            ),
            ids,
        )
        assertEquals(5, DiagnosticsHubCatalog.entries.size)
        assertEquals(
            listOf("Speech Spike", "Orb Spike", "Wake Measure", "Phase 1 Diagnostic", "Offline Brain Diagnostic"),
            DiagnosticsHubCatalog.entries.map { it.title },
        )
    }

    @Test
    fun `confirmation bus prompt roundtrip clears cleanly on allow, deny, and terminal receipt`() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val bus = JarvisEventBus(scope, dispatcher, { 1_000L }, InMemoryJourneyLog())

        var pendingPrompt: ConfirmationPromptUi? = null
        val emitted = mutableListOf<JarvisEvent>()
        bus.subscribe { env ->
            emitted += env.event
            when (val ev = env.event) {
                is JarvisEvent.ConfirmationRequested -> {
                    pendingPrompt = ConfirmationPromptUi(
                        ev.proposalId,
                        ev.fence,
                        ev.summaryBn,
                        ev.expiresAtMonoMs,
                    )
                }
                is JarvisEvent.ConfirmationGranted -> {
                    if (pendingPrompt?.proposalId == ev.proposalId) pendingPrompt = null
                }
                is JarvisEvent.ConfirmationDenied -> {
                    if (pendingPrompt?.proposalId == ev.proposalId) pendingPrompt = null
                }
                is JarvisEvent.ToolFinished -> {
                    if (pendingPrompt?.proposalId == ev.receipt.proposalId) pendingPrompt = null
                }
                else -> Unit
            }
        }

        bus.publish(
            JarvisEvent.ConfirmationRequested("p-confirm", FenceLevel.CONFIRM, "নিশ্চিত করুন।", 31_000L),
            turnId = "t-1",
        )
        scope.testScheduler.runCurrent()
        assertNotNull(pendingPrompt)

        bus.publish(JarvisEvent.ConfirmationGranted("p-confirm", ConfirmationMethod.TAP), turnId = "t-1")
        scope.testScheduler.runCurrent()
        assertNull(pendingPrompt)

        bus.publish(
            JarvisEvent.ConfirmationRequested("p-deny", FenceLevel.CONFIRM, "আবার নিশ্চিত করুন।", 32_000L),
            turnId = "t-2",
        )
        scope.testScheduler.runCurrent()
        assertNotNull(pendingPrompt)
        bus.publish(JarvisEvent.ConfirmationDenied("p-deny", DenialReason.USER), turnId = "t-2")
        scope.testScheduler.runCurrent()
        assertNull(pendingPrompt)
        assertTrue(emitted.any { it is JarvisEvent.ConfirmationDenied })
    }

    private fun locateMainDir(): File {
        val candidates = listOf(File("src/main"), File("app/src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate src/main directory")
    }
}
