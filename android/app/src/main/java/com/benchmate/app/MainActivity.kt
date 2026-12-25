package com.benchmate.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.benchmate.app.data.LightTriggerRepository
import com.benchmate.app.domain.LightTriggerEvaluation
import com.benchmate.app.domain.LightTriggerState
import com.benchmate.app.ui.theme.BenchMateTheme
import com.google.firebase.auth.FirebaseAuth
import java.util.Locale
import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager

private const val PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BenchMateTheme {
                BenchMatePlaceholderScreen()
            }
        }
    }
}

@Composable
fun BenchMatePlaceholderScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val vibrator = remember(context) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        manager.defaultVibrator
    }
    var firebaseStatus by remember { mutableStateOf("Connecting to Firebase...") }

    val lightRepository = remember { LightTriggerRepository(context) }
    var lightEval by remember {
        mutableStateOf(
            LightTriggerEvaluation(0f, 0f, LightTriggerState.CALIBRATING)
        )
    }
    var triggerCount by remember { mutableIntStateOf(0) }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 37) {
                add(PERMISSION_ACCESS_LOCAL_NETWORK)
            }
        }.toTypedArray()
    }

    fun checkPermissions(): Map<String, Boolean> =
        requiredPermissions.associateWith { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }

    var permissionStates by remember { mutableStateOf(checkPermissions()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionStates = checkPermissions() + results
    }

    LaunchedEffect(Unit) {
        val auth = FirebaseAuth.getInstance()
        val currentUser = auth.currentUser
        if (currentUser != null) {
            firebaseStatus = "Firebase Auth: OK (${currentUser.uid.take(8)}...)"
        } else {
            auth.signInAnonymously()
                .addOnSuccessListener { result ->
                    val uid = result.user?.uid?.take(8) ?: "unknown"
                    firebaseStatus = "Firebase Auth: OK ($uid...)"
                    Log.d("BenchMateFirebase", "Anonymous sign-in succeeded: $uid")
                }
                .addOnFailureListener { e ->
                    firebaseStatus = "Firebase Auth ERROR: ${e.message}"
                    Log.e("BenchMateFirebase", "Anonymous sign-in failed", e)
                }
        }
    }

    LaunchedEffect(lightRepository) {
        lightRepository.observeLightTrigger().collect { eval ->
            lightEval = eval
            if (eval.triggered) {
                triggerCount += 1
                vibrator.vibrate(
                    VibrationEffect.createOneShot(100L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
                Log.d("BenchMateLight", "Hands-free trigger fired! count=$triggerCount")
            }
        }
    }

    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "BenchMate — Ready",
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = firebaseStatus, style = MaterialTheme.typography.bodyMedium)

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Light Sensor: ${lightRepository.sensorName}",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = String.format(
                    Locale.US,
                    "Lux: %.1f | Baseline: %.1f | State: %s",
                    lightEval.currentLux,
                    lightEval.baselineLux,
                    lightEval.state.name
                ),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = "Triggers fired: $triggerCount",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            permissionStates.forEach { (perm, granted) ->
                val shortName = perm.substringAfterLast('.')
                Text(
                    text = "$shortName: ${if (granted) "GRANTED" else "DENIED"}",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = { permissionLauncher.launch(requiredPermissions) }) {
                Text("Richiedi Permessi")
            }
        }
    }
}