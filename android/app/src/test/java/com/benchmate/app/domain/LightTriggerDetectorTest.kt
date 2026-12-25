package com.benchmate.app.domain

import com.benchmate.app.model.LightTriggerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LightTriggerDetectorTest {

    private val defaultConfig = LightTriggerConfig()

    @Test
    fun `does not trigger when ambient baseline is too dark`() {
        val detector = LightTriggerDetector(defaultConfig)

        val e1 = detector.onLuxSample(lux = 3.0f, timestampMs = 0L)
        val e2 = detector.onLuxSample(lux = 0.0f, timestampMs = 500L)
        val e3 = detector.onLuxSample(lux = 0.0f, timestampMs = 1_000L)

        assertEquals(LightTriggerState.TOO_DARK, e1.state)
        assertFalse(e2.triggered)
        assertFalse(e3.triggered)
    }

    @Test
    fun `brief shadow shorter than 400ms does not trigger`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 100f, timestampMs = 0L)
        val holding = detector.onLuxSample(lux = 5f, timestampMs = 500L)
        val stillHolding = detector.onLuxSample(lux = 5f, timestampMs = 800L) // 300ms < 400ms
        val recovered = detector.onLuxSample(lux = 98f, timestampMs = 850L)

        assertEquals(LightTriggerState.HOLDING, holding.state)
        assertFalse(holding.triggered)
        assertEquals(LightTriggerState.HOLDING, stillHolding.state)
        assertFalse(stillHolding.triggered)
        assertEquals(LightTriggerState.ARMED, recovered.state)
    }

    @Test
    fun `relative drop below 30 percent held for 400ms fires trigger`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 100f, timestampMs = 0L)
        detector.onLuxSample(lux = 100f, timestampMs = 500L)

        val startDrop = detector.onLuxSample(lux = 20f, timestampMs = 1_000L)
        assertEquals(LightTriggerState.HOLDING, startDrop.state)
        assertEquals(400L, startDrop.holdRemainingMs)

        val fired = detector.onTimerTick(timestampMs = 1_400L)
        assertTrue(fired.triggered)
        assertEquals(LightTriggerState.TRIGGERED, fired.state)
    }

    @Test
    fun `absolute dark threshold 2 lux held for 400ms fires trigger`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 6.0f, timestampMs = 0L)
        detector.onLuxSample(lux = 2.0f, timestampMs = 100L)
        val fired = detector.onLuxSample(lux = 2.0f, timestampMs = 500L)

        assertTrue(fired.triggered)
        assertEquals(LightTriggerState.TRIGGERED, fired.state)
    }

    @Test
    fun `cooldown blocks re-trigger for 3000ms then allows next trigger`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 120f, timestampMs = 0L)
        detector.onLuxSample(lux = 0f, timestampMs = 1_000L)
        val first = detector.onLuxSample(lux = 0f, timestampMs = 1_400L)
        assertTrue(first.triggered)

        val inCooldown = detector.onLuxSample(lux = 0f, timestampMs = 3_000L)
        assertEquals(LightTriggerState.COOLDOWN, inCooldown.state)
        assertFalse(inCooldown.triggered)

        detector.onLuxSample(lux = 120f, timestampMs = 4_500L)
        detector.onLuxSample(lux = 5f, timestampMs = 5_000L)
        val second = detector.onLuxSample(lux = 5f, timestampMs = 5_400L)
        assertTrue(second.triggered)
    }

    @Test
    fun `rolling baseline adapts over 2 second window`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 50f, timestampMs = 0L)
        detector.onLuxSample(lux = 200f, timestampMs = 1_500L)
        val eval = detector.onLuxSample(lux = 200f, timestampMs = 3_000L)

        assertEquals(200f, eval.baselineLux, 0.01f)
        assertEquals(LightTriggerState.ARMED, eval.state)
    }

    @Test
    fun `approaching hand shadow does not collapse baseline before trigger`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 100f, timestampMs = 0L)
        val approaching = detector.onLuxSample(lux = 55f, timestampMs = 5_000L)
        assertEquals(100f, approaching.baselineLux, 0.01f)
        assertEquals(LightTriggerState.ARMED, approaching.state)

        val holding = detector.onLuxSample(lux = 20f, timestampMs = 5_150L)
        assertEquals(LightTriggerState.HOLDING, holding.state)

        val fired = detector.onTimerTick(timestampMs = 5_550L)
        assertTrue(fired.triggered)
        assertEquals(LightTriggerState.TRIGGERED, fired.state)
    }

    @Test
    fun `does not re-trigger in loop when ambient light stays lower after cooldown`() {
        val detector = LightTriggerDetector(defaultConfig)

        detector.onLuxSample(lux = 100f, timestampMs = 0L)
        detector.onLuxSample(lux = 15f, timestampMs = 1_000L)
        val first = detector.onLuxSample(lux = 15f, timestampMs = 1_400L)
        assertTrue(first.triggered)

        // Fine cooldown (1400 + 3000 = 4400 ms) con luce ancora a 15 lx:
        // deve ricalibrare la baseline a 15 lx e NON ri-scattare in loop.
        val afterCooldown = detector.onTimerTick(timestampMs = 4_400L)
        assertFalse(afterCooldown.triggered)
        assertEquals(LightTriggerState.ARMED, afterCooldown.state)
        assertEquals(15f, afterCooldown.baselineLux, 0.01f)

        val steady = detector.onLuxSample(lux = 15f, timestampMs = 5_000L)
        assertFalse(steady.triggered)
        assertEquals(LightTriggerState.ARMED, steady.state)
    }
}