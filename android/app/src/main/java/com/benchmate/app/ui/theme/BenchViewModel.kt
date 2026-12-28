package com.benchmate.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.benchmate.app.data.BenchRepository
import com.benchmate.app.data.LightTriggerRepository
import com.benchmate.app.data.LiveSharpnessState
import com.benchmate.app.data.ScanPipelineResult
import com.benchmate.app.data.VisionPipeline
import com.benchmate.app.data.VoiceController
import com.benchmate.app.domain.VoiceTextNormalizer
import com.benchmate.app.model.ActiveContext
import com.benchmate.app.model.BackendSettings
import com.benchmate.app.model.BenchQuery
import com.benchmate.app.model.ExecutionMode
import com.benchmate.app.model.InventoryItem
import com.benchmate.app.model.LightTriggerConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

sealed interface BenchUiEvent {
    data object TriggerHapticAndCapture : BenchUiEvent
}

class BenchViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val repository = BenchRepository()
    private val lightRepository = LightTriggerRepository(application)
    val visionPipeline = VisionPipeline()
    private val voiceController = VoiceController(application)

    private val _uiState = MutableStateFlow(
        BenchUiState(
            settings = loadSavedSettings(),
            isOpenCvReady = visionPipeline.isOpenCvReady
        )
    )
    val uiState: StateFlow<BenchUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<BenchUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<BenchUiEvent> = _events.asSharedFlow()

    private var lightObserverJob: Job? = null

    init {
        observeVoiceState()
        observeLightSensor()
        initFirebaseStreams()
    }

    private fun observeVoiceState() {
        viewModelScope.launch {
            voiceController.state.collect { voice ->
                _uiState.update { it.copy(voiceState = voice) }
            }
        }
    }

    private fun observeLightSensor() {
        lightObserverJob?.cancel()
        val config = LightTriggerConfig()
        lightObserverJob = viewModelScope.launch {
            lightRepository.observeLightTrigger(config).collect { eval ->
                _uiState.update { it.copy(lightEval = eval) }
                val current = _uiState.value
                if (eval.triggered &&
                    current.handsFreeLightEnabled &&
                    current.selectedTab == BenchTab.BENCH &&
                    !current.isScanning
                ) {
                    _events.tryEmit(BenchUiEvent.TriggerHapticAndCapture)
                }
            }
        }
    }

    private fun initFirebaseStreams() {
        viewModelScope.launch {
            val uid = repository.ensureSignedInUid()
            Log.d(TAG, "Firebase signed in uid=$uid")

            launch {
                repository.observeRepairLogs(uid).collect { logs ->
                    _uiState.update { it.copy(repairLogs = logs) }
                }
            }
            launch {
                repository.observeInventory(uid).collect { items ->
                    _uiState.update { it.copy(inventory = items) }
                }
            }
        }
    }

    fun selectTab(tab: BenchTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onSharpnessUpdated(sharpness: LiveSharpnessState) {
        _uiState.update { it.copy(sharpness = sharpness) }
    }

    fun setHandsFreeLightEnabled(enabled: Boolean) {
        _uiState.update { it.copy(handsFreeLightEnabled = enabled) }
    }

    fun clearActiveContext() {
        _uiState.update {
            it.copy(
                activeContext = ActiveContext(),
                scanMessage = "Contesto attivo azzerato."
            )
        }
    }

    fun onQuestionChanged(text: String) {
        _uiState.update { it.copy(questionInput = text, queryError = null) }
    }

    fun startCaptureState() {
        _uiState.update {
            it.copy(
                isScanning = true,
                scanMessage = "Acquisizione e analisi OpenCV + OCR..."
            )
        }
    }

    fun onCaptureError(message: String) {
        _uiState.update {
            it.copy(
                isScanning = false,
                scanMessage = "Errore scatto: $message"
            )
        }
    }

    fun processCapturedBitmap(
        bitmap: Bitmap,
        rotationDegrees: Int,
        autoStartVoiceAfterScan: Boolean = false
    ) {
        viewModelScope.launch {
            try {
                when (val result = visionPipeline.processCapturedFrame(bitmap, rotationDegrees)) {
                    is ScanPipelineResult.SharpSuccess -> {
                        val updatedContext = if (result.activeContext.isActive) {
                            result.activeContext
                        } else {
                            _uiState.value.activeContext
                        }
                        val msg = String.format(
                            Locale.US,
                            "NITIDA (var=%.1f, %d ms, %d KB)%s",
                            result.laplacianVariance,
                            result.processingMs,
                            result.jpegBytes.size / 1024,
                            if (result.activeContext.isActive) {
                                " — Rilevato: ${result.activeContext.deviceLabel}"
                            } else {
                                " — Nessun testo chiaro rilevato"
                            }
                        )
                        _uiState.update {
                            it.copy(
                                activeContext = updatedContext,
                                scanMessage = msg,
                                isScanning = false
                            )
                        }
                        if (autoStartVoiceAfterScan) {
                            delay(150L)
                            startVoiceInput(autoSubmit = true)
                        }
                    }

                    is ScanPipelineResult.RejectedBlurry -> {
                        _uiState.update {
                            it.copy(
                                scanMessage = String.format(
                                    Locale.US,
                                    "SCARTATA — SFOCATA (var=%.1f < %.1f). Tieni fermo il telefono e riprova.",
                                    result.laplacianVariance,
                                    result.threshold
                                ),
                                isScanning = false
                            )
                        }
                    }

                    is ScanPipelineResult.Error -> {
                        _uiState.update {
                            it.copy(
                                scanMessage = "Errore analisi: ${result.message}",
                                isScanning = false
                            )
                        }
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    fun startVoiceInput(autoSubmit: Boolean = false) {
        voiceController.startListening { transcript ->
            _uiState.update { it.copy(questionInput = transcript, queryError = null) }
            if (autoSubmit && transcript.isNotBlank()) {
                submitQuestion()
            }
        }
    }

    fun stopVoiceInput() {
        voiceController.stopListening()
    }

    fun stopSpeaking() {
        voiceController.stopSpeaking()
    }

    fun replayLastAnswer() {
        val answer = _uiState.value.lastResponse?.answer ?: return
        voiceController.speak(answer)
    }

    fun submitQuestion() {
        val current = _uiState.value
        val normalized = VoiceTextNormalizer.normalizeQuestion(current.questionInput)
        if (normalized.isBlank() || current.isQuerying) return

        _uiState.update { it.copy(isQuerying = true, queryError = null) }

        viewModelScope.launch {
            runCatching {
                val activeLabel = current.activeContext.deviceLabel.ifBlank { null }
                // Se il dispositivo è già noto, evita di allegare token OCR sporchi che inquinano FAISS
                val cleanOcr = if (activeLabel == null) {
                    current.activeContext.rawOcrText.ifBlank { null }
                } else {
                    null
                }

                val query = BenchQuery(
                    question = normalized,
                    ocrText = cleanOcr,
                    activeContext = activeLabel,
                    tau = current.settings.tau
                )
                repository.submitQuery(query, current.settings, saveToRepairLog = true)
            }.onSuccess { response ->
                _uiState.update {
                    it.copy(
                        isQuerying = false,
                        lastResponse = response,
                        queryError = null
                    )
                }
                voiceController.speak(response.answer)
            }.onFailure { err ->
                Log.e(TAG, "Query failed", err)
                _uiState.update {
                    it.copy(
                        isQuerying = false,
                        queryError = err.message ?: "Errore sconosciuto durante la query."
                    )
                }
            }
        }
    }

    // --- Settings ---

    fun updateEdgeBaseUrl(url: String) {
        updateSettings { it.copy(edgeBaseUrl = url) }
    }

    fun updateCloudRunBaseUrl(url: String) {
        updateSettings { it.copy(cloudRunBaseUrl = url) }
    }

    fun updateTau(tau: Float) {
        val clamped = tau.coerceIn(0.30f, 0.95f)
        updateSettings { it.copy(tau = clamped) }
    }

    fun updateExecutionMode(mode: ExecutionMode) {
        updateSettings { it.copy(executionMode = mode) }
    }

    fun pingEdge() {
        val settings = _uiState.value.settings
        _uiState.update { it.copy(isCheckingHealth = true) }
        viewModelScope.launch {
            val status = repository.checkEdgeHealth(settings)
            _uiState.update { it.copy(edgeHealth = status, isCheckingHealth = false) }
        }
    }

    fun pingCloudRun() {
        val settings = _uiState.value.settings
        _uiState.update { it.copy(isCheckingHealth = true) }
        viewModelScope.launch {
            val status = repository.checkCloudRunHealth(settings)
            _uiState.update { it.copy(cloudHealth = status, isCheckingHealth = false) }
        }
    }

    // --- Inventory ---

    fun addOrUpdateInventoryItem(name: String, category: String, quantity: Int) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.upsertInventoryItem(
                InventoryItem(
                    name = trimmed,
                    category = category.trim().ifEmpty { "Component" },
                    quantity = quantity.coerceAtLeast(0)
                )
            )
        }
    }

    fun adjustInventoryQuantity(item: InventoryItem, delta: Int) {
        val nextQty = (item.quantity + delta).coerceAtLeast(0)
        viewModelScope.launch {
            repository.upsertInventoryItem(item.copy(quantity = nextQty))
        }
    }

    private fun updateSettings(transform: (BackendSettings) -> BackendSettings) {
        _uiState.update { state ->
            val updated = transform(state.settings)
            saveSettings(updated)
            state.copy(settings = updated)
        }
    }

    private fun loadSavedSettings(): BackendSettings {
        val edgeUrl = prefs.getString(KEY_EDGE_URL, BackendSettings.DEFAULT_EDGE_URL)
            ?: BackendSettings.DEFAULT_EDGE_URL
        val cloudUrl = prefs.getString(KEY_CLOUD_URL, BackendSettings.DEFAULT_CLOUD_RUN_URL)
            ?: BackendSettings.DEFAULT_CLOUD_RUN_URL
        val tau = prefs.getFloat(KEY_TAU, BenchQuery.DEFAULT_TAU).coerceIn(0.30f, 0.95f)
        val modeName = prefs.getString(KEY_MODE, ExecutionMode.AUTO_3TIER.name)
        val mode = ExecutionMode.entries.firstOrNull { it.name == modeName }
            ?: ExecutionMode.AUTO_3TIER

        return BackendSettings(
            edgeBaseUrl = edgeUrl,
            cloudRunBaseUrl = cloudUrl,
            tau = tau,
            executionMode = mode
        )
    }

    private fun saveSettings(settings: BackendSettings) {
        prefs.edit()
            .putString(KEY_EDGE_URL, settings.edgeBaseUrl)
            .putString(KEY_CLOUD_URL, settings.cloudRunBaseUrl)
            .putFloat(KEY_TAU, settings.tau)
            .putString(KEY_MODE, settings.executionMode.name)
            .apply()
    }

    override fun onCleared() {
        super.onCleared()
        lightObserverJob?.cancel()
        visionPipeline.close()
        voiceController.release()
    }

    companion object {
        private const val TAG = "BenchViewModel"
        private const val PREFS_NAME = "benchmate_settings"
        private const val KEY_EDGE_URL = "edge_url"
        private const val KEY_CLOUD_URL = "cloud_url"
        private const val KEY_TAU = "tau"
        private const val KEY_MODE = "execution_mode"
    }
}
