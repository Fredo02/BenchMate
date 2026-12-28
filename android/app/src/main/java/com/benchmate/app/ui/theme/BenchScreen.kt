package com.benchmate.app.ui

import androidx.camera.core.ImageCapture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.benchmate.app.data.LiveSharpnessState
import com.benchmate.app.data.VisionPipeline
import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.RouteTaken
import java.util.Locale

@Composable
fun BenchScreen(
    state: BenchUiState,
    visionPipeline: VisionPipeline,
    cameraGranted: Boolean,
    audioGranted: Boolean,
    onRequestPermissions: () -> Unit,
    onSharpnessUpdate: (LiveSharpnessState) -> Unit,
    onImageCaptureReady: (ImageCapture) -> Unit,
    onScanOnly: () -> Unit,
    onScanAndAsk: () -> Unit,
    onClearContext: () -> Unit,
    onToggleHandsFree: (Boolean) -> Unit,
    onQuestionChange: (String) -> Unit,
    onToggleMic: () -> Unit,
    onSubmitQuestion: () -> Unit,
    onReplayTts: () -> Unit,
    onStopTts: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Mode badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "BenchMate",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${state.settings.executionMode.name} | τ=${String.format(Locale.US, "%.2f", state.settings.tau)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Active Context Banner with Clear button
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (state.activeContext.isActive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.activeContext.isActive) {
                            "Active Context: ${state.activeContext.deviceLabel}"
                        } else {
                            "Active Context: Nessuna scheda attiva"
                        },
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (state.activeContext.ocrKeywords.isNotEmpty()) {
                        Text(
                            text = "OCR: ${state.activeContext.ocrKeywords.take(5).joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (state.activeContext.isActive) {
                    TextButton(onClick = onClearContext) {
                        Text("✕")
                    }
                }
            }
        }

        // CameraX Preview + OpenCV Focus Indicator
        if (cameraGranted) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                CameraPreviewPanel(
                    visionPipeline = visionPipeline,
                    onSharpnessUpdate = onSharpnessUpdate,
                    onImageCaptureReady = onImageCaptureReady,
                    modifier = Modifier.fillMaxSize()
                )

                val badgeColor = if (state.sharpness.isSharp) {
                    Color(0xCC2E7D32)
                } else {
                    Color(0xCCC62828)
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "%s | var=%.0f | OpenCV=%s",
                        if (state.sharpness.isSharp) "SHARP" else "BLURRY",
                        state.sharpness.laplacianVariance,
                        if (state.isOpenCvReady) "OK" else "OFF"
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
            Button(
                onClick = onRequestPermissions,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Consenti Fotocamera e Microfono")
            }
        }

        // Primary Scan Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    when {
                        state.voiceState.isListening -> onToggleMic()
                        !cameraGranted || !audioGranted -> onRequestPermissions()
                        else -> onScanAndAsk()
                    }
                },
                enabled = !state.isScanning && !state.isQuerying,
                modifier = Modifier.weight(1.3f)
            ) {
                val buttonLabel = when {
                    state.isScanning -> "Scansione..."
                    state.voiceState.isListening -> "🎤 Parla ora..."
                    state.isQuerying -> "Invio..."
                    else -> "Scansiona e Chiedi"
                }
                Text(buttonLabel)
            }

            OutlinedButton(
                onClick = {
                    if (!cameraGranted) onRequestPermissions() else onScanOnly()
                },
                enabled = !state.isScanning && !state.voiceState.isListening,
                modifier = Modifier.weight(0.9f)
            ) {
                Text("Solo OCR")
            }
        }


        // Light Trigger Status + Switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = String.format(
                    Locale.US,
                    "Sensore luce: %.1f lx (base %.1f) — %s",
                    state.lightEval.currentLux,
                    state.lightEval.baselineLux,
                    state.lightEval.state.name
                ),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = state.handsFreeLightEnabled,
                onCheckedChange = onToggleHandsFree
            )
        }

        Text(
            text = state.scanMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()

        // Question Input + Voice / Submit
        OutlinedTextField(
            value = state.questionInput,
            onValueChange = onQuestionChange,
            label = { Text("Domanda (voce o testo)") },
            placeholder = { Text("Es. Quali sono i pin I2C?") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        if (state.voiceState.isListening && state.voiceState.partialTranscript.isNotBlank()) {
            Text(
                text = "Sto ascoltando: \"${state.voiceState.partialTranscript}\"",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        state.voiceState.errorMessage?.let { err ->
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
                    if (!audioGranted) onRequestPermissions() else onToggleMic()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(if (state.voiceState.isListening) "Stop Mic" else "Parla")
            }

            Button(
                onClick = onSubmitQuestion,
                enabled = state.questionInput.isNotBlank() && !state.isQuerying,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (state.isQuerying) "Invio..." else "Chiedi")
            }
        }

        // Error or Response Card with Latency Breakdown
        state.queryError?.let { errorMsg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    text = "Errore: $errorMsg",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        state.lastResponse?.let { response ->
            ResponseBreakdownCard(
                response = response,
                isSpeaking = state.voiceState.isSpeaking,
                onReplayTts = onReplayTts,
                onStopTts = onStopTts
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ResponseBreakdownCard(
    response: BenchResponse,
    isSpeaking: Boolean,
    onReplayTts: () -> Unit,
    onStopTts: () -> Unit
) {
    val routeBadgeColor = when (response.routeTaken) {
        RouteTaken.EDGE_RAG, RouteTaken.EDGE_SERIAL -> Color(0xFF2E7D32)
        RouteTaken.FIREBASE_AI, RouteTaken.CLOUD_ESCALATION -> Color(0xFF1565C0)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${response.backendUsed} / ${response.routeTaken.name}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .background(routeBadgeColor, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                Text(
                    text = String.format(Locale.US, "Conf: %.2f", response.confidence),
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Text(
                text = response.answer,
                style = MaterialTheme.typography.bodyMedium
            )

            response.primarySource?.let { src ->
                Text(
                    text = String.format(
                        Locale.US,
                        "Fonte: %s (pag. %d, score=%.2f)",
                        src.pdf,
                        src.page,
                        src.score
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
            }

            HorizontalDivider()

            Text(
                text = String.format(
                    Locale.US,
                    "Latenze — RTT: %.0f ms | RAG: %.0f ms | LLM: %.0f ms | Server: %.0f ms",
                    response.timingsMs.clientRoundTrip,
                    response.timingsMs.rag,
                    response.timingsMs.llm,
                    response.timingsMs.total
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (isSpeaking) {
                    OutlinedButton(onClick = onStopTts) {
                        Text("Muta TTS")
                    }
                } else {
                    TextButton(onClick = onReplayTts) {
                        Text("Riascolta (TTS)")
                    }
                }
            }
        }
    }
}
