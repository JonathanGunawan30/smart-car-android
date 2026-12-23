package com.jonathangunawan.smartcar.domain.parser

import com.jonathangunawan.smartcar.domain.model.IntentLabel

data class ActionSpanPrediction(
    val spanText: String,
    val intent: IntentLabel,
    val confidence: Float
)

/**
 * Mengonversi matriks probabilitas BIO dari model Transformer-CNN menjadi daftar span aksi.
 * Logika identik dengan `smart-car-model/text_utils.py::decode_bio_spans`.
 */
object BioSpanDecoder {
    const val DEFAULT_TOKEN_THRESHOLD = 0.50f
    const val DEFAULT_SPAN_THRESHOLD = 0.60f
    const val DEFAULT_ORPHAN_PAUSE_CONFIDENCE = 0.75f
    const val DEFAULT_WINDOW_OVERLAP = 24

    private data class IndexedSpan(
        val start: Int,
        val end: Int,
        val prediction: ActionSpanPrediction
    )

    private val unitAndFillerTokens: Set<String> = setOf(
        // Distance
        "meter", "meters", "metre", "metres", "m",
        "cm", "centimeter", "centimeters", "sentimeter", "senti", "centi",
        // Time
        "detik", "sekon", "dtk", "menit",
        "second", "seconds", "sec", "secs", "s",
        "minute", "minutes", "min", "mins",
        // Angle
        "derajat", "drajat", "degree", "degrees", "deg",
        // Percent
        "persen", "percent", "pct",
        // Fillers / prepositions
        "selama", "sejauh", "for", "to", "ke", "di", "yang", "and", "a", "of"
    )

    private val orphanTimeUnits: Set<String> = setOf(
        "detik", "sekon", "dtk", "menit",
        "second", "seconds", "sec", "secs",
        "minute", "minutes", "min", "mins"
    )

    private val negationGuardTokens: Set<String> = setOf(
        "jangan", "tidak", "bukan", "gak", "ga", "nggak", "enggak", "gausah", "batal",
        "dont", "not", "never", "no"
    )

    private val diamSlipBigrams: Set<Pair<String, String>> = setOf(
        "di" to "yang",
        "di" to "am"
    )

    private val diamSlipUnigrams: Set<String> = setOf("diyam")

    fun isParameterOnlyToken(rawToken: String): Boolean =
        TextNormalizer.isNumericToken(rawToken) || rawToken in unitAndFillerTokens

