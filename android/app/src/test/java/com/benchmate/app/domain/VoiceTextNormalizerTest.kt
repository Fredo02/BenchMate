package com.benchmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextNormalizerTest {

    @Test
    fun `normalizeQuestion fixes common Italian STT errors on electronics acronyms`() {
        val result = VoiceTextNormalizer.normalizeQuestion("Quali sono i pin i due c e p w m su a zero?")
        assertEquals("Quali sono i pin I2C e PWM su A0?", result)
    }

    @Test
    fun `sanitizeForTts strips markdown symbols cleanly`() {
        val input = "**Pin I2C:** `SDA` = 20, `SCL` = 21 [datasheet p.9]"
        val result = VoiceTextNormalizer.sanitizeForTts(input)
        assertEquals("Pin I2C: SDA = 20, SCL = 21 datasheet p.9", result)
    }

    @Test
    fun `sanitizeForTts truncates very long text`() {
        val longText = "a".repeat(600)
        val result = VoiceTextNormalizer.sanitizeForTts(longText, maxChars = 100)
        assertEquals(103, result.length)
        assertTrue(result.endsWith("..."))
    }

    @Test
    fun `mapSpeechErrorCode returns helpful Italian messages`() {
        assertTrue(VoiceTextNormalizer.mapSpeechErrorCode(6).contains("Nessuna voce"))
        assertTrue(VoiceTextNormalizer.mapSpeechErrorCode(7).contains("Non ho capito"))
        assertTrue(VoiceTextNormalizer.mapSpeechErrorCode(9).contains("RECORD_AUDIO"))
        assertTrue(VoiceTextNormalizer.mapSpeechErrorCode(99).contains("99"))
    }
}