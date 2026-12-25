package com.benchmate.app.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.benchmate.app.domain.LightTriggerDetector
import com.benchmate.app.domain.LightTriggerEvaluation
import com.benchmate.app.domain.LightTriggerState
import com.benchmate.app.model.LightTriggerConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

class LightTriggerRepository(context: Context) {

    private val sensorManager: SensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val lightSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

    val isSensorAvailable: Boolean
        get() = lightSensor != null

    val sensorName: String
        get() = lightSensor?.name ?: "Unavailable"

    fun observeLightTrigger(
        config: LightTriggerConfig = LightTriggerConfig()
    ): Flow<LightTriggerEvaluation> = callbackFlow {
        val sensor = lightSensor
        if (sensor == null) {
            trySend(
                LightTriggerEvaluation(
                    currentLux = 0f,
                    baselineLux = 0f,
                    state = LightTriggerState.TOO_DARK
                )
            )
            close()
            return@callbackFlow
        }

        val detector = LightTriggerDetector(config)
        val lock = Any()
        val recentLuxWindow = ArrayDeque<Float>(MEDIAN_WINDOW_SIZE)
        var pendingTimerJob: Job? = null

        fun filterMedian(rawLux: Float): Float {
            if (recentLuxWindow.size == MEDIAN_WINDOW_SIZE) {
                recentLuxWindow.removeFirst()
            }
            recentLuxWindow.addLast(rawLux.coerceAtLeast(0f))
            val sorted = recentLuxWindow.sorted()
            return sorted[sorted.size / 2]
        }

        fun scheduleTimer(delayMs: Long) {
            pendingTimerJob?.cancel()
            pendingTimerJob = launch {
                delay(delayMs.coerceAtLeast(1L))
                val tickEval = synchronized(lock) {
                    detector.onTimerTick(SystemClock.elapsedRealtime())
                }
                trySend(tickEval)
                if (tickEval.state == LightTriggerState.TRIGGERED && tickEval.cooldownRemainingMs > 0L) {
                    scheduleTimer(tickEval.cooldownRemainingMs)
                }
            }
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val rawLux = event.values.firstOrNull() ?: return
                val nowMs = SystemClock.elapsedRealtime()

                val evaluation = synchronized(lock) {
                    val filteredLux = filterMedian(rawLux)
                    detector.onLuxSample(filteredLux, nowMs)
                }
                trySend(evaluation)

                when (evaluation.state) {
                    LightTriggerState.HOLDING -> {
                        if (pendingTimerJob == null || pendingTimerJob?.isActive == false) {
                            scheduleTimer(evaluation.holdRemainingMs)
                        }
                    }
                    LightTriggerState.TRIGGERED, LightTriggerState.COOLDOWN -> {
                        if (evaluation.cooldownRemainingMs > 0L) {
                            scheduleTimer(evaluation.cooldownRemainingMs)
                        }
                    }
                    else -> {
                        pendingTimerJob?.cancel()
                        pendingTimerJob = null
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        // SENSOR_DELAY_NORMAL (~200 ms) corrisponde al periodo nativo 5 Hz dello STK33F11
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)

        awaitClose {
            pendingTimerJob?.cancel()
            sensorManager.unregisterListener(listener)
        }
    }

    companion object {
        private const val MEDIAN_WINDOW_SIZE = 3
    }
}