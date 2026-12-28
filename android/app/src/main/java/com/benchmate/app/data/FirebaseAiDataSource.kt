package com.benchmate.app.data

import com.benchmate.app.model.BenchQuery
import com.benchmate.app.model.BenchResponse
import com.benchmate.app.model.PayloadBytes
import com.benchmate.app.model.RouteTaken
import com.benchmate.app.model.TimingsMs
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class FirebaseAiDataSource(
    private val modelName: String = DEFAULT_MODEL_NAME
) {
    private val generativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI())
            .generativeModel(modelName = modelName)
    }

    suspend fun generateFallbackAnswer(
        query: BenchQuery,
        priorConfidence: Float = 0.0f
    ): BenchResponse = withContext(Dispatchers.IO) {
        val prompt = buildString {
            appendLine("Sei BenchMate, un assistente tecnico da banco per elettronica e riparazioni.")
            appendLine("Rispondi in italiano in modo chiaro, pratico e conciso (massimo 4 frasi, adatto a lettura vocale TTS).")
            if (!query.activeContext.isNullOrBlank()) {
                appendLine("Dispositivo attivo sul banco: ${query.activeContext}")
            }
            if (!query.ocrText.isNullOrBlank()) {
                appendLine("Testo OCR letto sulla scheda: ${query.ocrText.take(250)}")
            }
            appendLine("Domanda dell'utente: ${query.question}")
        }

        val startNs = System.nanoTime()
        val result = generativeModel.generateContent(prompt)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        val answerText = result.text?.trim().orEmpty().ifBlank {
            "Nessuna risposta ricevuta da Firebase AI."
        }

        BenchResponse(
            answer = answerText,
            routeTaken = RouteTaken.FIREBASE_AI,
            confidence = priorConfidence,
            sources = emptyList(),
            timingsMs = TimingsMs(
                llm = elapsedMs,
                total = elapsedMs,
                clientRoundTrip = elapsedMs
            ),
            payloadBytes = PayloadBytes(
                requestText = prompt.toByteArray(Charsets.UTF_8).size,
                image = 0
            ),
            backendUsed = "FIREBASE_AI"
        )
    }

    companion object {
        const val DEFAULT_MODEL_NAME: String = "gemini-3.5-flash-lite"
    }
}