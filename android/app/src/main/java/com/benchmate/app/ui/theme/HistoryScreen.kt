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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.benchmate.app.model.InventoryItem
import com.benchmate.app.model.RepairLogEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    repairLogs: List<RepairLogEntry>,
    inventory: List<InventoryItem>,
    onAddInventoryItem: (name: String, category: String, quantity: Int) -> Unit,
    onAdjustInventoryQuantity: (InventoryItem, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var showInventory by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Storico & Inventario (Firebase RTDB)",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!showInventory) {
                Button(onClick = { showInventory = false }, modifier = Modifier.weight(1f)) {
                    Text("Repair Log (${repairLogs.size})")
                }
                OutlinedButton(onClick = { showInventory = true }, modifier = Modifier.weight(1f)) {
                    Text("Inventario (${inventory.size})")
                }
            } else {
                OutlinedButton(onClick = { showInventory = false }, modifier = Modifier.weight(1f)) {
                    Text("Repair Log (${repairLogs.size})")
                }
                Button(onClick = { showInventory = true }, modifier = Modifier.weight(1f)) {
                    Text("Inventario (${inventory.size})")
                }
            }
        }

        if (!showInventory) {
            RepairLogList(repairLogs = repairLogs)
        } else {
            InventorySection(
                inventory = inventory,
                onAddInventoryItem = onAddInventoryItem,
                onAdjustInventoryQuantity = onAdjustInventoryQuantity
            )
        }
    }
}

@Composable
private fun RepairLogList(repairLogs: List<RepairLogEntry>) {
    val dateFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.ITALY) }

    if (repairLogs.isEmpty()) {
        Text(
            text = "Nessuna voce nel Repair Log. Fai una domanda dalla schermata Banco per salvarla automaticamente.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(repairLogs, key = { it.id.ifBlank { it.timestampMillis.toString() } }) { entry ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = entry.deviceLabel.ifBlank { "Generico" },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (entry.timestampMillis > 0L) {
                                dateFormatter.format(Date(entry.timestampMillis))
                            } else {
                                ""
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Text(
                        text = "Q: ${entry.question}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = entry.answer,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Route: %s | Conf: %.2f | RTT: %.0f ms",
                            entry.routeTaken,
                            entry.confidence,
                            entry.totalLatencyMs
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InventorySection(
    inventory: List<InventoryItem>,
    onAddInventoryItem: (name: String, category: String, quantity: Int) -> Unit,
    onAdjustInventoryQuantity: (InventoryItem, Int) -> Unit
) {
    var nameInput by remember { mutableStateOf("") }
    var categoryInput by remember { mutableStateOf("Sensore") }
    var qtyInput by remember { mutableStateOf("1") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Aggiungi componente al kit",
                style = MaterialTheme.typography.titleSmall
            )
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("Nome (es. Elegoo Mega 2560, HC-SR04)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = categoryInput,
                    onValueChange = { categoryInput = it },
                    label = { Text("Categoria") },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f)
                )
                OutlinedTextField(
                    value = qtyInput,
                    onValueChange = { qtyInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Qtà") },
                    singleLine = true,
                    modifier = Modifier.weight(0.6f)
                )
            }
            Button(
                onClick = {
                    val qty = qtyInput.toIntOrNull() ?: 1
                    onAddInventoryItem(nameInput, categoryInput, qty)
                    nameInput = ""
                    qtyInput = "1"
                },
                enabled = nameInput.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Salva nell'Inventario")
            }
        }
    }

    Spacer(modifier = Modifier.height(4.dp))

    if (inventory.isEmpty()) {
        Text(
            text = "Inventario vuoto. Aggiungi qui i componenti del tuo kit Arduino.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(inventory, key = { it.id.ifBlank { it.name } }) { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = item.category,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = { onAdjustInventoryQuantity(item, -1) }) {
                            Text("-")
                        }
                        Text(
                            text = item.quantity.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedButton(onClick = { onAdjustInventoryQuantity(item, +1) }) {
                            Text("+")
                        }
                    }
                }
            }
        }
    }
}
