package com.jonathangunawan.smartcar.domain.parser

/**
 * Prapemrosesan teks bilingual (ID + EN + Slang) identik dengan `smart-car-model/text_utils.py`
 * agar tokenisasi, normalisasi `<NUM>`, dan hashing subword FNV-1a cocok bit-exact dengan TFLite.
 */
object TextNormalizer {

    const val PAD_TOKEN = "<PAD>"
    const val OOV_TOKEN = "<OOV>"
    const val NUM_TOKEN = "<NUM>"

    const val PAD_ID = 0
    const val OOV_ID = 1
    const val NUM_ID = 2

    const val DEFAULT_MAX_SUBWORDS = 8
    const val DEFAULT_CHAR_BUCKETS = 2048

    data class SequenceToken(
        val raw: String,
        val modelToken: String
    )

    val NUMBER_WORDS: Map<String, Double> = linkedMapOf(
        "nol" to 0.0,
        "setengah" to 0.5,
        "seperempat" to 0.25,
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

    private val idUnits = mapOf(
        "nol" to 0.0, "satu" to 1.0, "dua" to 2.0, "tiga" to 3.0, "empat" to 4.0,
        "lima" to 5.0, "enam" to 6.0, "tujuh" to 7.0, "delapan" to 8.0, "sembilan" to 9.0,
        "sepuluh" to 10.0, "sebelas" to 11.0
    )

    private val enUnits = mapOf(
        "zero" to 0.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0,
        "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0,
        "ten" to 10.0, "eleven" to 11.0, "twelve" to 12.0, "thirteen" to 13.0, "fourteen" to 14.0,
        "fifteen" to 15.0, "sixteen" to 16.0, "seventeen" to 17.0, "eighteen" to 18.0, "nineteen" to 19.0
    )

    private val enTens = mapOf(
        "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "fifty" to 50.0,
        "sixty" to 60.0, "seventy" to 70.0, "eighty" to 80.0, "ninety" to 90.0
    )

    private val singleNumWords: Set<String> = setOf(
        // Indonesian
        "nol", "setengah", "seperempat",
        "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan",
        "sepuluh", "sebelas", "belas", "puluh", "seratus", "ratus",
        // English
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
        "seventeen", "eighteen", "nineteen", "twenty", "thirty", "forty", "fifty",
        "sixty", "seventy", "eighty", "ninety", "hundred", "half", "quarter"
    )

    private val sortedNumberRegexes: List<Pair<Regex, Double>> = NUMBER_WORDS.entries
        .sortedByDescending { it.key.length }
        .map { (word, value) -> Regex("""\b${Regex.escape(word)}\b""") to value }

    private val contractionReplacements: List<Pair<Regex, String>> = listOf(
        Regex("""\bdon't\b""") to "dont",
        Regex("""\bcan't\b""") to "cant",
        Regex("""\bwon't\b""") to "wont",
        Regex("""\bdoesn't\b""") to "doesnt",
        Regex("""\bdidn't\b""") to "didnt",
        Regex("""\bisn't\b""") to "isnt",
        Regex("""\baren't\b""") to "arent",
        Regex("""\bshouldn't\b""") to "shouldnt",
        Regex("""\bwouldn't\b""") to "wouldnt"
    )

    private val attachedUnitRegex = Regex(
        """(\d+(?:\.\d+)?)(centimeters|centimeter|sentimeter|degrees|degree|minutes|minute|seconds|second|meters|meter|metres|metre|derajat|drajat|persen|percent|detik|sekon|menit|senti|centi|mins|secs|min|sec|deg|dtk|pct|cm|m|s)\b"""
    )
    private val decimalCommaRegex = Regex("""(\d),(\d)""")
    private val numberLiteralExactRegex = Regex("""^\d+(?:\.\d+)?$""")
    private val numberLiteralRegex = Regex("""\b\d+(?:[.,]\d+)?\b""")
    private val dotNumberRegex = Regex("""\b\d+(?:\.\d+)?\b""")
    private val nonDecimalDotRegex = Regex("""(?<!\d)\.(?!\d)""")
    private val nonAsciiWordRegex = Regex("""[^a-z0-9.\s]""")
    private val punctuationRegex = Regex("""[^\w\s<>]""")
    private val whitespaceRegex = Regex("""\s+""")
    private val uTurnHyphenRegex = Regex("""\bu-turn\b""")

    /**
     * Legacy Bag-of-Words normalizer preserved for backwards compatibility.
     */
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

    /**
     * Shared normalizer matching `smart-car-model/text_utils.py::normalize_raw_text`.
     */
    fun normalizeRawForSequence(text: String): String {
        var s = text.lowercase().trim()
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
        s = decimalCommaRegex.replace(s, "$1.$2")
        s = s.replace("\u00b0", " derajat ").replace("%", " persen ")
        s = uTurnHyphenRegex.replace(s, "u turn")
        for ((regex, replacement) in contractionReplacements) {
            s = regex.replace(s, replacement)
        }
        s = attachedUnitRegex.replace(s, "$1 $2")
        s = nonDecimalDotRegex.replace(s, " ")
        s = nonAsciiWordRegex.replace(s, " ")
        s = whitespaceRegex.replace(s, " ").trim()
        return s
    }

    fun isNumericToken(token: String): Boolean =
        numberLiteralExactRegex.matches(token) || token in singleNumWords

    /**
     * Tokenizes raw input into `(raw, modelToken)` pairs with bit-exact parity with Python.
     */
    fun tokenizeForSequence(text: String): List<SequenceToken> {
        val normalized = normalizeRawForSequence(text)
        if (normalized.isEmpty()) return emptyList()

        return normalized.split(' ').mapNotNull { raw ->
            if (raw.isEmpty()) {
                null
            } else {
                val modelTok = if (isNumericToken(raw)) {
                    NUM_TOKEN
                } else {
                    raw
                }
                SequenceToken(raw = raw, modelToken = modelTok)
            }
        }
    }

    /**
     * FNV-1a 32-bit hash mapped into `[1, charBuckets - 1]` (`0` reserved for PAD).
     */
    fun fnv1aBucket(ngram: String, charBuckets: Int = DEFAULT_CHAR_BUCKETS): Int {
        var h = 0x811c9dc5L
        val bytes = ngram.encodeToByteArray()
        for (b in bytes) {
            val unsignedByte = (b.toInt() and 0xFF).toLong()
            h = ((h xor unsignedByte) * 0x01000193L) and 0xFFFFFFFFL
        }
        return (1L + (h % (charBuckets - 1).toLong())).toInt()
    }

    /**
     * Extracts up to `maxSubwords` FNV-1a hashed char 3/4-grams wrapped with `<token>`.
     */
    fun extractSubwordIds(
        modelToken: String,
        maxSubwords: Int = DEFAULT_MAX_SUBWORDS,
        charBuckets: Int = DEFAULT_CHAR_BUCKETS
    ): IntArray {
        val out = IntArray(maxSubwords)
        if (modelToken.isEmpty() || modelToken == PAD_TOKEN || modelToken == NUM_TOKEN) {
            return out
        }

        val wrapped = "<$modelToken>"
        val seen = LinkedHashSet<String>(maxSubwords * 2)
        if (wrapped.length < 3) {
            seen.add(wrapped)
        } else {
            outer@ for (n in 3..4) {
                val limit = wrapped.length - n
                for (i in 0..limit) {
                    seen.add(wrapped.substring(i, i + n))
                    if (seen.size >= maxSubwords) break@outer
                }
            }
        }

        var idx = 0
        for (ng in seen) {
            if (idx >= maxSubwords) break
            out[idx++] = fnv1aBucket(ng, charBuckets)
        }
        return out
    }

    fun extractNumericValue(clause: String): Double? {
        val text = normalizeRawForSequence(clause)
        if (text.isEmpty()) return null

        val digitMatch = dotNumberRegex.find(text)
        if (digitMatch != null) {
            return digitMatch.value.toDoubleOrNull()
        }

        val tokens = text.split(' ')
        for (i in tokens.indices) {
            val value = parseWordNumberAt(tokens, i)
            if (value != null) return value
        }
        return null
    }

    private fun parseWordNumberAt(tokens: List<String>, start: Int): Double? {
        val n = tokens.size
        if (start >= n) return null
        val w = tokens[start]

        when (w) {
            "setengah", "half" -> return 0.5
            "seperempat", "quarter" -> return 0.25
        }

        if (w in enUnits && start + 3 < n &&
            tokens[start + 1] == "and" &&
            tokens[start + 2] == "a" &&
            tokens[start + 3] == "half"
        ) {
            return enUnits.getValue(w) + 0.5
        }
        if (w in idUnits && start + 1 < n && tokens[start + 1] == "setengah") {
            return idUnits.getValue(w) + 0.5
        }

        // Indonesian composable numbers (e.g., "dua ratus dua puluh lima")
        if (w in idUnits || w == "seratus") {
            var total = 0.0
            var idx = start
            if (tokens[idx] == "seratus") {
                total += 100.0
                idx++
            } else if (idx + 1 < n && tokens[idx] in idUnits && tokens[idx + 1] == "ratus") {
                total += idUnits.getValue(tokens[idx]) * 100.0
                idx += 2
            }

            if (idx < n && tokens[idx] in idUnits) {
                if (idx + 1 < n && tokens[idx + 1] == "puluh") {
                    total += idUnits.getValue(tokens[idx]) * 10.0
                    idx += 2
                    if (idx < n && tokens[idx] in idUnits) {
                        total += idUnits.getValue(tokens[idx])
                        idx++
                    }
                } else if (idx + 1 < n && tokens[idx + 1] == "belas") {
                    total += idUnits.getValue(tokens[idx]) + 10.0
                    idx += 2
                } else {
                    total += idUnits.getValue(tokens[idx])
                    idx++
                }
            }

            if (idx < n && tokens[idx] == "setengah") {
                total += 0.5
                idx++
            }
            if (idx > start) return total
        }

        // English composable numbers (e.g., "one hundred eighty", "forty five")
        if (w in enUnits || w in enTens) {
            var total = 0.0
            var idx = start
            if (idx + 1 < n && tokens[idx] in enUnits && tokens[idx + 1] == "hundred") {
                total += enUnits.getValue(tokens[idx]) * 100.0
                idx += 2
                if (idx < n && tokens[idx] == "and") {
                    idx++
                }
            }

            if (idx < n && tokens[idx] in enTens) {
                total += enTens.getValue(tokens[idx])
                idx++
                val unit = if (idx < n) enUnits[tokens[idx]] else null
                if (unit != null && unit < 10.0) {
                    total += unit
                    idx++
                }
            } else if (idx < n && tokens[idx] in enUnits) {
                total += enUnits.getValue(tokens[idx])
                idx++
            }

            if (idx + 2 < n &&
                tokens[idx] == "and" &&
                tokens[idx + 1] == "a" &&
                tokens[idx + 2] == "half"
            ) {
                total += 0.5
                idx += 3
            }
            if (idx > start) return total
        }

        return null
    }
}
