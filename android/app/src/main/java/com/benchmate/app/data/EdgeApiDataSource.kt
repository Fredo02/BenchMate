package com.benchmate.app.data

import com.benchmate.app.domain.RoutingPolicy
import com.benchmate.app.model.BenchQuery
import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.HealthStatus
import com.benchmate.app.model.PayloadBytes
import com.benchmate.app.model.RouteTaken
import com.benchmate.app.model.SourceCitation
import com.benchmate.app.model.TimingsMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

open class BenchHttpDataSource(
    private val backendLabel: String,
    private val defaultScheme: String,
    connectTimeoutSec: Long,
    readTimeoutSec: Long
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
        .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun checkHealth(baseUrl: String): HealthStatus = withContext(Dispatchers.IO) {
        val normalized = RoutingPolicy.normalizeBaseUrl(baseUrl, defaultScheme)
        if (normalized.isEmpty()) {
            return@withContext HealthStatus(ok = false, errorMessage = "URL $backendLabel vuoto")
        }

        val startNs = System.nanoTime()
        val request = Request.Builder()
            .url("$normalized/health")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext HealthStatus(
                        ok = false,
                        latencyMs = elapsedMs,
                        errorMessage = "HTTP ${response.code}: $body"
                    )
                }
                val json = JSONObject(body)
                HealthStatus(
                    ok = json.optString("status") == "ok",
                    mode = json.optString("mode", backendLabel),
                    arduinoConnected = json.optBoolean("arduino_connected", false),
                    indexedPdfs = json.optInt("indexed_pdfs", 0),
                    indexedChunks = json.optInt("indexed_chunks", 0),
                    llmLoaded = json.optBoolean("llm_loaded", false),
                    latencyMs = elapsedMs
                )
            }
        } catch (e: Exception) {
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            HealthStatus(
                ok = false,
                latencyMs = elapsedMs,
                errorMessage = e.message ?: "Errore connessione $backendLabel"
            )
        }
    }

    suspend fun sendQuery(
        baseUrl: String,
        query: BenchQuery
    ): BenchResponse = withContext(Dispatchers.IO) {
        val normalized = RoutingPolicy.normalizeBaseUrl(baseUrl, defaultScheme)
        require(normalized.isNotEmpty()) { "URL $backendLabel non configurato" }

        val multipartBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("question", query.question)
            .addFormDataPart("tau", query.tau.toString())

        query.ocrText?.takeIf { it.isNotBlank() }?.let {
            multipartBuilder.addFormDataPart("ocr_text", it)
        }
        query.activeContext?.takeIf { it.isNotBlank() }?.let {
            multipartBuilder.addFormDataPart("active_context", it)
        }
        // Regola AGENTS.md: omettere completamente il campo 'image' se assente (evita FastAPI 422)
        if (query.hasImage) {
            val bytes = query.imageBytes!!
            multipartBuilder.addFormDataPart(
                name = "image",
                filename = "capture.jpg",
                body = bytes.toRequestBody("image/jpeg".toMediaType())
            )
        }

        val request = Request.Builder()
            .url("$normalized/api/v1/query")
            .post(multipartBuilder.build())
            .build()

        val startNs = System.nanoTime()
        client.newCall(request).execute().use { response ->
            val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("$backendLabel HTTP ${response.code}: $body")
            }
            parseQueryResponse(body, rttMs)
        }
    }

    private fun parseQueryResponse(rawJson: String, clientRttMs: Double): BenchResponse {
        val root = JSONObject(rawJson)

        val sourcesArray = root.optJSONArray("sources") ?: JSONArray()
        val sources = buildList {
            for (i in 0 until sourcesArray.length()) {
                val item = sourcesArray.optJSONObject(i) ?: continue
                add(
                    SourceCitation(
                        pdf = item.optString("pdf", ""),
                        page = item.optInt("page", 0),
                        score = item.optDouble("score", 0.0).toFloat()
                    )
                )
            }
        }

        val timingsObj = root.optJSONObject("timings_ms")
        val timings = TimingsMs(
            rag = timingsObj?.optDouble("rag", 0.0) ?: 0.0,
            llm = timingsObj?.optDouble("llm", 0.0) ?: 0.0,
            serial = timingsObj?.optDouble("serial", 0.0) ?: 0.0,
            total = timingsObj?.optDouble("total", 0.0) ?: 0.0,
            clientRoundTrip = clientRttMs
        )

        val payloadObj = root.optJSONObject("payload_bytes")
        val payload = PayloadBytes(
            requestText = payloadObj?.optInt("request_text", 0) ?: 0,
            image = payloadObj?.optInt("image", 0) ?: 0
        )

        return BenchResponse(
            answer = root.optString("answer", ""),
            routeTaken = RouteTaken.fromApiValue(root.optString("route_taken", "")),
            confidence = root.optDouble("confidence", 0.0).toFloat(),
            sources = sources,
            timingsMs = timings,
            payloadBytes = payload,
            backendUsed = backendLabel
        )
    }
}

class EdgeApiDataSource : BenchHttpDataSource(
    backendLabel = "EDGE",
    defaultScheme = "http",
    connectTimeoutSec = 5L,
    readTimeoutSec = 45L
)

class CloudRunDataSource : BenchHttpDataSource(
    backendLabel = "CLOUD_RUN",
    defaultScheme = "https",
    connectTimeoutSec = 15L,
    // Cloud Run (min-instances=0) può richiedere ~98s al primo cold start
    readTimeoutSec = 130L
)