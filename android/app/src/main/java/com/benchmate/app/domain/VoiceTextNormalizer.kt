package com.benchmate.app.domain

object VoiceTextNormalizer {

    private val whitespaceRegex = Regex("""\s+""")
    private val markdownCharsRegex = Regex("""[*_`#>\[\]]""")

    private val technicalReplacements: List<Pair<Regex, String>> = listOf(
        Regex("""\bi\s*(?:due|2)\s*(?:c|ci|si)\b""", RegexOption.IGNORE_CASE) to "I2C",
        Regex("""\bi2\s+c\b""", RegexOption.IGNORE_CASE) to "I2C",
        Regex("""\bp\s*w\s*m\b""", RegexOption.IGNORE_CASE) to "PWM",
        Regex("""\bs\s*p\s*i\b""", RegexOption.IGNORE_CASE) to "SPI",
        Regex("""\bu\s*a\s*r\s*t\b""", RegexOption.IGNORE_CASE) to "UART",
        Regex("""\bg\s*n\s*d\b""", RegexOption.IGNORE_CASE) to "GND",
        Regex("""\bs\s*d\s*a\b""", RegexOption.IGNORE_CASE) to "SDA",
        Regex("""\bs\s*c\s*l\b""", RegexOption.IGNORE_CASE) to "SCL",
        Regex("""\ba\s*zero\b""", RegexOption.IGNORE_CASE) to "A0"
    )

    fun normalizeQuestion(raw: String): String {
        var normalized = raw.trim().replace(whitespaceRegex, " ")
        for ((pattern, replacement) in technicalReplacements) {
            normalized = pattern.replace(normalized, replacement)
        }
        return normalized
    }

    fun sanitizeForTts(raw: String, maxChars: Int = MAX_TTS_CHARS): String {
        val cleaned = raw
            .replace(markdownCharsRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take(maxChars).trimEnd() + "..."
    }

    fun mapSpeechErrorCode(errorCode: Int): String = when (errorCode) {
        1 -> "Timeout di rete durante il riconoscimento vocale."
        2 -> "Errore di rete (usa l'input testuale se sei offline)."
        3 -> "Errore registrazione audio dal microfono."
        4 -> "Errore del servizio di riconoscimento vocale."
        5 -> "Errore client del microfono."
        6 -> "Nessuna voce rilevata: riprova a parlare."
        7 -> "Non ho capito la domanda: riprova o scrivila qui sotto."
        8 -> "Riconoscimento vocale occupato, riprova tra un attimo."
        9 -> "Permesso microfono (RECORD_AUDIO) mancante."
        12, 13 -> "Lingua italiana non disponibile per il riconoscimento vocale."
        else -> "Errore riconoscimento vocale (codice $errorCode)."
    }

    const val MAX_TTS_CHARS: Int = 500
}