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
import com.benchmate.app.data.LightTriggerRepository
import com.benchmate.app.data.LiveSharpnessState
import com.benchmate.app.data.ScanPipelineResult
import com.benchmate.app.data.VisionPipeline
import com.benchmate.app.data.VoiceController
import com.benchmate.app.domain.LightTriggerEvaluation
import com.benchmate.app.domain.LightTriggerState
import com.benchmate.app.domain.VoiceTextNormalizer
import com.benchmate.app.model.ActiveContext
import com.benchmate.app.model.LightTriggerConfig
import com.benchmate.app.ui.CameraPreviewPanel
import com.benchmate.app.ui.theme.BenchMateTheme
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Executors

private const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BenchMateTheme {
                BenchMateVisionAndVoiceScreen()
            }
        }
    }
}

@Composable
fun BenchMateVisionAndVoiceScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val lightRepository = remember { LightTriggerRepository(context) }
    val visionPipeline = remember { VisionPipeline() }
    val voiceController = remember { VoiceController(context) }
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
                                    "SCARTATA — SFOCATA (var=%.1f < %.1f). Riprova tenendo fermo il telefono.",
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

    LaunchedEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) {
            auth.signInAnonymously()
        }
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
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "BenchMate — Vision & Voice",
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
                        .height(240.dp)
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

            // Voice I/O & Text Fallback section
            Text(
                text = "Voice I/O (STT + TTS) & Fallback Testuale",
                style = MaterialTheme.typography.titleMedium
            )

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
                Button(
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
                    Text(if (voiceState.isListening) "Stop Mic" else "Parla (STT)")
                }

                OutlinedButton(
                    onClick = {
                        if (voiceState.isSpeaking) {
                            voiceController.stopSpeaking()
                        } else {
                            val normalized = VoiceTextNormalizer.normalizeQuestion(questionText)
                            val phrase = if (normalized.isNotBlank()) {
                                val ctx = activeContext.deviceLabel.ifBlank { "nessun dispositivo" }
                                "Contesto: $ctx. Hai chiesto: $normalized"
                            } else {
                                "BenchMate pronto. Inquadra una scheda o fai una domanda."
                            }
                            voiceController.speak(phrase)
                        }
                    },
                    enabled = voiceState.isTtsReady,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (voiceState.isSpeaking) "Stop Audio" else "Test TTS")
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = scanStatus,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}