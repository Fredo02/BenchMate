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
import androidx.activity.viewModels
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.benchmate.app.model.LightTriggerConfig
import com.benchmate.app.ui.BenchScreen
import com.benchmate.app.ui.BenchTab
import com.benchmate.app.ui.BenchUiEvent
import com.benchmate.app.ui.BenchViewModel
import com.benchmate.app.ui.HistoryScreen
import com.benchmate.app.ui.SettingsScreen
import com.benchmate.app.ui.theme.BenchMateTheme
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

private const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

class MainActivity : ComponentActivity() {

    private val viewModel: BenchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BenchMateTheme {
                BenchMateApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun BenchMateApp(viewModel: BenchViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    val captureExecutor = remember { Executors.newSingleThreadExecutor() }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    val vibrator = remember(context) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        manager.defaultVibrator
    }

    DisposableEffect(Unit) {
        onDispose {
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

    fun captureFrame(autoStartVoice: Boolean) {
        val capture = imageCapture ?: return
        if (state.isScanning) return
        viewModel.startCaptureState()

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
                    viewModel.processCapturedBitmap(
                        bitmap = bitmap,
                        rotationDegrees = rotation,
                        autoStartVoiceAfterScan = autoStartVoice
                    )
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("BenchMateCamera", "Image capture failed", exception)
                    viewModel.onCaptureError(exception.message ?: "Errore fotocamera")
                }
            }
        )
    }

    LaunchedEffect(viewModel, cameraGranted) {
        val retractionDelayMs = LightTriggerConfig().retractionDelayMs
        viewModel.events.collect { event ->
            when (event) {
                BenchUiEvent.TriggerHapticAndCapture -> {
                    if (cameraGranted) {
                        vibrator.vibrate(
                            VibrationEffect.createOneShot(100L, VibrationEffect.DEFAULT_AMPLITUDE)
                        )
                        delay(retractionDelayMs)
                        captureFrame(autoStartVoice = false)
                    }
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                BenchTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        icon = { Text(tab.iconGlyph) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        when (state.selectedTab) {
            BenchTab.BENCH -> BenchScreen(
                state = state,
                visionPipeline = viewModel.visionPipeline,
                cameraGranted = cameraGranted,
                audioGranted = audioGranted,
                onRequestPermissions = { permissionLauncher.launch(requiredPermissions) },
                onSharpnessUpdate = viewModel::onSharpnessUpdated,
                onImageCaptureReady = { imageCapture = it },
                onScanOnly = { captureFrame(autoStartVoice = false) },
                onScanAndAsk = { captureFrame(autoStartVoice = true) },
                onClearContext = viewModel::clearActiveContext,
                onToggleHandsFree = viewModel::setHandsFreeLightEnabled,
                onQuestionChange = viewModel::onQuestionChanged,
                onToggleMic = {
                    if (state.voiceState.isListening) {
                        viewModel.stopVoiceInput()
                    } else {
                        viewModel.startVoiceInput(autoSubmit = false)
                    }
                },
                onSubmitQuestion = viewModel::submitQuestion,
                onReplayTts = viewModel::replayLastAnswer,
                onStopTts = viewModel::stopSpeaking,
                modifier = Modifier.padding(innerPadding)
            )

            BenchTab.HISTORY -> HistoryScreen(
                repairLogs = state.repairLogs,
                inventory = state.inventory,
                onAddInventoryItem = viewModel::addOrUpdateInventoryItem,
                onAdjustInventoryQuantity = viewModel::adjustInventoryQuantity,
                modifier = Modifier.padding(innerPadding)
            )

            BenchTab.SETTINGS -> SettingsScreen(
                settings = state.settings,
                handsFreeLightEnabled = state.handsFreeLightEnabled,
                edgeHealth = state.edgeHealth,
                cloudHealth = state.cloudHealth,
                isCheckingHealth = state.isCheckingHealth,
                onEdgeUrlChange = viewModel::updateEdgeBaseUrl,
                onCloudUrlChange = viewModel::updateCloudRunBaseUrl,
                onTauChange = viewModel::updateTau,
                onModeChange = viewModel::updateExecutionMode,
                onToggleHandsFree = viewModel::setHandsFreeLightEnabled,
                onPingEdge = viewModel::pingEdge,
                onPingCloud = viewModel::pingCloudRun,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
