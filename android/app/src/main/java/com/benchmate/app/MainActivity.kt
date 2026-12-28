package com.benchmate.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.benchmate.app.data.BenchRepository
import com.benchmate.app.data.LightTriggerRepository
import com.benchmate.app.data.LiveSharpnessState
import com.benchmate.app.data.ScanPipelineResult
import com.benchmate.app.data.VisionPipeline
import com.benchmate.app.data.VoiceController
import com.benchmate.app.domain.LightTriggerEvaluation
import com.benchmate.app.domain.LightTriggerState
import com.benchmate.app.domain.VoiceTextNormalizer
import com.benchmate.app.model.ActiveContext
import com.benchmate.app.model.BackendSettings
import com.benchmate.app.model.BenchQuery
import com.benchmate.app.model.ExecutionMode
import com.benchmate.app.model.LightTriggerConfig
import com.benchmate.app.ui.CameraPreviewPanel
import com.benchmate.app.ui.theme.BenchMateTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Executors
import androidx.compose.foundation.layout.imePadding

private const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BenchMateTheme {
                BenchMateEndToEndTestScreen()
            }
        }
    }
}

@Composable
fun BenchMateEndToEndTestScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val lightRepository = remember { LightTriggerRepository(context) }
    val visionPipeline = remember { VisionPipeline() }
    val voiceController = remember { VoiceController(context) }
    val repository = remember { BenchRepository() }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    val voiceState by voiceController.state.collectAsState()

    val vibrator = remember(context) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        manager.defaultVibrator
    }

    DisposableEffect(Unit) {
        onDispose {
            visionPipeline.close()
            voiceController.release()
            captureExecutor.shutdown()
        }
    }

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    var audioGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    var sharpness by remember { mutableStateOf(LiveSharpnessState()) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var activeContext by remember { mutableStateOf(ActiveContext()) }
    var scanStatus by remember { mutableStateOf("Inquadra la scheda e premi Scansiona (o passa la mano)") }
    var isScanning by remember { mutableStateOf(false) }

    var questionText by remember { mutableStateOf("") }
    var edgeUrlInput by remember { mutableStateOf(BackendSettings.DEFAULT_EDGE_URL) }
    var executionMode by remember { mutableStateOf(ExecutionMode.AUTO_3TIER) }
    var isQuerying by remember { mutableStateOf(false) }
    var healthOutput by remember { mutableStateOf("Health: non ancora verificato") }
    var answerOutput by remember { mutableStateOf("Pronto per inviare una query ai 3 Tier.") }

    var lightEval by remember {
        mutableStateOf(LightTriggerEvaluation(0f, 0f, LightTriggerState.CALIBRATING))
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 37) {
                add(PERMISSION_ACCESS_LOCAL_NETWORK)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        cameraGranted = results[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        audioGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
    }

    fun currentSettings(): BackendSettings = BackendSettings(
        edgeBaseUrl = edgeUrlInput.trim(),
        cloudRunBaseUrl = BackendSettings.DEFAULT_CLOUD_RUN_URL,
        tau = BenchQuery.DEFAULT_TAU,
        executionMode = executionMode
    )

    fun triggerCapture() {
        val capture = imageCapture ?: return
        if (isScanning) return
        isScanning = true
        scanStatus = "Acquisizione e analisi OpenCV + OCR..."

        capture.takePicture(
            captureExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val bitmap = try {
                        image.toBitmap()
                    } finally {
                        image.close()
                    }
                    val rotation = image.imageInfo.rotationDegrees

                    scope.launch {
                        when (val result = visionPipeline.processCapturedFrame(bitmap, rotation)) {
                            is ScanPipelineResult.SharpSuccess -> {
                                if (result.activeContext.isActive) {
                                    activeContext = result.activeContext
                                }
                                scanStatus = String.format(
                                    Locale.US,
                                    "NITIDA (var=%.1f, %d ms, %d KB)\nOCR: %s",
                                    result.laplacianVariance,
                                    result.processingMs,
                                    result.jpegBytes.size / 1024,
                                    result.rawOcrText.ifBlank { "(nessun testo rilevato)" }
                                )
                            }
                            is ScanPipelineResult.RejectedBlurry -> {
                                scanStatus = String.format(
                                    Locale.US,
                                    "SCARTATA — SFOCATA (var=%.1f < %.1f).",
                                    result.laplacianVariance,
                                    result.threshold
                                )
                            }
                            is ScanPipelineResult.Error -> {
                                scanStatus = "Errore: ${result.message}"
                            }
                        }
                        bitmap.recycle()
                        isScanning = false
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("BenchMateCamera", "Image capture failed", exception)
                    scope.launch {
                        scanStatus = "Errore scatto: ${exception.message}"
                        isScanning = false
                    }
                }
            }
        )
    }

    fun submitCurrentQuestion() {
        val normalized = VoiceTextNormalizer.normalizeQuestion(questionText)
        if (normalized.isBlank() || isQuerying) return

        val settings = currentSettings()
        isQuerying = true
        answerOutput = "Invio query (${settings.executionMode.name})..."

        scope.launch {
            runCatching {
                val query = BenchQuery(
                    question = normalized,
                    ocrText = activeContext.rawOcrText.ifBlank { null },
                    activeContext = activeContext.toPromptSummary(),
                    tau = settings.tau
                )
                repository.submitQuery(query, settings, saveToRepairLog = true)
            }.onSuccess { resp ->
                answerOutput = buildString {
                    appendLine(
                        String.format(
                            Locale.US,
                            "[%s / %s] conf=%.2f | RTT=%.0f ms",
                            resp.backendUsed,
                            resp.routeTaken.name,
                            resp.confidence,
                            resp.timingsMs.clientRoundTrip
                        )
                    )
                    appendLine(
                        String.format(
                            Locale.US,
                            "Timings: RAG=%.0f ms | LLM=%.0f ms | Server=%.0f ms",
                            resp.timingsMs.rag,
                            resp.timingsMs.llm,
                            resp.timingsMs.total
                        )
                    )
                    appendLine()
                    appendLine(resp.answer)
                    resp.primarySource?.let { src ->
                        appendLine()
                        append(
                            String.format(
                                Locale.US,
                                "Fonte: %s (pag. %d, score=%.2f)",
                                src.pdf,
                                src.page,
                                src.score
                            )
                        )
                    }
                }
                voiceController.speak(resp.answer)
            }.onFailure { err ->
                Log.e("BenchMateQuery", "Query failed", err)
                answerOutput = "Errore query: ${err.message}"
            }
            isQuerying = false
        }
    }

    LaunchedEffect(Unit) {
        val uid = repository.ensureSignedInUid()
        Log.d("BenchMateAuth", "Signed in uid=$uid")
    }

    LaunchedEffect(lightRepository) {
        val config = LightTriggerConfig()
        lightRepository.observeLightTrigger(config).collect { eval ->
            lightEval = eval
            if (eval.triggered && cameraGranted) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(100L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
                delay(config.retractionDelayMs)
                triggerCapture()
            }
        }
    }

    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "BenchMate — 3-Tier Test",
                style = MaterialTheme.typography.titleLarge
            )

            // Active Context Banner
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (activeContext.isActive) {
                            "Active Context: ${activeContext.deviceLabel}"
                        } else {
                            "Active Context: Nessuna scheda rilevata"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (activeContext.ocrKeywords.isNotEmpty()) {
                        Text(
                            text = "Keywords: ${activeContext.ocrKeywords.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (cameraGranted) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    CameraPreviewPanel(
                        visionPipeline = visionPipeline,
                        onSharpnessUpdate = { sharpness = it },
                        onImageCaptureReady = { imageCapture = it },
                        modifier = Modifier.fillMaxSize()
                    )

                    val badgeColor = if (sharpness.isSharp) {
                        Color(0xCC2E7D32)
                    } else {
                        Color(0xCCC62828)
                    }
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s | var=%.0f | OpenCV=%s",
                            if (sharpness.isSharp) "SHARP" else "BLURRY",
                            sharpness.laplacianVariance,
                            if (visionPipeline.isOpenCvReady) "OK" else "OFF"
                        ),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(badgeColor, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else {
                Button(onClick = { permissionLauncher.launch(requiredPermissions) }) {
                    Text("Consenti Fotocamera e Microfono")
                }
            }

            Button(
                onClick = { triggerCapture() },
                enabled = cameraGranted && !isScanning,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isScanning) "Scansione..." else "Scansiona (OCR)")
            }

            Text(
                text = String.format(
                    Locale.US,
                    "Light: %.1f lx (base %.1f) — %s",
                    lightEval.currentLux,
                    lightEval.baselineLux,
                    lightEval.state.name
                ),
                style = MaterialTheme.typography.bodySmall
            )

            HorizontalDivider()

            // Backend URL & Mode Switcher
            Text(
                text = "Backend 3-Tier",
                style = MaterialTheme.typography.titleMedium
            )

            OutlinedTextField(
                value = edgeUrlInput,
                onValueChange = { edgeUrlInput = it },
                label = { Text("Edge LAN URL (es. http://192.168.1.237:8080)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    ExecutionMode.AUTO_3TIER to "AUTO",
                    ExecutionMode.FORCE_EDGE to "EDGE",
                    ExecutionMode.FORCE_CLOUD_RUN to "CLOUD"
                ).forEach { (mode, label) ->
                    val selected = executionMode == mode
                    if (selected) {
                        Button(
                            onClick = { executionMode = mode },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(label)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { executionMode = mode },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(label)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        healthOutput = "Verifica /health Edge..."
                        scope.launch {
                            val status = repository.checkEdgeHealth(currentSettings())
                            healthOutput = if (status.ok) {
                                String.format(
                                    Locale.US,
                                    "Edge OK (%s) | PDF=%d | Chunks=%d | LLM=%s | %.0f ms",
                                    status.mode,
                                    status.indexedPdfs,
                                    status.indexedChunks,
                                    status.llmLoaded,
                                    status.latencyMs
                                )
                            } else {
                                "Edge ERRORE: ${status.errorMessage}"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ping Edge")
                }

                OutlinedButton(
                    onClick = {
                        healthOutput = "Verifica /health Cloud Run..."
                        scope.launch {
                            val status = repository.checkCloudRunHealth(currentSettings())
                            healthOutput = if (status.ok) {
                                String.format(
                                    Locale.US,
                                    "Cloud OK (%s) | PDF=%d | Chunks=%d | LLM=%s | %.0f ms",
                                    status.mode,
                                    status.indexedPdfs,
                                    status.indexedChunks,
                                    status.llmLoaded,
                                    status.latencyMs
                                )
                            } else {
                                "Cloud ERRORE: ${status.errorMessage}"
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ping Cloud")
                }
            }

            Text(
                text = healthOutput,
                style = MaterialTheme.typography.bodySmall
            )

            HorizontalDivider()

            // Question Input + Voice + Send
            OutlinedTextField(
                value = questionText,
                onValueChange = { questionText = it },
                label = { Text("Domanda (voce o testo)") },
                placeholder = { Text("Es. Quali sono i pin I2C?") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )

            if (voiceState.isListening && voiceState.partialTranscript.isNotBlank()) {
                Text(
                    text = "Sto ascoltando: \"${voiceState.partialTranscript}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            voiceState.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!audioGranted) {
                            permissionLauncher.launch(requiredPermissions)
                        } else if (voiceState.isListening) {
                            voiceController.stopListening()
                        } else {
                            voiceController.startListening { transcript ->
                                questionText = transcript
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (voiceState.isListening) "Stop Mic" else "Parla")
                }

                Button(
                    onClick = { submitCurrentQuestion() },
                    enabled = questionText.isNotBlank() && !isQuerying,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isQuerying) "Invio..." else "Invia")
                }

                if (voiceState.isSpeaking) {
                    OutlinedButton(onClick = { voiceController.stopSpeaking() }) {
                        Text("Muta")
                    }
                }
            }

            // Response Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = answerOutput,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }

            // OCR Status Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = scanStatus,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}