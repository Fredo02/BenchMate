package com.benchmate.app.model

enum class ExecutionMode {
    AUTO_3TIER,
    FORCE_EDGE,
    FORCE_CLOUD_RUN
}

enum class RouteTaken {
    EDGE_RAG,
    EDGE_SERIAL,
    CLOUD_ESCALATION,
    FIREBASE_AI;

    companion object {
        fun fromApiValue(value: String): RouteTaken =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
                ?: CLOUD_ESCALATION
    }
}

data class BenchQuery(
    val question: String,
    val ocrText: String? = null,
    val activeContext: String? = null,
    val tau: Float = DEFAULT_TAU,
    val imageBytes: ByteArray? = null
) {
    init {
        require(question.isNotBlank()) { "question must not be blank" }
        require(tau in 0.0f..1.0f) { "tau must be between 0.0 and 1.0, was $tau" }
    }

    val hasImage: Boolean
        get() = imageBytes != null && imageBytes.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BenchQuery) return false
        return question == other.question &&
                ocrText == other.ocrText &&
                activeContext == other.activeContext &&
                tau == other.tau &&
                imageBytes.contentEquals(other.imageBytes)
    }

    override fun hashCode(): Int {
        var result = question.hashCode()
        result = 31 * result + (ocrText?.hashCode() ?: 0)
        result = 31 * result + (activeContext?.hashCode() ?: 0)
        result = 31 * result + tau.hashCode()
        result = 31 * result + (imageBytes?.contentHashCode() ?: 0)
        return result
    }

    companion object {
        const val DEFAULT_TAU: Float = 0.65f
    }
}

data class SourceCitation(
    val pdf: String,
    val page: Int,
    val score: Float
)

data class TimingsMs(
    val rag: Double = 0.0,
    val llm: Double = 0.0,
    val serial: Double = 0.0,
    val total: Double = 0.0,
    val clientRoundTrip: Double = 0.0
)

data class PayloadBytes(
    val requestText: Int = 0,
    val image: Int = 0
)

data class BenchResponse(
    val answer: String,
    val routeTaken: RouteTaken,
    val confidence: Float,
    val sources: List<SourceCitation> = emptyList(),
    val timingsMs: TimingsMs = TimingsMs(),
    val payloadBytes: PayloadBytes = PayloadBytes(),
    val backendUsed: String = "EDGE"
) {
    val requiresCloudEscalation: Boolean
        get() = routeTaken == RouteTaken.CLOUD_ESCALATION

    val primarySource: SourceCitation?
        get() = sources.maxByOrNull { it.score }
}

data class ActiveContext(
    val deviceLabel: String = "",
    val ocrKeywords: List<String> = emptyList(),
    val rawOcrText: String = "",
    val capturedAtMillis: Long = 0L
) {
    val isActive: Boolean
        get() = deviceLabel.isNotBlank()

    fun toPromptSummary(): String? {
        if (!isActive) return null
        val keywordsPart = if (ocrKeywords.isNotEmpty()) {
            " (keywords: ${ocrKeywords.joinToString(", ")})"
        } else {
            ""
        }
        return "$deviceLabel$keywordsPart"
    }
}

/**
 * Tutti i campi hanno valori di default per consentire la deserializzazione automatica
 * da Firebase Realtime Database (costruttore senza argomenti).
 */
data class RepairLogEntry(
    val id: String = "",
    val timestampMillis: Long = 0L,
    val deviceLabel: String = "",
    val question: String = "",
    val answer: String = "",
    val routeTaken: String = RouteTaken.EDGE_RAG.name,
    val confidence: Float = 0.0f,
    val totalLatencyMs: Double = 0.0,
    val notes: String = ""
)

data class LightTriggerConfig(
    val baselineWindowMs: Long = 2_000L,
    val minBaselineLux: Float = 5.0f,
    val dropRatioThreshold: Float = 0.30f,
    val absoluteDarkLuxThreshold: Float = 2.0f,
    val holdDurationMs: Long = 400L,
    val retractionDelayMs: Long = 300L,
    val cooldownMs: Long = 3_000L
) {
    init {
        require(baselineWindowMs > 0L) { "baselineWindowMs must be positive" }
        require(minBaselineLux >= 0.0f) { "minBaselineLux must be non-negative" }
        require(dropRatioThreshold in 0.01f..0.99f) {
            "dropRatioThreshold must be in (0, 1), was $dropRatioThreshold"
        }
        require(absoluteDarkLuxThreshold >= 0.0f) { "absoluteDarkLuxThreshold must be non-negative" }
        require(holdDurationMs >= 0L) { "holdDurationMs must be non-negative" }
        require(retractionDelayMs >= 0L) { "retractionDelayMs must be non-negative" }
        require(cooldownMs >= 0L) { "cooldownMs must be non-negative" }
    }
}

data class HealthStatus(
    val ok: Boolean,
    val mode: String = "UNKNOWN",
    val arduinoConnected: Boolean = false,
    val indexedPdfs: Int = 0,
    val indexedChunks: Int = 0,
    val llmLoaded: Boolean = false,
    val latencyMs: Double = 0.0,
    val errorMessage: String? = null
)

/**
 * Valori di default su tutti i campi per deserializzazione automatica
 * da Firebase Realtime Database.
 */
data class InventoryItem(
    val id: String = "",
    val name: String = "",
    val category: String = "Component",
    val quantity: Int = 0,
    val updatedAtMillis: Long = 0L
)

data class BackendSettings(
    val edgeBaseUrl: String = DEFAULT_EDGE_URL,
    val cloudRunBaseUrl: String = DEFAULT_CLOUD_RUN_URL,
    val tau: Float = BenchQuery.DEFAULT_TAU,
    val executionMode: ExecutionMode = ExecutionMode.AUTO_3TIER
) {
    init {
        require(tau in 0.0f..1.0f) { "tau must be between 0.0 and 1.0, was $tau" }
    }

    companion object {
        const val DEFAULT_EDGE_URL: String = "http://192.168.1.237:8080"
        const val DEFAULT_CLOUD_RUN_URL: String =
            "https://benchmate-edge-493373757923.europe-west1.run.app"
    }
}