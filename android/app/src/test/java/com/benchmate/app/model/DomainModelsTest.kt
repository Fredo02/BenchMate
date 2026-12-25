package com.benchmate.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelsTest {

    @Test
    fun `BenchQuery defaults and structural equality work with ByteArray`() {
        val q1 = BenchQuery(
            question = "Quali sono i pin I2C?",
            ocrText = "MEGA 2560",
            imageBytes = byteArrayOf(1, 2, 3)
        )
        val q2 = BenchQuery(
            question = "Quali sono i pin I2C?",
            ocrText = "MEGA 2560",
            imageBytes = byteArrayOf(1, 2, 3)
        )

        assertEquals(0.65f, q1.tau, 0.0001f)
        assertTrue(q1.hasImage)
        assertEquals(q1, q2)
        assertEquals(q1.hashCode(), q2.hashCode())
    }

    @Test
    fun `BenchQuery without image reports hasImage false`() {
        val q = BenchQuery(question = "Tensione massima pin digitali?")
        assertFalse(q.hasImage)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `BenchQuery rejects blank question`() {
        BenchQuery(question = "   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `BenchQuery rejects tau outside 0 to 1`() {
        BenchQuery(question = "Pin I2C?", tau = 1.5f)
    }

    @Test
    fun `RouteTaken maps API strings case-insensitively with safe fallback`() {
        assertEquals(RouteTaken.EDGE_RAG, RouteTaken.fromApiValue("EDGE_RAG"))
        assertEquals(RouteTaken.EDGE_SERIAL, RouteTaken.fromApiValue("edge_serial"))
        assertEquals(RouteTaken.CLOUD_ESCALATION, RouteTaken.fromApiValue("CLOUD_ESCALATION"))
        assertEquals(RouteTaken.CLOUD_ESCALATION, RouteTaken.fromApiValue("UNKNOWN_ROUTE"))
    }

    @Test
    fun `BenchResponse selects highest score primary source and escalation flag`() {
        val sources = listOf(
            SourceCitation(pdf = "ATmega2560.pdf", page = 7, score = 0.66f),
            SourceCitation(pdf = "A000067-datasheet.pdf", page = 9, score = 0.78f)
        )
        val response = BenchResponse(
            answer = "Pin 20 (SDA) e 21 (SCL).",
            routeTaken = RouteTaken.EDGE_RAG,
            confidence = 0.78f,
            sources = sources
        )

        assertFalse(response.requiresCloudEscalation)
        assertEquals("A000067-datasheet.pdf", response.primarySource?.pdf)
        assertEquals(9, response.primarySource?.page)
    }

    @Test
    fun `ActiveContext builds prompt summary only when active`() {
        val empty = ActiveContext()
        assertFalse(empty.isActive)
        assertNull(empty.toPromptSummary())

        val active = ActiveContext(
            deviceLabel = "Arduino Mega 2560",
            ocrKeywords = listOf("MEGA", "2560", "ATMEGA2560")
        )
        assertTrue(active.isActive)
        assertEquals(
            "Arduino Mega 2560 (keywords: MEGA, 2560, ATMEGA2560)",
            active.toPromptSummary()
        )
    }

    @Test
    fun `RepairLogEntry supports default no-arg instantiation for Firebase`() {
        val entry = RepairLogEntry()
        assertEquals("", entry.id)
        assertEquals(RouteTaken.EDGE_RAG.name, entry.routeTaken)
    }

    @Test
    fun `LightTriggerConfig defaults match SPEC thresholds`() {
        val config = LightTriggerConfig()
        assertEquals(2_000L, config.baselineWindowMs)
        assertEquals(5.0f, config.minBaselineLux, 0.001f)
        assertEquals(0.30f, config.dropRatioThreshold, 0.001f)
        assertEquals(2.0f, config.absoluteDarkLuxThreshold, 0.001f)
        assertEquals(400L, config.holdDurationMs)
        assertEquals(300L, config.retractionDelayMs)
        assertEquals(3_000L, config.cooldownMs)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `LightTriggerConfig rejects invalid dropRatioThreshold`() {
        LightTriggerConfig(dropRatioThreshold = 1.2f)
    }
}