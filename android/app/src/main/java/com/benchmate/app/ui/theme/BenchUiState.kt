package com.benchmate.app.ui

import com.benchmate.app.data.LiveSharpnessState
import com.benchmate.app.data.VoiceUiState
import com.benchmate.app.domain.LightTriggerEvaluation
import com.benchmate.app.domain.LightTriggerState
import com.benchmate.app.model.ActiveContext
import com.benchmate.app.model.BackendSettings
import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.HealthStatus
import com.benchmate.app.model.InventoryItem
import com.benchmate.app.model.RepairLogEntry

enum class BenchTab(val label: String, val iconGlyph: String) {
    BENCH("Banco", "📷"),
    HISTORY("Storico", "📋"),
    SETTINGS("Impostazioni", "⚙️")
}

data class BenchUiState(
    val selectedTab: BenchTab = BenchTab.BENCH,
    val settings: BackendSettings = BackendSettings(),
    val handsFreeLightEnabled: Boolean = true,
    val lightEval: LightTriggerEvaluation = LightTriggerEvaluation(
        currentLux = 0f,
        baselineLux = 0f,
        state = LightTriggerState.CALIBRATING
    ),
    val sharpness: LiveSharpnessState = LiveSharpnessState(),
    val isOpenCvReady: Boolean = false,
    val activeContext: ActiveContext = ActiveContext(),
    val isScanning: Boolean = false,
    val scanMessage: String = "Inquadra la scheda e premi Scansiona (o passa la mano).",
    val questionInput: String = "",
    val voiceState: VoiceUiState = VoiceUiState(),
    val isQuerying: Boolean = false,
    val lastResponse: BenchResponse? = null,
    val queryError: String? = null,
    val edgeHealth: HealthStatus? = null,
    val cloudHealth: HealthStatus? = null,
    val isCheckingHealth: Boolean = false,
    val repairLogs: List<RepairLogEntry> = emptyList(),
    val inventory: List<InventoryItem> = emptyList()
)