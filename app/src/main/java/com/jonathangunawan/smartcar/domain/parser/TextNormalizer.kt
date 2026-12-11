package com.jonathangunawan.smartcar.domain.parser

/**
 * Prapemrosesan teks identik dengan pipeline Python (`smart-car-model`)
 * agar vektor Bag-of-Words L2-Normalized cocok 100% dengan `vocab.json` & `smartcar_intent.tflite`.
 */
object TextNormalizer {

    val NUMBER_WORDS: Map<String, Double> = linkedMapOf(
        "nol" to 0.0,
        "setengah" to 0.5,
        "satu setengah" to 1.5,
        "dua setengah" to 2.5,
        "satu" to 1.0,
        "dua" to 2.0,
        "tiga" to 3.0,
        "empat" to 4.0,
        "lima" to 5.0,
        "enam" to 6.0,
        "tujuh" to 7.0,
        "delapan" to 8.0,
        "sembilan" to 9.0,
        "sepuluh" to 10.0,
        "sebelas" to 11.0,
        "dua belas" to 12.0,
        "lima belas" to 15.0,
        "dua puluh" to 20.0,
        "dua puluh lima" to 25.0,
        "tiga puluh" to 30.0,
        "empat puluh" to 40.0,
        "empat puluh lima" to 45.0,
        "lima puluh" to 50.0,
        "enam puluh" to 60.0,
        "tujuh puluh" to 70.0,
        "delapan puluh" to 80.0,
        "sembilan puluh" to 90.0,
        "seratus" to 100.0,
        "seratus dua puluh" to 120.0,
        "seratus lima puluh" to 150.0,
        "seratus delapan puluh" to 180.0,
        "dua ratus" to 200.0,
        "dua ratus dua puluh" to 220.0,
        "dua ratus lima puluh" to 250.0,
        "dua ratus lima puluh lima" to 255.0
    )

    private val sortedNumberRegexes: List<Pair<Regex, Double>> = NUMBER_WORDS.entries
        .sortedByDescending { it.key.length }
        .map { (word, value) -> Regex("""\b${Regex.escape(word)}\b""") to value }

    private val decimalCommaRegex = Regex("""(\d),(\d)""")
    private val numberLiteralRegex = Regex("""\b\d+(?:[.,]\d+)?\b""")
    private val dotNumberRegex = Regex("""\b\d+(?:\.\d+)?\b""")
    private val punctuationRegex = Regex("""[^\w\s<>]""")
    private val whitespaceRegex = Regex("""\s+""")

    fun normalizeForModel(clause: String): String {
        var text = clause.lowercase().trim()
            .replace("°", " derajat ")
            .replace("%", " persen ")

        for ((regex, _) in sortedNumberRegexes) {
            text = regex.replace(text, " <NUM> ")
        }

        text = numberLiteralRegex.replace(text, " <NUM> ")
        text = punctuationRegex.replace(text, " ")
        text = whitespaceRegex.replace(text, " ").trim()
        return text
    }

    fun extractNumericValue(clause: String): Double? {
        val text = clause.lowercase()
            .replace("°", " derajat ")
            .replace("%", " persen ")
            .let { decimalCommaRegex.replace(it, "$1.$2") }

        val digitMatch = dotNumberRegex.find(text)
        if (digitMatch != null) {
            return digitMatch.value.toDoubleOrNull()
        }

        for ((regex, value) in sortedNumberRegexes) {
            if (regex.containsMatchIn(text)) {
                return value
            }
        }

        return null
    }
}
