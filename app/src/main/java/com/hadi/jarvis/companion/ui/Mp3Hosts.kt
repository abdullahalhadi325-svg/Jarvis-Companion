package com.hadi.jarvis.companion.ui

import com.hadi.jarvis.companion.core.AuditEntry
import com.hadi.jarvis.companion.core.AuditKind
import com.hadi.jarvis.companion.core.LayerId
import com.hadi.jarvis.companion.core.LayerState
import kotlinx.coroutines.flow.StateFlow

data class WizardStepUi(
    val id: String,
    val title: String,
    val plainReason: String,
    val settingsHint: String,
    val statusLabel: String,
    val isGranted: Boolean,
    val actionLabel: String,
    val optional: Boolean = true,
    val isManualCheck: Boolean = false,
)

interface LayersHost {
    val layers: StateFlow<List<LayerState>>
    fun setLayerEnabled(id: LayerId, enabled: Boolean)
    fun refresh()
}

interface LayersHostProvider {
    val layersHost: LayersHost
}

interface PermissionWizardHost {
    val steps: StateFlow<List<WizardStepUi>>
    val feedbackMessage: StateFlow<String?> get() = kotlinx.coroutines.flow.MutableStateFlow(null)
    fun refresh()
    fun openStepSettings(stepId: String)
    fun openAppDetails() {}
    fun dismissFeedback() {}
}

interface PermissionWizardHostProvider {
    val permissionWizardHost: PermissionWizardHost
}

interface ActivityLogHost {
    val entries: StateFlow<List<AuditEntry>>
    fun refresh(filterKind: AuditKind? = null)
    fun deleteAllConfirmed()
}

interface ActivityLogHostProvider {
    val activityLogHost: ActivityLogHost
}

data class LayerConsoleCardUi(
    val id: LayerId,
    val title: String,
    val subtitle: String,
    val enabled: Boolean,
    val available: Boolean,
    val unavailableReason: String?,
    val statusSummary: String,
    val detailLines: List<String>,
    val primaryActionLabel: String? = null,
    val secondaryActionLabel: String? = null,
    val dangerActionLabel: String? = null,
)

interface Mp3ConsoleHost {
    val cards: StateFlow<List<LayerConsoleCardUi>>
    val feedbackBanner: StateFlow<String?>
    fun refresh()
    fun runAction(layerId: LayerId, actionSlot: String)
    fun dismissFeedback()
}

interface Mp3ConsoleHostProvider {
    val mp3ConsoleHost: Mp3ConsoleHost
}
