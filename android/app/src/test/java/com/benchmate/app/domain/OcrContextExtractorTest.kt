package com.benchmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrContextExtractorTest {

    @Test
    fun `detects Arduino Mega 2560 from silkscreen OCR text`() {
        val ocr = "ARDUINO\nMEGA 2560\nPOWER GND 5V VIN\nSDA 20 SCL 21"
        val context = OcrContextExtractor.extractActiveContext(ocr, capturedAtMillis = 1_000L)

        assertTrue(context.isActive)
        assertEquals("Arduino Mega 2560", context.deviceLabel)
        assertTrue(context.ocrKeywords.contains("MEGA"))
        assertTrue(context.ocrKeywords.contains("2560"))
        assertEquals(1_000L, context.capturedAtMillis)
    }

    @Test
    fun `detects HC-SR04 and L298N modules`() {
        val sr04 = OcrContextExtractor.extractActiveContext("VCC TRIG ECHO GND HC-SR04")
        assertEquals("HC-SR04 Ultrasonic Sensor", sr04.deviceLabel)

        val l298 = OcrContextExtractor.extractActiveContext("OUT1 OUT2 L298N ENA IN1")
        assertEquals("L298N Motor Driver", l298.deviceLabel)
    }

    @Test
    fun `falls back to first extracted token for unknown component`() {
        val context = OcrContextExtractor.extractActiveContext("esp32-s3 devkit")
        assertTrue(context.isActive)
        assertEquals("ESP32-S3", context.deviceLabel)
    }

    @Test
    fun `blank OCR produces inactive ActiveContext`() {
        val context = OcrContextExtractor.extractActiveContext("   \n  ")
        assertFalse(context.isActive)
        assertEquals("", context.deviceLabel)
        assertTrue(context.ocrKeywords.isEmpty())
    }

    @Test
    fun `isSharp respects blur threshold`() {
        assertFalse(OcrContextExtractor.isSharp(42.5))
        assertTrue(OcrContextExtractor.isSharp(80.0))
        assertTrue(OcrContextExtractor.isSharp(185.3))
    }

    @Test
    fun `detects Elegoo Mega 2560 from front silkscreen without MEGA 2560 label`() {
        val ocr = "COMMUNICATION TX3 14 RX3 15 SDA 20 SCL 21\nELEGOO\nPOWER ANALOG IN A8 A9 A10 DIGITAL"
        val context = OcrContextExtractor.extractActiveContext(ocr, capturedAtMillis = 2_000L)

        assertTrue(context.isActive)
        assertEquals("Arduino Mega 2560", context.deviceLabel)
    }

}