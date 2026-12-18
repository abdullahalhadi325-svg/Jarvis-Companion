package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.controller.ConversationController
import com.hadi.jarvis.companion.controller.InMemoryJourneyLog
import com.hadi.jarvis.companion.controller.JarvisEventBus
import com.hadi.jarvis.companion.controller.JarvisState
import com.hadi.jarvis.companion.core.ActionReceipt
import com.hadi.jarvis.companion.core.BusEnvelope
import com.hadi.jarvis.companion.core.ConfirmationMethod
import com.hadi.jarvis.companion.core.DenialReason
import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.core.JarvisEvent
import com.hadi.jarvis.companion.core.OnlineProvider
import com.hadi.jarvis.companion.core.ProposalOrigin
import com.hadi.jarvis.companion.core.ProposalSource
import com.hadi.jarvis.companion.core.ReceiptOutcome
import com.hadi.jarvis.companion.core.ToolProposal
import com.hadi.jarvis.companion.phone.AppLaunchResult
import com.hadi.jarvis.companion.phone.AppResolutionResult
import com.hadi.jarvis.companion.phone.BatteryReading
import com.hadi.jarvis.companion.phone.LauncherAppCandidate
import com.hadi.jarvis.companion.phone.PhoneServiceAdapter
import com.hadi.jarvis.companion.phone.TorchCommandResult
import com.hadi.jarvis.companion.phone.TorchStateReading
import com.hadi.jarvis.companion.phone.VolumeReading
import com.hadi.jarvis.companion.phone.VolumeSetResult
import com.hadi.jarvis.companion.phone.VolumeState
import com.hadi.jarvis.companion.phone.WallClockReading
import com.hadi.jarvis.companion.router.L0BusAdapter
import com.hadi.jarvis.companion.router.L0RuleEngine
import java.time.DayOfWeek
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToolExecutorAndToolsTest {

    private fun testProposal(
        id: String,
        tool: String,
        params: Map<String, String> = emptyMap(),
        reason: String = "r",
        source: ProposalSource = ProposalSource.L0,
        onlineProvider: OnlineProvider? = if (source == ProposalSource.ONLINE) OnlineProvider.GEMINI else null,
        origin: ProposalOrigin = ProposalOrigin.USER_INSTRUCTION,
    ): ToolProposal = ToolProposal(id, tool, params, reason, source, onlineProvider, origin)

    private class FakePhoneAdapter : PhoneServiceAdapter {
        var wallClock = WallClockReading(2026, 12, 18, DayOfWeek.FRIDAY, 9, 5)
        var batteryReading: BatteryReading = BatteryReading.Available(84)
        var hasTorch = true
        var torchSetResult: TorchCommandResult = TorchCommandResult.Dispatched
        var torchReadState: TorchStateReading? = null
        var actualTorchOn = false

        var volumeReading: VolumeReading = VolumeReading.Available(VolumeState(current = 5, max = 15, min = 0))
        var volumeAfterSetReading: VolumeReading? = null
        var volumeSetResult: VolumeSetResult = VolumeSetResult.Applied
        var setVolumeCalls = mutableListOf<Int>()

        var locked = false
        var appResolutionByKey: MutableMap<String, AppResolutionResult> = mutableMapOf(
            "facebook" to AppResolutionResult.SingleMatch(
                LauncherAppCandidate("com.facebook.katana", "MainActivity", "Facebook"),
            ),
            "youtube" to AppResolutionResult.SingleMatch(
                LauncherAppCandidate("com.google.android.youtube", "HomeActivity", "YouTube"),
            ),
        )
        var appLaunchResult: AppLaunchResult = AppLaunchResult.Dispatched
        var launchCalls = mutableListOf<LauncherAppCandidate>()

        private val unlockListeners = mutableListOf<() -> Unit>()

        override fun currentWallClock(): WallClockReading = wallClock
        override fun readBatteryPercentage(): BatteryReading = batteryReading
        override fun hasTorchHardware(): Boolean = hasTorch

        override fun setTorchEnabled(enabled: Boolean): TorchCommandResult {
            if (!hasTorch) return TorchCommandResult.NoHardware("no flash")
            if (torchSetResult == TorchCommandResult.Dispatched) {
                actualTorchOn = enabled
            }
            return torchSetResult
        }

        override fun readTorchState(expected: Boolean?): TorchStateReading {
            return torchReadState ?: TorchStateReading.Known(actualTorchOn)
        }

        override fun readMediaVolume(): VolumeReading {
            return if (setVolumeCalls.isNotEmpty() && volumeAfterSetReading != null) {
                volumeAfterSetReading!!
            } else {
                volumeReading
            }
        }

        override fun setMediaVolume(level: Int): VolumeSetResult {
            setVolumeCalls += level
            if (volumeSetResult == VolumeSetResult.Applied) {
                val curState = (volumeReading as? VolumeReading.Available)?.state
                if (curState != null) {
                    volumeReading = VolumeReading.Available(curState.copy(current = level.coerceIn(curState.min, curState.max)))
                }
            }
            return volumeSetResult
        }

        override fun isDeviceLocked(): Boolean = locked

        override fun resolveLauncherApp(appKey: String): AppResolutionResult {
            return appResolutionByKey[appKey] ?: AppResolutionResult.NotFound(appKey)
        }

        override fun launchApp(candidate: LauncherAppCandidate): AppLaunchResult {
            launchCalls += candidate
            return appLaunchResult
        }

        override fun registerUnlockListener(onUnlocked: () -> Unit): AutoCloseable {
            unlockListeners += onUnlocked
            return AutoCloseable { unlockListeners.remove(onUnlocked) }
        }

        fun simulateUnlock() {
            locked = false
            unlockListeners.toList().forEach { it() }
        }
    }

    private fun createHarness(
        adapter: FakePhoneAdapter = FakePhoneAdapter(),
        extraDefinitions: List<ToolDefinition> = emptyList(),
    ): Harness {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val clock = { scope.testScheduler.currentTime }
        val journeyLog = InMemoryJourneyLog()
        val bus = JarvisEventBus(
            scope = scope,
            dispatcher = dispatcher,
            monotonicClockMs = clock,
            journeyLog = journeyLog,
        )
        val runner = PhoneToolRunner(adapter)
        val mergedDefs = runner.createFrozenRegistry().allDefinitions() + extraDefinitions
        val executor = ToolExecutor(
            eventBus = bus,
            phoneAdapter = adapter,
            journeyLog = journeyLog,
            scope = scope,
            workerDispatcher = dispatcher,
            monotonicClockMs = clock,
            toolRunner = runner,
            registry = ToolRegistry(mergedDefs),
        )
        val events = mutableListOf<BusEnvelope>()
        bus.subscribe { events += it }
        executor.attachToBus()
        return Harness(scope, bus, adapter, journeyLog, executor, events)
    }

    private data class Harness(
        val scope: TestScope,
        val bus: JarvisEventBus,
        val adapter: FakePhoneAdapter,
        val journeyLog: InMemoryJourneyLog,
        val executor: ToolExecutor,
        val events: MutableList<BusEnvelope>,
    ) {
        fun receipts(): List<ActionReceipt> =
            events.mapNotNull { (it.event as? JarvisEvent.ToolFinished)?.receipt }

        fun pump() {
            scope.testScheduler.runCurrent()
        }
    }

    // ---- Validator & Receipt Invariants ----

    @Test
    fun `invalid proposals always produce single REFUSED receipt and execute nothing`() {
        val spyExecutions = AtomicInteger(0)
        val extra = ToolDefinition("custom_safe", FenceLevel.SAFE, ParamSpec.NO_PARAMS) { _, _ ->
            spyExecutions.incrementAndGet()
            ToolExecutionOutcome.Verified("ok")
        }
        val h = createHarness(extraDefinitions = listOf(extra))

        h.bus.publish(JarvisEvent.ToolProposed(testProposal("", "tell_time", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "t1")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("u1", "unknown_tool", emptyMap(), "r", ProposalSource.ONLINE), FenceLevel.SAFE), "t2")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("e1", "tell_time", mapOf("otp" to "1234"), "r", ProposalSource.LOCAL_LLM), FenceLevel.SAFE), "t3")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("a1", "open_app", mapOf("app" to "bank"), "r", ProposalSource.CLAUDE), FenceLevel.SAFE), "t4")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("dup1", "custom_safe", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "t5")
        h.pump()
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("dup1", "custom_safe", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "t6")
        h.pump()

        val receipts = h.receipts()
        assertEquals(6, receipts.size)
        assertEquals(ReceiptOutcome.REFUSED, receipts[0].outcome)
        assertEquals(ReceiptOutcome.REFUSED, receipts[1].outcome)
        assertEquals(ReceiptOutcome.REFUSED, receipts[2].outcome)
        assertEquals(mapOf("otp" to "***"), receipts[2].redactedParams)
        assertEquals(ReceiptOutcome.REFUSED, receipts[3].outcome)
        assertEquals(mapOf("app" to "***"), receipts[3].redactedParams)
        assertEquals(ReceiptOutcome.VERIFIED, receipts[4].outcome)
        assertEquals(ReceiptOutcome.REFUSED, receipts[5].outcome)
        assertEquals(1, spyExecutions.get())
        receipts.filter { it.outcome == ReceiptOutcome.REFUSED }.forEach {
            assertNull(it.proofBn)
            assertNotNull(it.failureReasonBn)
        }
    }

    // ---- Fences: CONFIRM & RED with fake tools ----

    @Test
    fun `CONFIRM waits for matching grant, ignores wrong or duplicate grants, and executes once`() {
        val runs = AtomicInteger(0)
        val fakeConfirm = ToolDefinition(
            name = "fake_confirm",
            fence = FenceLevel.CONFIRM,
            paramSpec = ParamSpec.NO_PARAMS,
            confirmationSummaryProvider = { "কাজটি নিশ্চিত করুন।" },
        ) { _, _ ->
            runs.incrementAndGet()
            ToolExecutionOutcome.Verified("নিশ্চিত কাজটি সম্পন্ন হয়েছে।")
        }
        val h = createHarness(extraDefinitions = listOf(fakeConfirm))

        // Claimed FenceLevel.SAFE downgrade must lose to registry CONFIRM!
        h.bus.publish(
            JarvisEvent.ToolProposed(
                testProposal("c1", "fake_confirm", emptyMap(), "r", ProposalSource.SLM_ROUTER),
                fence = FenceLevel.SAFE,
            ),
            turnId = "turn-c1",
        )
        h.pump()

        assertEquals(0, runs.get())
        assertEquals(0, h.receipts().size)
        val confirmReq = h.events.mapNotNull { it.event as? JarvisEvent.ConfirmationRequested }.single()
        assertEquals("c1", confirmReq.proposalId)
        assertEquals(FenceLevel.CONFIRM, confirmReq.fence)
        assertEquals(30_000L, confirmReq.expiresAtMonoMs)

        // Wrong proposalId ignored
        h.bus.publish(JarvisEvent.ConfirmationGranted("wrong-id", ConfirmationMethod.TAP), "turn-c1")
        h.pump()
        assertEquals(0, runs.get())

        // Matching grant + duplicate grant -> executes strictly once, fence recorded as CONFIRM
        h.bus.publish(JarvisEvent.ConfirmationGranted("c1", ConfirmationMethod.TAP), "turn-c1")
        h.bus.publish(JarvisEvent.ConfirmationGranted("c1", ConfirmationMethod.VOICE), "turn-c1")
        h.pump()

        assertEquals(1, runs.get())
        val receipt = h.receipts().single()
        assertEquals(ReceiptOutcome.VERIFIED, receipt.outcome)
        assertEquals(FenceLevel.CONFIRM, receipt.fence)
        assertEquals(ProposalSource.SLM_ROUTER, receipt.source)
        assertNotNull(receipt.proofBn)
        assertNull(receipt.failureReasonBn)
    }

    @Test
    fun `CONFIRM user denial publishes REFUSED and executes nothing`() {
        val runs = AtomicInteger(0)
        val fakeConfirm = ToolDefinition("fake_confirm", FenceLevel.CONFIRM) { _, _ ->
            runs.incrementAndGet()
            ToolExecutionOutcome.Verified("should not run")
        }
        val h = createHarness(extraDefinitions = listOf(fakeConfirm))
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("c2", "fake_confirm", emptyMap(), "r", ProposalSource.USER_UI), FenceLevel.CONFIRM), "tc2")
        h.pump()
        h.bus.publish(JarvisEvent.ConfirmationDenied("c2", DenialReason.USER), "tc2")
        h.pump()

        assertEquals(0, runs.get())
        val receipt = h.receipts().single()
        assertEquals(ReceiptOutcome.REFUSED, receipt.outcome)
        assertEquals(FenceLevel.CONFIRM, receipt.fence)
        assertNull(receipt.proofBn)
        assertNotNull(receipt.failureReasonBn)
    }

    @Test
    fun `CONFIRM expires at 30000ms emitting TIMEOUT denial and EXPIRED receipt and ignores late grant`() {
        val runs = AtomicInteger(0)
        val fakeConfirm = ToolDefinition("fake_confirm", FenceLevel.CONFIRM) { _, _ ->
            runs.incrementAndGet()
            ToolExecutionOutcome.Verified("late run")
        }
        val h = createHarness(extraDefinitions = listOf(fakeConfirm))
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("c3", "fake_confirm", emptyMap(), "r", ProposalSource.L0), FenceLevel.CONFIRM), "tc3")
        h.pump()

        h.scope.testScheduler.advanceTimeBy(29_999L)
        h.pump()
        assertEquals(0, h.receipts().size)

        h.scope.testScheduler.advanceTimeBy(1L)
        h.pump()

        val denials = h.events.mapNotNull { it.event as? JarvisEvent.ConfirmationDenied }
        assertEquals(1, denials.size)
        assertEquals(DenialReason.TIMEOUT, denials.single().reason)
        val receipt = h.receipts().single()
        assertEquals(ReceiptOutcome.EXPIRED, receipt.outcome)
        assertNull(receipt.proofBn)
        assertNotNull(receipt.failureReasonBn)

        // Late grant must execute nothing and emit no duplicate receipt
        h.bus.publish(JarvisEvent.ConfirmationGranted("c3", ConfirmationMethod.TAP), "tc3")
        h.pump()
        assertEquals(0, runs.get())
        assertEquals(1, h.receipts().size)
    }

    @Test
    fun `RED requires TAP confirmation only, rejects VOICE, expires cleanly, and executes once on TAP`() {
        val runs = AtomicInteger(0)
        val fakeRed = ToolDefinition("fake_red", FenceLevel.RED) { _, _ ->
            runs.incrementAndGet()
            ToolExecutionOutcome.Verified("danger done")
        }
        val h = createHarness(extraDefinitions = listOf(fakeRed))

        // Voice grant must NOT execute RED
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("r1", "fake_red", emptyMap(), "r", ProposalSource.ONLINE), FenceLevel.SAFE), "tr1")
        h.pump()
        assertEquals(0, runs.get())
        val req1 = h.events.mapNotNull { it.event as? JarvisEvent.ConfirmationRequested }.single()
        assertEquals(FenceLevel.RED, req1.fence)

        h.bus.publish(JarvisEvent.ConfirmationGranted("r1", ConfirmationMethod.VOICE), "tr1")
        h.pump()
        assertEquals(0, runs.get())
        assertTrue(h.receipts().isEmpty())

        // TAP grant executes strictly once (duplicate ignored)
        h.bus.publish(JarvisEvent.ConfirmationGranted("r1", ConfirmationMethod.TAP), "tr1")
        h.bus.publish(JarvisEvent.ConfirmationGranted("r1", ConfirmationMethod.TAP), "tr1")
        h.pump()
        assertEquals(1, runs.get())
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().single().outcome)
        assertEquals(FenceLevel.RED, h.receipts().single().fence)

        // Expiry executes 0
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("r3", "fake_red", emptyMap(), "r", ProposalSource.ONLINE), FenceLevel.SAFE), "tr3")
        h.pump()
        h.scope.testScheduler.advanceTimeBy(30_000L)
        h.pump()
        assertEquals(1, runs.get())
        assertEquals(ReceiptOutcome.EXPIRED, h.receipts().last().outcome)
    }

    // ---- 9 Frozen Tools against FakePhoneAdapter ----

    @Test
    fun `tell_time and tell_date format Bengali accurately for fixed wall clocks`() {
        val h = createHarness()
        h.adapter.wallClock = WallClockReading(2026, 12, 18, DayOfWeek.FRIDAY, 9, 5)
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("t1", "tell_time", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tt1")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("d1", "tell_date", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "td1")
        h.pump()

        val timeReceipt = h.receipts()[0]
        assertEquals(ReceiptOutcome.VERIFIED, timeReceipt.outcome)
        assertEquals("এখন সকাল ৯টা ০৫ মিনিট।", timeReceipt.proofBn)

        val dateReceipt = h.receipts()[1]
        assertEquals(ReceiptOutcome.VERIFIED, dateReceipt.outcome)
        assertEquals("আজ শুক্রবার, ১৮ ডিসেম্বর ২০২৬।", dateReceipt.proofBn)
    }

    @Test
    fun `tell_battery verifies valid reading and fails out-of-range or unavailable readings`() {
        val h = createHarness()
        h.adapter.batteryReading = BatteryReading.Available(73)
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("b1", "tell_battery", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tb1")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().last().outcome)
        assertEquals("ব্যাটারি এখন ৭৩ শতাংশ।", h.receipts().last().proofBn)

        h.adapter.batteryReading = BatteryReading.Available(105)
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("b2", "tell_battery", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tb2")
        h.pump()
        assertEquals(ReceiptOutcome.FAILED, h.receipts().last().outcome)
        assertNull(h.receipts().last().proofBn)

        h.adapter.batteryReading = BatteryReading.Unavailable("sensor missing")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("b3", "tell_battery", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tb3")
        h.pump()
        assertEquals(ReceiptOutcome.FAILED, h.receipts().last().outcome)
    }

    @Test
    fun `torch_on and torch_off handle verified, unverified callback, and no-hardware paths`() {
        val h = createHarness()
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("th1", "torch_on", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tth1")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("th2", "torch_off", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tth2")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts()[0].outcome)
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts()[1].outcome)

        h.adapter.torchReadState = TorchStateReading.Unknown("no callback")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("th3", "torch_on", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tth3")
        h.pump()
        assertEquals(ReceiptOutcome.UNVERIFIED, h.receipts()[2].outcome)
        assertNotNull(h.receipts()[2].proofBn)
        assertNull(h.receipts()[2].failureReasonBn)

        h.adapter.hasTorch = false
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("th4", "torch_on", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tth4")
        h.pump()
        assertEquals(ReceiptOutcome.FAILED, h.receipts()[3].outcome)
    }

    @Test
    fun `volume tools verify one-step changes, mute-then-up restore, already-max, already-zero, and mismatch unverified`() {
        val h = createHarness()
        h.adapter.volumeReading = VolumeReading.Available(VolumeState(current = 6, max = 15))

        // Mute from 6 -> 0 (remembered = 6)
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("v1", "volume_mute", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tv1")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().last().outcome)
        assertEquals(0, h.adapter.setVolumeCalls.last())

        // Volume up immediately after mute -> restores 6 + 1 = 7
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("v2", "volume_up", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tv2")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().last().outcome)
        assertEquals(7, h.adapter.setVolumeCalls.last())

        // Volume down from 7 -> 6
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("v3", "volume_down", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tv3")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().last().outcome)
        assertEquals(6, h.adapter.setVolumeCalls.last())

        // Already at max -> VERIFIED without modifying
        h.adapter.volumeReading = VolumeReading.Available(VolumeState(current = 15, max = 15))
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("v4", "volume_up", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tv4")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().last().outcome)
        assertTrue(h.receipts().last().proofBn!!.contains("সর্বোচ্চ"))

        // Already at 0 -> VERIFIED
        h.adapter.volumeReading = VolumeReading.Available(VolumeState(current = 0, max = 15))
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("v5", "volume_mute", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tv5")
        h.pump()
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts().last().outcome)

        // Mismatch readback after set -> UNVERIFIED
        h.adapter.volumeReading = VolumeReading.Available(VolumeState(current = 5, max = 15))
        h.adapter.volumeAfterSetReading = VolumeReading.Available(VolumeState(current = 5, max = 15))
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("v6", "volume_up", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tv6")
        h.pump()
        assertEquals(ReceiptOutcome.UNVERIFIED, h.receipts().last().outcome)
    }

    @Test
    fun `open_app reports UNVERIFIED on dispatch, FAILED on zero match, FAILED without launch on ambiguous`() {
        val h = createHarness()
        h.adapter.appResolutionByKey["gallery"] = AppResolutionResult.Ambiguous("gallery", listOf("Gallery", "Photos"))
        h.adapter.appResolutionByKey["messenger"] = AppResolutionResult.NotFound("messenger")

        h.bus.publish(JarvisEvent.ToolProposed(testProposal("o1", "open_app", mapOf("app" to "facebook"), "r", ProposalSource.L0), FenceLevel.SAFE), "to1")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("o2", "open_app", mapOf("app" to "messenger"), "r", ProposalSource.L0), FenceLevel.SAFE), "to2")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("o3", "open_app", mapOf("app" to "gallery"), "r", ProposalSource.L0), FenceLevel.SAFE), "to3")
        h.pump()

        assertEquals(1, h.adapter.launchCalls.size)
        assertEquals("com.facebook.katana", h.adapter.launchCalls.single().packageName)

        assertEquals(ReceiptOutcome.UNVERIFIED, h.receipts()[0].outcome)
        assertNotNull(h.receipts()[0].proofBn)
        assertNull(h.receipts()[0].failureReasonBn)

        assertEquals(ReceiptOutcome.FAILED, h.receipts()[1].outcome)
        assertTrue(h.receipts()[1].failureReasonBn!!.contains("messenger"))

        assertEquals(ReceiptOutcome.FAILED, h.receipts()[2].outcome)
    }

    // ---- Locked Phone, Queue Limit, Unlock, Expiry & Stop ----

    @Test
    fun `locked phone executes safe info tools, refuses open_app, holds torch and volume FIFO up to 3 and executes on unlock`() {
        val h = createHarness()
        h.adapter.locked = true

        // Safe info tool runs immediately
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("lk1", "tell_time", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "tlk1")
        // open_app refused immediately
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("lk2", "open_app", mapOf("app" to "facebook"), "r", ProposalSource.L0), FenceLevel.SAFE), "tlk2")
        // Hold 3 FIFO items, 4th refused
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("h1", "torch_on", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "th1")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("h2", "volume_up", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "th2")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("h3", "volume_down", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "th3")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("h4", "torch_off", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "th4")
        h.pump()

        assertEquals(6, h.receipts().size)
        assertEquals(ReceiptOutcome.VERIFIED, h.receipts()[0].outcome)
        assertEquals(ReceiptOutcome.REFUSED, h.receipts()[1].outcome)
        assertEquals(ReceiptOutcome.HELD_LOCKED, h.receipts()[2].outcome)
        assertEquals(ReceiptOutcome.HELD_LOCKED, h.receipts()[3].outcome)
        assertEquals(ReceiptOutcome.HELD_LOCKED, h.receipts()[4].outcome)
        assertEquals(ReceiptOutcome.REFUSED, h.receipts()[5].outcome)

        // Unlock after 20s (< 60s) -> executes h1, h2, h3 in order with same proposalId + turnId
        h.scope.testScheduler.advanceTimeBy(20_000L)
        h.adapter.simulateUnlock()
        h.pump()

        assertEquals(9, h.receipts().size)
        val finals = h.events
            .mapNotNull { env -> (env.event as? JarvisEvent.ToolFinished)?.let { env.turnId to it.receipt } }
            .takeLast(3)
        assertEquals("h1", finals[0].second.proposalId)
        assertEquals("th1", finals[0].first)
        assertEquals(ReceiptOutcome.VERIFIED, finals[0].second.outcome)

        assertEquals("h2", finals[1].second.proposalId)
        assertEquals("th2", finals[1].first)
        assertEquals(ReceiptOutcome.VERIFIED, finals[1].second.outcome)

        assertEquals("h3", finals[2].second.proposalId)
        assertEquals("th3", finals[2].first)
        assertEquals(ReceiptOutcome.VERIFIED, finals[2].second.outcome)
    }

    @Test
    fun `held locked command expires cleanly at 60000ms without executing`() {
        val h = createHarness()
        h.adapter.locked = true

        h.bus.publish(JarvisEvent.ToolProposed(testProposal("hx1", "torch_on", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "thx1")
        h.pump()
        assertEquals(ReceiptOutcome.HELD_LOCKED, h.receipts().single().outcome)

        h.scope.testScheduler.advanceTimeBy(60_000L)
        h.pump()

        assertEquals(2, h.receipts().size)
        val expired = h.receipts().last()
        assertEquals("hx1", expired.proposalId)
        assertEquals(ReceiptOutcome.EXPIRED, expired.outcome)
        assertEquals(false, h.adapter.actualTorchOn)

        // Later unlock must not execute expired held command
        h.adapter.simulateUnlock()
        h.pump()
        assertEquals(2, h.receipts().size)
        assertEquals(false, h.adapter.actualTorchOn)
    }

    @Test
    fun `stop cancels pending confirmation, held command, pre-cancelled turn, and running work honestly`() {
        val startedGate = CompletableDeferred<Unit>()
        val holdCompletion = CompletableDeferred<Unit>()
        val slowTool = ToolDefinition("slow_tool", FenceLevel.SAFE) { _, ctx ->
            startedGate.complete(Unit)
            holdCompletion.await()
            ctx.markIrreversibleStepDispatched()
            ToolExecutionOutcome.Verified("done")
        }
        val confirmTool = ToolDefinition("confirm_tool", FenceLevel.CONFIRM) { _, _ ->
            ToolExecutionOutcome.Verified("done")
        }
        val h = createHarness(extraDefinitions = listOf(slowTool, confirmTool))

        // 1. Pre-cancelled turn
        h.bus.publish(JarvisEvent.TurnCancelled(com.hadi.jarvis.companion.core.CancelReason.STOP), "pre-cancel")
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("p-pre", "tell_time", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "pre-cancel")
        h.pump()
        assertEquals(ReceiptOutcome.STOPPED, h.receipts().single().outcome)

        // 2. Pending confirmation cancelled by StopTriggered
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("p-conf", "confirm_tool", emptyMap(), "r", ProposalSource.L0), FenceLevel.CONFIRM), "t-conf")
        h.pump()
        h.bus.publish(JarvisEvent.StopTriggered, "t-conf")
        h.pump()
        val confReceipt = h.receipts().last()
        assertEquals("p-conf", confReceipt.proposalId)
        assertEquals(ReceiptOutcome.STOPPED, confReceipt.outcome)

        // 3. Held command cancelled by StopTriggered
        h.adapter.locked = true
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("p-held", "torch_on", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "t-held")
        h.pump()
        assertEquals(ReceiptOutcome.HELD_LOCKED, h.receipts().last().outcome)
        h.bus.publish(JarvisEvent.StopTriggered, null)
        h.pump()
        val heldStopped = h.receipts().last()
        assertEquals("p-held", heldStopped.proposalId)
        assertEquals(ReceiptOutcome.STOPPED, heldStopped.outcome)
        h.adapter.simulateUnlock()
        h.pump()
        assertEquals(false, h.adapter.actualTorchOn)

        // 4. Running cancellable tool stopped mid-flight -> single STOPPED receipt
        h.adapter.locked = false
        h.bus.publish(JarvisEvent.ToolProposed(testProposal("p-run", "slow_tool", emptyMap(), "r", ProposalSource.L0), FenceLevel.SAFE), "t-run")
        h.pump()
        assertTrue(startedGate.isCompleted)
        h.bus.publish(JarvisEvent.TurnCancelled(com.hadi.jarvis.companion.core.CancelReason.STOP), "t-run")
        h.pump()
        holdCompletion.complete(Unit)
        h.pump()
        val runReceipts = h.receipts().filter { it.proposalId == "p-run" }
        assertEquals(1, runReceipts.size)
        assertEquals(ReceiptOutcome.STOPPED, runReceipts.single().outcome)
    }

    @Test
    fun `capability list reflects real adapter state and never claims opens-panel`() {
        val h = createHarness()
        h.adapter.hasTorch = false
        h.adapter.batteryReading = BatteryReading.Unavailable("broken")
        h.adapter.volumeReading = VolumeReading.Unavailable("fixed")
        h.adapter.appResolutionByKey.clear()

        val caps = h.executor.capabilities().associateBy { it.tool }
        assertEquals(9, caps.size)
        assertTrue(caps.values.none { it.status == CapabilityStatus.OPENS_PANEL })
        assertEquals(CapabilityStatus.CAN_DO, caps[FrozenToolSpec.TOOL_TELL_TIME]?.status)
        assertEquals(CapabilityStatus.CAN_DO, caps[FrozenToolSpec.TOOL_TELL_DATE]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_TELL_BATTERY]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_TORCH_ON]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_TORCH_OFF]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_VOLUME_UP]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_VOLUME_DOWN]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_VOLUME_MUTE]?.status)
        assertEquals(CapabilityStatus.CANNOT_DO, caps[FrozenToolSpec.TOOL_OPEN_APP]?.status)

        h.adapter.hasTorch = true
        h.adapter.appResolutionByKey["camera"] = AppResolutionResult.SingleMatch(
            LauncherAppCandidate("com.android.camera", "Main", "Camera"),
        )
        val updated = h.executor.capabilities().associateBy { it.tool }
        assertEquals(CapabilityStatus.CAN_DO, updated[FrozenToolSpec.TOOL_TORCH_ON]?.status)
        assertEquals(CapabilityStatus.CAN_DO, updated[FrozenToolSpec.TOOL_OPEN_APP]?.status)
        assertEquals(CapabilityStatus.CAN_DO, updated[FrozenToolSpec.TOOL_OPEN_APP]?.appCapabilities?.get("camera"))
        assertEquals(CapabilityStatus.CANNOT_DO, updated[FrozenToolSpec.TOOL_OPEN_APP]?.appCapabilities?.get("facebook"))
    }

    @Test
    fun `end to end bus flow from typed TranscriptReady through L0, ToolExecutor, and ConversationController`() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val clock = { scope.testScheduler.currentTime }
        val journeyLog = InMemoryJourneyLog()
        val bus = JarvisEventBus(scope, dispatcher, clock, journeyLog)
        val controller = ConversationController(scope, bus, journeyLog, clock)
        val l0 = L0BusAdapter(L0RuleEngine(journeyLog, clock), bus)
        val adapter = FakePhoneAdapter()
        val executor = ToolExecutor(bus, adapter, journeyLog, scope, dispatcher, clock)

        val events = mutableListOf<BusEnvelope>()
        bus.subscribe { events += it }
        controller.attachToBus()
        l0.attachToBus()
        executor.attachToBus()

        // 1. Unlocked safe command -> Idle -> Caption updated with Bengali proof
        bus.publish(JarvisEvent.TranscriptReady("টর্চ জ্বালাও"), turnId = "e2e-1")
        scope.testScheduler.runCurrent()

        assertEquals(JarvisState.Idle, controller.state.value)
        assertTrue(adapter.actualTorchOn)
        val captions = events.mapNotNull { (it.event as? JarvisEvent.CaptionChanged)?.textBn }
        assertTrue(captions.any { it.contains("টর্চ চালু হয়েছে") })

        // 2. Locked volume command -> HELD_LOCKED -> Idle -> unlock -> final receipt updates caption without state error
        adapter.locked = true
        bus.publish(JarvisEvent.TranscriptReady("ভলিউম বাড়াও"), turnId = "e2e-2")
        scope.testScheduler.runCurrent()
        assertEquals(JarvisState.Idle, controller.state.value)
        val heldReceipt = events.mapNotNull { (it.event as? JarvisEvent.ToolFinished)?.receipt }.last()
        assertEquals(ReceiptOutcome.HELD_LOCKED, heldReceipt.outcome)

        adapter.simulateUnlock()
        scope.testScheduler.runCurrent()
        assertEquals(JarvisState.Idle, controller.state.value)
        val finalReceipt = events.mapNotNull { (it.event as? JarvisEvent.ToolFinished)?.receipt }.last()
        assertEquals(heldReceipt.proposalId, finalReceipt.proposalId)
        assertEquals(ReceiptOutcome.VERIFIED, finalReceipt.outcome)
    }
}
