package com.hadi.jarvis.companion.tools

import com.hadi.jarvis.companion.core.FenceLevel
import com.hadi.jarvis.companion.phone.AppLaunchResult
import com.hadi.jarvis.companion.phone.AppResolutionResult
import com.hadi.jarvis.companion.phone.BatteryReading
import com.hadi.jarvis.companion.phone.PhoneServiceAdapter
import com.hadi.jarvis.companion.phone.TorchCommandResult
import com.hadi.jarvis.companion.phone.TorchStateReading
import com.hadi.jarvis.companion.phone.VolumeReading
import com.hadi.jarvis.companion.phone.VolumeSetResult

/**
 * Production runner implementing the 9 frozen SAFE tools solely through [PhoneServiceAdapter].
 * Contains zero Android framework calls.
 */
class PhoneToolRunner(
    private val phoneAdapter: PhoneServiceAdapter,
) {
    private val volumeLock = Any()
    private var preMuteVolumeLevel: Int? = null

    fun createFrozenRegistry(): ToolRegistry = ToolRegistry(
        listOf(
            ToolDefinition(
                name = FrozenToolSpec.TOOL_TELL_TIME,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.EXECUTE_WHEN_LOCKED,
            ) { _, _ -> executeTellTime() },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_TELL_DATE,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.EXECUTE_WHEN_LOCKED,
            ) { _, _ -> executeTellDate() },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_TELL_BATTERY,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.EXECUTE_WHEN_LOCKED,
            ) { _, _ -> executeTellBattery() },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_TORCH_ON,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.HOLD_WHEN_LOCKED,
            ) { _, ctx -> executeTorch(targetOn = true, context = ctx) },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_TORCH_OFF,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.HOLD_WHEN_LOCKED,
            ) { _, ctx -> executeTorch(targetOn = false, context = ctx) },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_VOLUME_UP,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.HOLD_WHEN_LOCKED,
            ) { _, ctx -> executeVolumeUp(ctx) },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_VOLUME_DOWN,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.HOLD_WHEN_LOCKED,
            ) { _, ctx -> executeVolumeDown(ctx) },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_VOLUME_MUTE,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.NO_PARAMS,
                lockBehavior = LockBehavior.HOLD_WHEN_LOCKED,
            ) { _, ctx -> executeVolumeMute(ctx) },
            ToolDefinition(
                name = FrozenToolSpec.TOOL_OPEN_APP,
                fence = FenceLevel.SAFE,
                paramSpec = ParamSpec.SINGLE_APP_KEY,
                lockBehavior = LockBehavior.REFUSE_WHEN_LOCKED,
            ) { params, ctx -> executeOpenApp(params["app"].orEmpty(), ctx) },
        ),
    )

    fun capabilities(): List<ToolCapability> {
        val hasTorch = runCatching { phoneAdapter.hasTorchHardware() }.getOrDefault(false)
        val batteryReading = runCatching { phoneAdapter.readBatteryPercentage() }
            .getOrElse { BatteryReading.Unavailable("ব্যাটারির তথ্য পড়া যায়নি।") }
        val batteryOk = batteryReading is BatteryReading.Available && batteryReading.percentage in 0..100
        val volumeReading = runCatching { phoneAdapter.readMediaVolume() }
            .getOrElse { VolumeReading.Unavailable("মিডিয়া ভলিউম পাওয়া যায়নি।") }
        val volumeOk = volumeReading is VolumeReading.Available && volumeReading.state.max > 0

        val appCapMap = linkedMapOf<String, CapabilityStatus>()
        for (appKey in FrozenToolSpec.FROZEN_APP_KEYS) {
            val res = runCatching { phoneAdapter.resolveLauncherApp(appKey) }
                .getOrElse { AppResolutionResult.NotFound(appKey) }
            appCapMap[appKey] = if (res is AppResolutionResult.SingleMatch) {
                CapabilityStatus.CAN_DO
            } else {
                CapabilityStatus.CANNOT_DO
            }
        }
        val anyAppResolvable = appCapMap.values.any { it == CapabilityStatus.CAN_DO }

        return listOf(
            ToolCapability(
                tool = FrozenToolSpec.TOOL_TELL_TIME,
                fence = FenceLevel.SAFE,
                status = CapabilityStatus.CAN_DO,
                reasonBn = "সিস্টেম ঘড়ি থেকে সময় জানানো যাবে।",
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_TELL_DATE,
                fence = FenceLevel.SAFE,
                status = CapabilityStatus.CAN_DO,
                reasonBn = "সিস্টেম ঘড়ি থেকে তারিখ জানানো যাবে।",
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_TELL_BATTERY,
                fence = FenceLevel.SAFE,
                status = if (batteryOk) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (batteryOk) {
                    "ব্যাটারির শতাংশ পড়া যাবে।"
                } else {
                    "ব্যাটারির সঠিক তথ্য পাওয়া যাচ্ছে না।"
                },
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_TORCH_ON,
                fence = FenceLevel.SAFE,
                status = if (hasTorch) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (hasTorch) {
                    "টর্চ চালু করে অবস্থা যাচাই করা যাবে।"
                } else {
                    "এই ডিভাইসে ফ্ল্যাশলাইট হার্ডওয়্যার নেই।"
                },
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_TORCH_OFF,
                fence = FenceLevel.SAFE,
                status = if (hasTorch) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (hasTorch) {
                    "টর্চ বন্ধ করে অবস্থা যাচাই করা যাবে।"
                } else {
                    "এই ডিভাইসে ফ্ল্যাশলাইট হার্ডওয়্যার নেই।"
                },
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_VOLUME_UP,
                fence = FenceLevel.SAFE,
                status = if (volumeOk) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (volumeOk) {
                    "মিডিয়া ভলিউম বাড়ানো যাবে।"
                } else {
                    "মিডিয়া ভলিউম নিয়ন্ত্রণ উপলব্ধ নয়।"
                },
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_VOLUME_DOWN,
                fence = FenceLevel.SAFE,
                status = if (volumeOk) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (volumeOk) {
                    "মিডিয়া ভলিউম কমানো যাবে।"
                } else {
                    "মিডিয়া ভলিউম নিয়ন্ত্রণ উপলব্ধ নয়।"
                },
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_VOLUME_MUTE,
                fence = FenceLevel.SAFE,
                status = if (volumeOk) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (volumeOk) {
                    "মিডিয়া ভলিউম মিউট করা যাবে।"
                } else {
                    "মিডিয়া ভলিউম নিয়ন্ত্রণ উপলব্ধ নয়।"
                },
            ),
            ToolCapability(
                tool = FrozenToolSpec.TOOL_OPEN_APP,
                fence = FenceLevel.SAFE,
                status = if (anyAppResolvable) CapabilityStatus.CAN_DO else CapabilityStatus.CANNOT_DO,
                reasonBn = if (anyAppResolvable) {
                    "নির্ধারিত লঞ্চার অ্যাপ খোলার নির্দেশ পাঠানো যাবে।"
                } else {
                    "তালিকাভুক্ত কোনো অ্যাপ খুঁজে পাওয়া যায়নি।"
                },
                appCapabilities = appCapMap,
            ),
        )
    }

    private fun executeTellTime(): ToolExecutionOutcome {
        val clock = phoneAdapter.currentWallClock()
        return ToolExecutionOutcome.Verified(BengaliFormatters.formatTimeBn(clock))
    }

    private fun executeTellDate(): ToolExecutionOutcome {
        val clock = phoneAdapter.currentWallClock()
        return ToolExecutionOutcome.Verified(BengaliFormatters.formatDateBn(clock))
    }

    private fun executeTellBattery(): ToolExecutionOutcome {
        return when (val reading = phoneAdapter.readBatteryPercentage()) {
            is BatteryReading.Available -> {
                if (reading.percentage !in 0..100) {
                    ToolExecutionOutcome.Failed("ব্যাটারির মান সীমার বাইরে থাকায় পড়া যায়নি।")
                } else {
                    ToolExecutionOutcome.Verified(BengaliFormatters.formatBatteryBn(reading.percentage))
                }
            }
            is BatteryReading.Unavailable -> {
                ToolExecutionOutcome.Failed("ব্যাটারির তথ্য পাওয়া যায়নি: ${reading.reason}")
            }
        }
    }

    private fun executeTorch(
        targetOn: Boolean,
        context: ToolExecutionContext,
    ): ToolExecutionOutcome {
        if (!phoneAdapter.hasTorchHardware()) {
            return ToolExecutionOutcome.Failed("এই ফোনে ফ্ল্যাশলাইট হার্ডওয়্যার নেই।")
        }
        context.markIrreversibleStepDispatched()
        when (val cmdResult = phoneAdapter.setTorchEnabled(targetOn)) {
            is TorchCommandResult.NoHardware -> {
                return ToolExecutionOutcome.Failed("এই ফোনে ফ্ল্যাশলাইট হার্ডওয়্যার নেই।")
            }
            is TorchCommandResult.Failed -> {
                val actionBn = if (targetOn) "চালু" else "বন্ধ"
                return ToolExecutionOutcome.Failed("টর্চ $actionBn করা যায়নি: ${cmdResult.reason}")
            }
            TorchCommandResult.Dispatched -> Unit
        }

        return when (val readback = phoneAdapter.readTorchState(expected = targetOn)) {
            is TorchStateReading.Known -> {
                if (readback.isOn == targetOn) {
                    val proof = if (targetOn) {
                        "টর্চ চালু হয়েছে এবং অবস্থা নিশ্চিত করা হয়েছে।"
                    } else {
                        "টর্চ বন্ধ হয়েছে এবং অবস্থা নিশ্চিত করা হয়েছে।"
                    }
                    ToolExecutionOutcome.Verified(proof)
                } else {
                    val actionBn = if (targetOn) "চালু" else "বন্ধ"
                    ToolExecutionOutcome.Unverified(
                        "টর্চ $actionBn করার নির্দেশ পাঠানো হয়েছে, তবে বর্তমান অবস্থা বিপরীত দেখাচ্ছে বলে নিশ্চিত করা যায়নি।",
                    )
                }
            }
            is TorchStateReading.Unknown -> {
                val actionBn = if (targetOn) "চালু" else "বন্ধ"
                ToolExecutionOutcome.Unverified(
                    "টর্চ $actionBn করার নির্দেশ পাঠানো হয়েছে, তবে অবস্থা নিশ্চিত করা যায়নি।",
                )
            }
        }
    }

    private fun executeVolumeUp(context: ToolExecutionContext): ToolExecutionOutcome {
        val beforeReading = phoneAdapter.readMediaVolume()
        if (beforeReading !is VolumeReading.Available || beforeReading.state.max <= 0) {
            return ToolExecutionOutcome.Failed("মিডিয়া ভলিউম পড়া যাচ্ছে না।")
        }

        val before = beforeReading.state.current
        val min = beforeReading.state.min
        val max = beforeReading.state.max

        val rememberedPrev = synchronized(volumeLock) {
            val saved = preMuteVolumeLevel
            preMuteVolumeLevel = null
            saved
        }

        if (before >= max && !(before == 0 && rememberedPrev != null)) {
            val confirmAfter = phoneAdapter.readMediaVolume()
            val afterVal = (confirmAfter as? VolumeReading.Available)?.state?.current
            return if (afterVal != null && afterVal == before) {
                ToolExecutionOutcome.Verified(
                    "ভলিউম আগে থেকেই সর্বোচ্চ (${BengaliFormatters.toBengaliDigits(before)}/${BengaliFormatters.toBengaliDigits(max)}) পর্যায়ে ছিল।",
                )
            } else {
                ToolExecutionOutcome.Unverified(
                    "ভলিউম সর্বোচ্চ পর্যায়ে ছিল (${BengaliFormatters.toBengaliDigits(before)}), তবে পরের মাত্রা নিশ্চিত করা যায়নি।",
                )
            }
        }

        val target = if (before == 0 && rememberedPrev != null) {
            (rememberedPrev + 1).coerceIn(min, max)
        } else {
            (before + 1).coerceIn(min, max)
        }

        context.markIrreversibleStepDispatched()
        when (val setRes = phoneAdapter.setMediaVolume(target)) {
            is VolumeSetResult.Failed -> {
                return ToolExecutionOutcome.Failed("ভলিউম বাড়ানো যায়নি: ${setRes.reason}")
            }
            VolumeSetResult.Applied -> Unit
        }

        val afterReading = phoneAdapter.readMediaVolume()
        if (afterReading !is VolumeReading.Available) {
            return ToolExecutionOutcome.Unverified(
                "ভলিউম ${BengaliFormatters.toBengaliDigits(target)} করার নির্দেশ পাঠানো হয়েছে (আগে ছিল ${BengaliFormatters.toBengaliDigits(before)}), তবে পরের মাত্রা পড়া যায়নি।",
            )
        }

        val after = afterReading.state.current
        return if (after == target) {
            ToolExecutionOutcome.Verified(
                "মিডিয়া ভলিউম ${BengaliFormatters.toBengaliDigits(before)} থেকে ${BengaliFormatters.toBengaliDigits(after)}/${BengaliFormatters.toBengaliDigits(max)} করা হয়েছে।",
            )
        } else {
            ToolExecutionOutcome.Unverified(
                "ভলিউম ${BengaliFormatters.toBengaliDigits(target)} করার চেষ্টা করা হয়েছিল, কিন্তু বর্তমান মাত্রা ${BengaliFormatters.toBengaliDigits(after)}/${BengaliFormatters.toBengaliDigits(max)} দেখাচ্ছে (আগে ছিল ${BengaliFormatters.toBengaliDigits(before)})।",
            )
        }
    }

    private fun executeVolumeDown(context: ToolExecutionContext): ToolExecutionOutcome {
        val beforeReading = phoneAdapter.readMediaVolume()
        if (beforeReading !is VolumeReading.Available || beforeReading.state.max <= 0) {
            return ToolExecutionOutcome.Failed("মিডিয়া ভলিউম পড়া যাচ্ছে না।")
        }

        synchronized(volumeLock) {
            preMuteVolumeLevel = null
        }

        val before = beforeReading.state.current
        val min = beforeReading.state.min
        val max = beforeReading.state.max

        if (before <= min) {
            val confirmAfter = phoneAdapter.readMediaVolume()
            val afterVal = (confirmAfter as? VolumeReading.Available)?.state?.current
            return if (afterVal != null && afterVal == before) {
                ToolExecutionOutcome.Verified(
                    "ভলিউম আগে থেকেই সর্বনিম্ন (${BengaliFormatters.toBengaliDigits(before)}/${BengaliFormatters.toBengaliDigits(max)}) পর্যায়ে ছিল।",
                )
            } else {
                ToolExecutionOutcome.Unverified(
                    "ভলিউম সর্বনিম্ন পর্যায়ে ছিল (${BengaliFormatters.toBengaliDigits(before)}), তবে পরের মাত্রা নিশ্চিত করা যায়নি।",
                )
            }
        }

        val target = (before - 1).coerceIn(min, max)
        context.markIrreversibleStepDispatched()
        when (val setRes = phoneAdapter.setMediaVolume(target)) {
            is VolumeSetResult.Failed -> {
                return ToolExecutionOutcome.Failed("ভলিউম কমানো যায়নি: ${setRes.reason}")
            }
            VolumeSetResult.Applied -> Unit
        }

        val afterReading = phoneAdapter.readMediaVolume()
        if (afterReading !is VolumeReading.Available) {
            return ToolExecutionOutcome.Unverified(
                "ভলিউম ${BengaliFormatters.toBengaliDigits(target)} করার নির্দেশ পাঠানো হয়েছে (আগে ছিল ${BengaliFormatters.toBengaliDigits(before)}), তবে পরের মাত্রা পড়া যায়নি।",
            )
        }

        val after = afterReading.state.current
        return if (after == target) {
            ToolExecutionOutcome.Verified(
                "মিডিয়া ভলিউম ${BengaliFormatters.toBengaliDigits(before)} থেকে ${BengaliFormatters.toBengaliDigits(after)}/${BengaliFormatters.toBengaliDigits(max)} করা হয়েছে।",
            )
        } else {
            ToolExecutionOutcome.Unverified(
                "ভলিউম ${BengaliFormatters.toBengaliDigits(target)} করার চেষ্টা করা হয়েছিল, কিন্তু বর্তমান মাত্রা ${BengaliFormatters.toBengaliDigits(after)}/${BengaliFormatters.toBengaliDigits(max)} দেখাচ্ছে (আগে ছিল ${BengaliFormatters.toBengaliDigits(before)})।",
            )
        }
    }

    private fun executeVolumeMute(context: ToolExecutionContext): ToolExecutionOutcome {
        val beforeReading = phoneAdapter.readMediaVolume()
        if (beforeReading !is VolumeReading.Available || beforeReading.state.max <= 0) {
            return ToolExecutionOutcome.Failed("মিডিয়া ভলিউম পড়া যাচ্ছে না।")
        }

        val before = beforeReading.state.current
        val max = beforeReading.state.max

        if (before == 0) {
            val confirmAfter = phoneAdapter.readMediaVolume()
            val afterVal = (confirmAfter as? VolumeReading.Available)?.state?.current
            return if (afterVal != null && afterVal == 0) {
                ToolExecutionOutcome.Verified("ভলিউম আগে থেকেই ০-তে (মিউট) ছিল।")
            } else {
                ToolExecutionOutcome.Unverified("ভলিউম ০-তে ছিল, তবে পরের মাত্রা নিশ্চিত করা যায়নি।")
            }
        }

        context.markIrreversibleStepDispatched()
        when (val setRes = phoneAdapter.setMediaVolume(0)) {
            is VolumeSetResult.Failed -> {
                return ToolExecutionOutcome.Failed("ভলিউম মিউট করা যায়নি: ${setRes.reason}")
            }
            VolumeSetResult.Applied -> Unit
        }

        val afterReading = phoneAdapter.readMediaVolume()
        if (afterReading !is VolumeReading.Available) {
            synchronized(volumeLock) {
                preMuteVolumeLevel = before
            }
            return ToolExecutionOutcome.Unverified(
                "ভলিউম মিউট করার নির্দেশ পাঠানো হয়েছে (আগে ছিল ${BengaliFormatters.toBengaliDigits(before)}), তবে পরের মাত্রা পড়া যায়নি।",
            )
        }

        val after = afterReading.state.current
        return if (after == 0) {
            synchronized(volumeLock) {
                preMuteVolumeLevel = before
            }
            ToolExecutionOutcome.Verified(
                "মিডিয়া ভলিউম ${BengaliFormatters.toBengaliDigits(before)} থেকে মিউট (০/${BengaliFormatters.toBengaliDigits(max)}) করা হয়েছে।",
            )
        } else {
            ToolExecutionOutcome.Unverified(
                "ভলিউম ০ করার চেষ্টা করা হয়েছিল, কিন্তু বর্তমান মাত্রা ${BengaliFormatters.toBengaliDigits(after)}/${BengaliFormatters.toBengaliDigits(max)} দেখাচ্ছে (আগে ছিল ${BengaliFormatters.toBengaliDigits(before)})।",
            )
        }
    }

    private fun executeOpenApp(
        appKey: String,
        context: ToolExecutionContext,
    ): ToolExecutionOutcome {
        return when (val resolved = phoneAdapter.resolveLauncherApp(appKey)) {
            is AppResolutionResult.NotFound -> {
                ToolExecutionOutcome.Failed("'$appKey' অ্যাপটি ফোনে খুঁজে পাওয়া যায়নি।")
            }
            is AppResolutionResult.Ambiguous -> {
                ToolExecutionOutcome.Failed("'$appKey' নামে একাধিক অ্যাপ পাওয়া গেছে, তাই কোনটি খুলব নিশ্চিত হতে পারিনি।")
            }
            is AppResolutionResult.SingleMatch -> {
                context.markIrreversibleStepDispatched()
                when (val launched = phoneAdapter.launchApp(resolved.app)) {
                    AppLaunchResult.Dispatched -> {
                        ToolExecutionOutcome.Unverified(
                            "'${resolved.app.label}' খোলার নির্দেশ পাঠানো হয়েছে, তবে অ্যাপটি সামনে এসেছে কিনা তা নিশ্চিত করা যায়নি।",
                        )
                    }
                    is AppLaunchResult.Failed -> {
                        ToolExecutionOutcome.Failed("'${resolved.app.label}' খোলা যায়নি: ${launched.reason}")
                    }
                }
            }
        }
    }
}
