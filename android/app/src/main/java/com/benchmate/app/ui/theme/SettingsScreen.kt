package com.benchmate.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.benchmate.app.model.BackendSettings
import com.benchmate.app.model.ExecutionMode
import com.benchmate.app.model.HealthStatus
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: BackendSettings,
    handsFreeLightEnabled: Boolean,
    edgeHealth: HealthStatus?,
    cloudHealth: HealthStatus?,
    isCheckingHealth: Boolean,
    onEdgeUrlChange: (String) -> Unit,
    onCloudUrlChange: (String) -> Unit,
    onTauChange: (Float) -> Unit,
    onModeChange: (ExecutionMode) -> Unit,
    onToggleHandsFree: (Boolean) -> Unit,
    onPingEdge: () -> Unit,
    onPingCloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Impostazioni Backend 3-Tier",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        // Execution Mode
        Text(
            text = "Modalità di Esecuzione",
            style = MaterialTheme.typography.titleMedium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                ExecutionMode.AUTO_3TIER to "AUTO 3-Tier",
                ExecutionMode.FORCE_EDGE to "Solo Edge",
                ExecutionMode.FORCE_CLOUD_RUN to "Solo Cloud"
            ).forEach { (mode, label) ->
                if (settings.executionMode == mode) {
                    Button(onClick = { onModeChange(mode) }, modifier = Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    OutlinedButton(
                        onClick = { onModeChange(mode) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        HorizontalDivider()

        // Routing Threshold tau
        Text(
            text = String.format(Locale.US, "Soglia di Routing RAG (τ = %.2f)", settings.tau),
            style = MaterialTheme.typography.titleMedium
        )
        Slider(
            value = settings.tau,
            onValueChange = onTauChange,
            valueRange = 0.40f..0.90f,
            steps = 9
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0.50f, 0.65f, 0.80f).forEach { preset ->
                OutlinedButton(
                    onClick = { onTauChange(preset) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(String.format(Locale.US, "τ = %.2f", preset))
                }
            }
        }

        HorizontalDivider()

        // Endpoints
        Text(
            text = "Endpoint Tier 2 (Edge LAN) & Tier 3 (Cloud Run)",
            style = MaterialTheme.typography.titleMedium
        )
        OutlinedTextField(
            value = settings.edgeBaseUrl,
            onValueChange = onEdgeUrlChange,
            label = { Text("Edge LAN URL (es. http://192.168.1.237:8080)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = settings.cloudRunBaseUrl,
            onValueChange = onCloudUrlChange,
            label = { Text("Cloud Run HTTPS URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPingEdge,
                enabled = !isCheckingHealth,
                modifier = Modifier.weight(1f)
            ) {
                Text("Ping Edge")
            }
            Button(
                onClick = onPingCloud,
                enabled = !isCheckingHealth,
                modifier = Modifier.weight(1f)
            ) {
                Text("Ping Cloud")
            }
        }

        edgeHealth?.let { status ->
            HealthStatusCard(title = "Stato Edge LAN", status = status)
        }
        cloudHealth?.let { status ->
            HealthStatusCard(title = "Stato Cloud Run", status = status)
        }

        HorizontalDivider()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Trigger Hands-Free (Sensore Luce)",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Passa la mano sopra lo schermo per scattare automaticamente",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = handsFreeLightEnabled,
                onCheckedChange = onToggleHandsFree
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun HealthStatusCard(title: String, status: HealthStatus) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = if (status.ok) {
                    String.format(
                        Locale.US,
                        "OK (%s) | PDF=%d | Chunks=%d | LLM=%s | Arduino=%s | %.0f ms",
                        status.mode,
                        status.indexedPdfs,
                        status.indexedChunks,
                        status.llmLoaded,
                        status.arduinoConnected,
                        status.latencyMs
                    )
                } else {
                    "OFFLINE / ERRORE: ${status.errorMessage}"
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
