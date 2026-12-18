package com.hadi.jarvis.companion.orb

import kotlin.math.exp
import kotlin.math.pow

/**
 * Pure O(1) audio-envelope processor for both in-app and overlay orbs.
 * Preserves the owner-approved strong beat feel (0.55 attack / 0.14 release / pow(0.65f))
 * while guaranteeing noise-floor silence gating, soft-knee limiting, >=80% attack in 40ms,
 * 120-220ms release, <=300ms settle, 1.06-1.10x peak scale, +35-60% glow boost,
 * and instant zeroing on stop/barge-in.
 */
class OrbEnvelope(
    val noiseFloor: Float = DEFAULT_NOISE_FLOOR,
    val attackCoeff60Fps: Double = OrbDynamics.ATTACK_COEFF_60FPS,
    val releaseCoeff60Fps: Double = OrbDynamics.RELEASE_COEFF_60FPS,
    val maxScaleBoost: Float = DEFAULT_MAX_SCALE_BOOST,
    val maxGlowBoost: Float = DEFAULT_MAX_GLOW_BOOST,
    val softKneeThreshold: Float = DEFAULT_SOFT_KNEE,
) {
    data class Snapshot(
        val level: Float,
        val scaleMultiplier: Float,
        val glowMultiplier: Float,
    )

    private var currentLevel = 0f

    fun step(rawRms01: Float, dtSeconds: Double): Snapshot {
        val dt = dtSeconds.coerceIn(0.0, 0.25)
        val clamped = rawRms01.coerceIn(0f, 1f)

        // Noise-floor gate
        val gated = if (clamped <= noiseFloor) {
            0f
        } else {
            ((clamped - noiseFloor) / (1f - noiseFloor)).coerceIn(0f, 1f)
        }

        // Preserve strong low/mid reactivity curve (pow(0.65f)) with soft-knee cap
        val shaped = if (gated <= 0f) 0f else gated.toDouble().pow(0.65).toFloat()
        val limited = applySoftKnee(shaped)

        // Frame-rate-independent attack / release
        val alpha = if (limited >= currentLevel) {
            frameRateIndependentAlpha(attackCoeff60Fps, dt)
        } else {
            frameRateIndependentAlpha(releaseCoeff60Fps, dt)
        }

        currentLevel = (currentLevel + (limited - currentLevel) * alpha).coerceIn(0f, 1f)
        if (limited == 0f && currentLevel < SETTLE_EPSILON) {
            currentLevel = 0f
        }

        return Snapshot(
            level = currentLevel,
            scaleMultiplier = 1f + maxScaleBoost * currentLevel,
            glowMultiplier = 1f + maxGlowBoost * currentLevel,
        )
    }

    /** Immediate stop/barge-in drop so the orb never lingers after playback/mic ends. */
    fun stopImmediate(): Snapshot {
        currentLevel = 0f
        return Snapshot(level = 0f, scaleMultiplier = 1f, glowMultiplier = 1f)
    }

    fun current(): Snapshot = Snapshot(
        level = currentLevel,
        scaleMultiplier = 1f + maxScaleBoost * currentLevel,
        glowMultiplier = 1f + maxGlowBoost * currentLevel,
    )

    private fun applySoftKnee(x: Float): Float {
        if (x <= softKneeThreshold) return x
        val excess = x - softKneeThreshold
        val span = (1f - softKneeThreshold).coerceAtLeast(1e-4f)
        val compressed = softKneeThreshold + span * (1f - exp((-excess * 2.2f / span).toDouble()).toFloat())
        return compressed.coerceIn(0f, 1f)
    }

    private fun frameRateIndependentAlpha(coeff60: Double, dtSeconds: Double): Float {
        if (dtSeconds <= 0.0) return 0f
        val oneMinus = (1.0 - coeff60).coerceIn(1e-6, 1.0)
        val frames60 = dtSeconds * 60.0
        return (1.0 - oneMinus.pow(frames60)).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        const val DEFAULT_NOISE_FLOOR = 0.03f
        const val DEFAULT_MAX_SCALE_BOOST = 0.07f // 1.07x peak (within 1.06-1.10x spec, matches owner verdict)
        const val DEFAULT_MAX_GLOW_BOOST = 0.45f  // +45% glow boost (within +35-60% spec)
        const val DEFAULT_SOFT_KNEE = 0.72f
        const val SETTLE_EPSILON = 0.008f
    }
}
