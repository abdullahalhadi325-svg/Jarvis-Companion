package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.core.EngineDiagnosticSnapshot
import com.hadi.jarvis.companion.core.EngineId
import kotlinx.coroutines.flow.StateFlow

interface EngineHealthHost {
    val diagnostics: StateFlow<EngineDiagnosticSnapshot>
    val statusNotice: StateFlow<String?>
    val testToneStatus: StateFlow<String?>
    val testToneRunning: StateFlow<Boolean>
    val engineActionStatus: StateFlow<String?>

    fun refreshDiagnostics()
    fun dismissSafeModeNotice()
    fun retryQuarantinedEngine(engineId: EngineId)
    fun playTestTone()
    fun runEngineSelfTest(engineId: EngineId)
}

interface EngineHealthHostProvider {
    val engineHealthHost: EngineHealthHost
}
