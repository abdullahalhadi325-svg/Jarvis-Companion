package com.hadi.jarvis.companion.speech

interface WakeServiceCallbacks {
    fun onServiceStarting(tNano: Long)
    fun onServiceListeningReady(coldLoad: Boolean, loadTimeMs: Double, threshold: Float, tNano: Long)
    fun onThresholdRecreating(targetThreshold: Float)
    fun onThresholdUpdatedWhileListening(oldThreshold: Float, newThreshold: Float, tNano: Long)
    fun onServiceStoppedByUser(reason: String, tNano: Long)
    fun onServiceDiedUnexpectedly(reason: String, tNano: Long)
    fun onWakeDetected(rawNanoTime: Long, score: Float?)
    fun onWakeError(reason: String)
}

interface WakeListeningController {
    val isListening: Boolean
    val isStarting: Boolean
    fun registerCallbacks(callbacks: WakeServiceCallbacks)
    fun unregisterCallbacks(callbacks: WakeServiceCallbacks)
    fun startKwsListening(
        threshold: Float,
        onStarted: (Result<Unit>) -> Unit,
        onRuntimeFailure: (String) -> Unit,
    )
    fun updateThresholdWhileListening(newThreshold: Float, onResult: (Result<Unit>) -> Unit)
    fun stopKwsListening(expectedGeneration: Long = -1L, onComplete: () -> Unit = {})
    fun currentWakeGeneration(): Long
    fun reportServiceStartingFromPlatform(tNano: Long)
    fun reportServiceStoppedByUserFromPlatform(reason: String, tNano: Long)
    fun reportServiceDiedFromPlatform(reason: String, tNano: Long)
    fun reportServiceStartError(reason: String)
}

interface WakeListeningControllerProvider {
    val wakeListeningController: WakeListeningController
}
