package com.benchmate.app.data

import android.util.Log
import com.benchmate.app.domain.PrimaryTarget
import com.benchmate.app.domain.RoutingPolicy
import com.benchmate.app.model.BackendSettings
import com.benchmate.app.model.BenchQuery
import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.HealthStatus
import com.benchmate.app.model.InventoryItem
import com.benchmate.app.model.RepairLogEntry
import kotlinx.coroutines.flow.Flow

class BenchRepository(
    private val edgeDataSource: EdgeApiDataSource = EdgeApiDataSource(),
    private val cloudRunDataSource: CloudRunDataSource = CloudRunDataSource(),
    private val firebaseAiDataSource: FirebaseAiDataSource = FirebaseAiDataSource(),
    private val firebaseDbDataSource: FirebaseDbDataSource = FirebaseDbDataSource()
) {
    suspend fun checkEdgeHealth(settings: BackendSettings): HealthStatus =
        edgeDataSource.checkHealth(settings.edgeBaseUrl)

    suspend fun checkCloudRunHealth(settings: BackendSettings): HealthStatus =
        cloudRunDataSource.checkHealth(settings.cloudRunBaseUrl)

    /**
     * Esegue la query secondo la modalità configurata (AUTO_3TIER, FORCE_EDGE, FORCE_CLOUD_RUN).
     * In AUTO_3TIER:
     *  1. Interroga prima il nodo Edge LAN.
     *  2. Se Edge restituisce CLOUD_ESCALATION (confidence < tau), fa escalation a Firebase AI.
     *  3. Se Edge non è raggiungibile in LAN, prova il fallback su Firebase AI.
     */
    suspend fun submitQuery(
        query: BenchQuery,
        settings: BackendSettings,
        saveToRepairLog: Boolean = true
    ): BenchResponse {
        val target = RoutingPolicy.primaryTargetFor(settings.executionMode)

        val response = when (target) {
            PrimaryTarget.EDGE -> executeEdgeFirst(query, settings)
            PrimaryTarget.CLOUD_RUN -> cloudRunDataSource.sendQuery(settings.cloudRunBaseUrl, query)
        }

        if (saveToRepairLog) {
            runCatching {
                firebaseDbDataSource.saveRepairLog(
                    RepairLogEntry(
                        deviceLabel = query.activeContext.orEmpty().ifBlank { "Generico" },
                        question = query.question,
                        answer = response.answer,
                        routeTaken = response.routeTaken.name,
                        confidence = response.confidence,
                        totalLatencyMs = response.timingsMs.clientRoundTrip
                    )
                )
            }.onFailure { e ->
                Log.w(TAG, "Failed to enqueue repair log: ${e.message}")
            }
        }

        return response
    }

    private suspend fun executeEdgeFirst(
        query: BenchQuery,
        settings: BackendSettings
    ): BenchResponse {
        return try {
            val edgeResp = edgeDataSource.sendQuery(settings.edgeBaseUrl, query)
            if (RoutingPolicy.shouldEscalateToFirebaseAi(settings.executionMode, edgeResp)) {
                Log.d(
                    TAG,
                    "Edge confidence (${edgeResp.confidence}) < tau (${query.tau}): escalating to Firebase AI"
                )
                firebaseAiDataSource.generateFallbackAnswer(
                    query = query,
                    priorConfidence = edgeResp.confidence
                )
            } else {
                edgeResp
            }
        } catch (edgeError: Exception) {
            if (RoutingPolicy.shouldFallbackOnEdgeFailure(settings.executionMode)) {
                Log.w(TAG, "Edge unreachable (${edgeError.message}), falling back to Firebase AI")
                firebaseAiDataSource.generateFallbackAnswer(query = query, priorConfidence = 0.0f)
            } else {
                throw edgeError
            }
        }
    }

    suspend fun ensureSignedInUid(): String = firebaseDbDataSource.ensureSignedInUid()

    fun observeRepairLogs(uid: String): Flow<List<RepairLogEntry>> =
        firebaseDbDataSource.observeRepairLogs(uid)

    suspend fun saveRepairLog(entry: RepairLogEntry): RepairLogEntry =
        firebaseDbDataSource.saveRepairLog(entry)

    fun observeInventory(uid: String): Flow<List<InventoryItem>> =
        firebaseDbDataSource.observeInventory(uid)

    suspend fun upsertInventoryItem(item: InventoryItem): InventoryItem =
        firebaseDbDataSource.upsertInventoryItem(item)

    companion object {
        private const val TAG = "BenchMateRepo"
    }
}