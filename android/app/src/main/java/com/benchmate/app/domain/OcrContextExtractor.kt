package com.benchmate.app.domain

import com.benchmate.app.model.ActiveContext

object OcrContextExtractor {

    private data class DeviceRule(
        val label: String,
        val patterns: List<Regex>
    )

    private val knownDevices = listOf(
        DeviceRule(
            label = "Arduino Mega 2560",
            patterns = listOf(
                Regex("""\bMEGA\s*2560\b"""),
                Regex("""\bATMEGA\s*2560\b"""),
                Regex("""\bA000067\b"""),
                Regex("""\bCOMMUNICATION\b"""),
                Regex("""\b(TX|RX)[123]\b"""),
                Regex("""\bSDA\s*20\b"""),
                Regex("""\bSCL\s*21\b"""),
                Regex("""\bA(8|9|1[0-5])\b"""),
                Regex("""(ELEGOO|ELEGO0|ELEGCO|ELEGO\.COM).*(POWER|ANALOG|DIGITAL|IOREF|ICSP|RESET)"""),
                Regex("""(POWER|ANALOG|DIGITAL|IOREF|ICSP|RESET).*(ELEGOO|ELEGO0|ELEGCO|ELEGO\.COM)""")
            )
        ),
        DeviceRule(
            label = "HC-SR04 Ultrasonic Sensor",
            patterns = listOf(
                Regex("""\bHC[\s\-]?SR04\b"""),
                Regex("""\bSR04\b""")
            )
        ),
        DeviceRule(
            label = "L298N Motor Driver",
            patterns = listOf(
                Regex("""\bL298N?\b""")
            )
        ),
        DeviceRule(
            label = "DHT11 / DHT22 Sensor",
            patterns = listOf(
                Regex("""\bDHT\s*11\b"""),
                Regex("""\bDHT\s*22\b""")
            )
        ),
        DeviceRule(
            label = "MPU-6050 IMU",
            patterns = listOf(
                Regex("""\bMPU[\s\-]?6050\b"""),
                Regex("""\bGY[\s\-]?521\b""")
            )
        ),
        DeviceRule(
            label = "RC522 RFID Module",
            patterns = listOf(
                Regex("""\bRC\s*522\b"""),
                Regex("""\bMFRC\s*522\b""")
            )
        )
    )

    private val tokenRegex = Regex("""[A-Z0-9][A-Z0-9\-/]{1,}""")

    fun isSharp(laplacianVariance: Double, threshold: Double = DEFAULT_BLUR_THRESHOLD): Boolean =
        laplacianVariance >= threshold

    fun extractActiveContext(
        rawOcrText: String,
        capturedAtMillis: Long = 0L
    ): ActiveContext {
        val cleaned = rawOcrText.trim()
        if (cleaned.isEmpty()) {
            return ActiveContext(capturedAtMillis = capturedAtMillis)
        }

        val upper = cleaned.uppercase().replace(Regex("""\s+"""), " ")

        val matchedDevice = knownDevices.firstOrNull { rule ->
            rule.patterns.any { pattern -> pattern.containsMatchIn(upper) }
        }?.label

        val keywords = tokenRegex.findAll(upper)
            .map { it.value }
            .filter { token -> token.length >= 2 }
            .distinct()
            .take(MAX_KEYWORDS)
            .toList()

        val label = matchedDevice ?: keywords.firstOrNull().orEmpty()

        return ActiveContext(
            deviceLabel = label,
            ocrKeywords = keywords,
            rawOcrText = cleaned,
            capturedAtMillis = capturedAtMillis
        )
    }

    const val DEFAULT_BLUR_THRESHOLD: Double = 80.0
    private const val MAX_KEYWORDS: Int = 8
}