    fun decode(
        rawTokens: List<String>,
        probs: Array<FloatArray>,
        bioLabels: List<String>,
        tokenThreshold: Float = DEFAULT_TOKEN_THRESHOLD,
        spanThreshold: Float = DEFAULT_SPAN_THRESHOLD,
        recoverOrphanPause: Boolean = true
    ): List<ActionSpanPrediction> {
        val steps = minOf(rawTokens.size, probs.size)
        val emitted = mutableListOf<IndexedSpan>()
        val consumed = BooleanArray(steps)

        var currentIntent: IntentLabel? = null
        var currentStart: Int? = null
        var currentEnd = 0
        val currentTokens = mutableListOf<String>()
        val currentProbs = mutableListOf<Float>()

        fun flush() {
            val intent = currentIntent
            val start = currentStart
            if (intent != null && start != null && currentTokens.isNotEmpty()) {
                val meanConf = currentProbs.sum() / currentProbs.size
                if (meanConf >= spanThreshold && currentTokens.any {
                        !isParameterOnlyToken(it) && it !in negationGuardTokens
                    }
                ) {
                    emitted.add(
                        IndexedSpan(
                            start = start,
                            end = currentEnd,
                            prediction = ActionSpanPrediction(
                                spanText = currentTokens.joinToString(" "),
                                intent = intent,
                                confidence = meanConf
                            )
                        )
                    )
                    for (k in start until currentEnd) {
                        consumed[k] = true
                    }
                }
            }
            currentIntent = null
            currentStart = null
            currentEnd = 0
            currentTokens.clear()
            currentProbs.clear()
        }

        for (t in 0 until steps) {
            val row = probs[t]
            if (row.isEmpty()) {
                flush()
                continue
            }
            var bestIdx = 0
            var bestProb = row[0]
            for (idx in 1 until row.size) {
                if (row[idx] > bestProb) {
                    bestProb = row[idx]
                    bestIdx = idx
                }
            }

            val label = bioLabels.getOrElse(bestIdx) { "O" }
            if (bestProb < tokenThreshold || label == "O") {
                flush()
                continue
            }

            val dashIdx = label.indexOf('-')
            if (dashIdx <= 0 || dashIdx >= label.lastIndex) {
                flush()
                continue
            }
            val prefix = label.substring(0, dashIdx)
            val intent = IntentLabel.fromRaw(label.substring(dashIdx + 1))
            if (intent == IntentLabel.UNKNOWN) {
                flush()
                continue
            }

            when (prefix) {
                "B" -> {
                    flush()
                    currentIntent = intent
                    currentStart = t
                    currentEnd = t + 1
                    currentTokens.add(rawTokens[t])
                    currentProbs.add(bestProb)
                }
                "I" -> {
                    if (currentIntent == intent) {
                        currentEnd = t + 1
                        currentTokens.add(rawTokens[t])
                        currentProbs.add(bestProb)
                    } else {
                        // Never promote a stray I- tag on a pure unit/number/filler token into a new span
                        if (isParameterOnlyToken(rawTokens[t])) {
                            flush()
                            continue
                        }
                        flush()
                        currentIntent = intent
                        currentStart = t
                        currentEnd = t + 1
                        currentTokens.add(rawTokens[t])
                        currentProbs.add(bestProb)
                    }
                }
                else -> flush()
            }
        }

        flush()

        if (recoverOrphanPause && emitted.isNotEmpty()) {
            val baseSpans = emitted.toList()
            var i = 0
            while (i < steps) {
                if (consumed[i] || !TextNormalizer.isNumericToken(rawTokens[i])) {
                    i++
                    continue
                }

                var numEnd = i
                while (
                    numEnd < steps &&
                    !consumed[numEnd] &&
                    TextNormalizer.isNumericToken(rawTokens[numEnd]) &&
                    (numEnd - i) < 3
                ) {
                    numEnd++
                }

                if (numEnd < steps && !consumed[numEnd] && rawTokens[numEnd] in orphanTimeUnits) {
                    var negated = false
                    var look = i - 1
                    var checked = 0
                    while (look >= 0 && checked < 3 && !consumed[look]) {
                        if (rawTokens[look] in negationGuardTokens) {
                            negated = true
                            break
                        }
                        look--
                        checked++
                    }

                    if (!negated) {
                        val hasSpanBefore = baseSpans.any { it.end <= i }
                        val hasSpanAfter = baseSpans.any { it.start > numEnd }
                        val precededByDiamSlip = (
                            i >= 2 &&
                                !consumed[i - 2] &&
                                !consumed[i - 1] &&
                                (rawTokens[i - 2] to rawTokens[i - 1]) in diamSlipBigrams
                            ) || (
                            i >= 1 &&
                                !consumed[i - 1] &&
                                rawTokens[i - 1] in diamSlipUnigrams
                            )

                        if ((hasSpanBefore && hasSpanAfter) || precededByDiamSlip) {
                            val spanText = rawTokens.subList(i, numEnd + 1).joinToString(" ")
                            emitted.add(
                                IndexedSpan(
                                    start = i,
                                    end = numEnd + 1,
                                    prediction = ActionSpanPrediction(
                                        spanText = spanText,
                                        intent = IntentLabel.STOP,
                                        confidence = DEFAULT_ORPHAN_PAUSE_CONFIDENCE
                                    )
                                )
                            )
                            for (k in i..numEnd) {
                                consumed[k] = true
                            }
                        }
                    }

                    i = numEnd + 1
                    continue
                }

                i++
            }

            emitted.sortBy { it.start }
        }

        return emitted.map { it.prediction }
    }

    /**
     * Stitches overlapping sliding-window probability matrices into a single full-length sequence
     * so commands exceeding [maxLen] tokens do not lose span context at chunk boundaries.
     */
    fun stitchWindowedProbs(
        totalTokens: Int,
        maxLen: Int,
        overlap: Int = DEFAULT_WINDOW_OVERLAP,
        runWindow: (start: Int, end: Int) -> Array<FloatArray>
    ): Array<FloatArray> {
        if (totalTokens <= 0) return emptyArray()
        if (totalTokens <= maxLen) {
            val single = runWindow(0, totalTokens)
            return Array(totalTokens) { idx -> single[idx] }
        }

        val effOverlap = (minOf(overlap, maxLen / 2) / 2) * 2
        val half = effOverlap / 2
        val stride = maxOf(1, maxLen - effOverlap)

        val stitched = arrayOfNulls<FloatArray>(totalTokens)
        var winStart = 0
        while (winStart < totalTokens) {
            val winEnd = minOf(winStart + maxLen, totalTokens)
            val winProbs = runWindow(winStart, winEnd)
            val keepStart = if (winStart == 0) 0 else winStart + half
            val keepEnd = if (winEnd == totalTokens) totalTokens else winEnd - half
            for (g in keepStart until keepEnd) {
                stitched[g] = winProbs[g - winStart]
            }
            if (winEnd == totalTokens) break
            winStart += stride
        }

        return Array(totalTokens) { idx ->
            stitched[idx] ?: error("Missing stitched probability row at index $idx")
        }
    }
}
