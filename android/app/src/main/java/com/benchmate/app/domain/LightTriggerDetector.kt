package com.benchmate.app.domain

import com.benchmate.app.model.LightTriggerConfig

enum class LightTriggerState {
    CALIBRATING,
    TOO_DARK,
    ARMED,
    HOLDING,
    TRIGGERED,
    COOLDOWN
}

data class LightTriggerEvaluation(
    val currentLux: Float,
    val baselineLux: Float,
    val state: LightTriggerState,
    val triggered: Boolean = false,
    val holdElapsedMs: Long = 0L,
    val holdRemainingMs: Long = 0L,
    val cooldownRemainingMs: Long = 0L
)

class LightTriggerDetector(
    private val config: LightTriggerConfig = LightTriggerConfig()
) {
    private data class LuxSample(val timestampMs: Long, val lux: Float)

    private val baselineSamples = ArrayDeque<LuxSample>()
    private var dropStartMs: Long? = null
    private var dimDriftStartMs: Long? = null
    private var cooldownUntilMs: Long = Long.MIN_VALUE
    private var inCooldown: Boolean = false
    private var lastLux: Float = 0f

    fun reset() {
        baselineSamples.clear()
        dropStartMs = null
        dimDriftStartMs = null
        cooldownUntilMs = Long.MIN_VALUE
        inCooldown = false
        lastLux = 0f
    }

    fun onLuxSample(lux: Float, timestampMs: Long): LightTriggerEvaluation {
        val safeLux = lux.coerceAtLeast(0f)
        lastLux = safeLux

        // 1. Cooldown attivo: blocca nuovi trigger
        if (timestampMs < cooldownUntilMs) {
            inCooldown = true
            dropStartMs = null
            dimDriftStartMs = null
            return LightTriggerEvaluation(
                currentLux = safeLux,
                baselineLux = currentBaselineLux(),
                state = LightTriggerState.COOLDOWN,
                triggered = false,
                cooldownRemainingMs = (cooldownUntilMs - timestampMs).coerceAtLeast(0L)
            )
        }

        // 2. Appena termina il cooldown: ricalibra la baseline sulla luce attuale
        //    per impedire loop infiniti se la luce ambiente è cambiata.
        if (inCooldown) {
            inCooldown = false
            dropStartMs = null
            dimDriftStartMs = null
            baselineSamples.clear()
            recordBaselineSample(safeLux, timestampMs)
            val recalibrated = currentBaselineLux()
            return LightTriggerEvaluation(
                currentLux = safeLux,
                baselineLux = recalibrated,
                state = if (recalibrated < config.minBaselineLux) {
                    LightTriggerState.TOO_DARK
                } else {
                    LightTriggerState.ARMED
                }
            )
        }

        // 3. Primo campione: inizializza la baseline
        if (baselineSamples.isEmpty()) {
            recordBaselineSample(safeLux, timestampMs)
            val initialBaseline = currentBaselineLux()
            return LightTriggerEvaluation(
                currentLux = safeLux,
                baselineLux = initialBaseline,
                state = if (initialBaseline < config.minBaselineLux) {
                    LightTriggerState.TOO_DARK
                } else {
                    LightTriggerState.ARMED
                }
            )
        }

        val baseline = currentBaselineLux()

        // 4. Ambiente troppo buio: aggiorna la baseline ma non armare il trigger
        if (baseline < config.minBaselineLux) {
            dropStartMs = null
            dimDriftStartMs = null
            recordBaselineSample(safeLux, timestampMs)
            val updated = currentBaselineLux()
            return LightTriggerEvaluation(
                currentLux = safeLux,
                baselineLux = updated,
                state = if (updated < config.minBaselineLux) {
                    LightTriggerState.TOO_DARK
                } else {
                    LightTriggerState.ARMED
                }
            )
        }

        // 5. Calo netto sotto soglia relativa (30%) o assoluta (<= 2 lx)
        if (isDarkSample(safeLux, baseline)) {
            dimDriftStartMs = null
            val start = dropStartMs ?: timestampMs.also { dropStartMs = it }
            val elapsed = (timestampMs - start).coerceAtLeast(0L)

            return if (elapsed >= config.holdDurationMs) {
                dropStartMs = null
                cooldownUntilMs = timestampMs + config.cooldownMs
                inCooldown = true
                LightTriggerEvaluation(
                    currentLux = safeLux,
                    baselineLux = baseline,
                    state = LightTriggerState.TRIGGERED,
                    triggered = true,
                    holdElapsedMs = elapsed,
                    holdRemainingMs = 0L,
                    cooldownRemainingMs = config.cooldownMs
                )
            } else {
                LightTriggerEvaluation(
                    currentLux = safeLux,
                    baselineLux = baseline,
                    state = LightTriggerState.HOLDING,
                    triggered = false,
                    holdElapsedMs = elapsed,
                    holdRemainingMs = (config.holdDurationMs - elapsed).coerceAtLeast(0L)
                )
            }
        }

        // 6. Ombra intermedia (tra 30% e 70%): mano in avvicinamento.
        //    Congela la baseline e la riadatta solo se resta così per >= 2s.
        dropStartMs = null
        if (safeLux < baseline * BASELINE_FREEZE_RATIO) {
            val driftStart = dimDriftStartMs ?: timestampMs.also { dimDriftStartMs = it }
            if (timestampMs - driftStart >= config.baselineWindowMs) {
                baselineSamples.clear()
                recordBaselineSample(safeLux, timestampMs)
                dimDriftStartMs = null
            }
            val currentBase = currentBaselineLux()
            return LightTriggerEvaluation(
                currentLux = safeLux,
                baselineLux = currentBase,
                state = if (currentBase < config.minBaselineLux) {
                    LightTriggerState.TOO_DARK
                } else {
                    LightTriggerState.ARMED
                }
            )
        }

        // 7. Luce stabile o in aumento: aggiorna la baseline mobile
        dimDriftStartMs = null
        recordBaselineSample(safeLux, timestampMs)
        val updatedBaseline = currentBaselineLux()

        return LightTriggerEvaluation(
            currentLux = safeLux,
            baselineLux = updatedBaseline,
            state = if (updatedBaseline < config.minBaselineLux) {
                LightTriggerState.TOO_DARK
            } else {
                LightTriggerState.ARMED
            }
        )
    }

    fun onTimerTick(timestampMs: Long): LightTriggerEvaluation =
        onLuxSample(lastLux, timestampMs)

    private fun isDarkSample(lux: Float, baseline: Float): Boolean =
        lux <= config.absoluteDarkLuxThreshold || lux < baseline * config.dropRatioThreshold

    private fun recordBaselineSample(lux: Float, timestampMs: Long) {
        baselineSamples.addLast(LuxSample(timestampMs, lux))
        val cutoff = timestampMs - config.baselineWindowMs
        while (baselineSamples.size > 1 && baselineSamples.first().timestampMs < cutoff) {
            baselineSamples.removeFirst()
        }
    }

    private fun currentBaselineLux(): Float {
        if (baselineSamples.isEmpty()) return 0f
        var sum = 0f
        for (sample in baselineSamples) {
            sum += sample.lux
        }
        return sum / baselineSamples.size
    }

    companion object {
        private const val BASELINE_FREEZE_RATIO = 0.70f
    }
}