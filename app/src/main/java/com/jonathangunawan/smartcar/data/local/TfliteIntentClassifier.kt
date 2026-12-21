package com.jonathangunawan.smartcar.data.local

import android.content.res.AssetManager
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.parser.ActionSpanPrediction
import com.jonathangunawan.smartcar.domain.parser.BioSpanDecoder
import com.jonathangunawan.smartcar.domain.parser.ClauseSplitter
import com.jonathangunawan.smartcar.domain.parser.TextNormalizer
import org.json.JSONArray
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.channels.FileChannel

data class IntentPrediction(
    val intent: IntentLabel,
    val confidence: Float
)

interface IntentClassifier {
    fun predict(clause: String): IntentPrediction

    fun predictSequence(fullCommand: String): List<ActionSpanPrediction> {
        val clauses = ClauseSplitter.split(fullCommand)
        return clauses.mapNotNull { clause ->
            val pred = predict(clause)
            if (pred.intent == IntentLabel.UNKNOWN) null
            else ActionSpanPrediction(clause, pred.intent, pred.confidence)
        }
    }
}

private data class ModelRuntimeConfig(
    val maxSeqLen: Int = 48,
    val maxSubwords: Int = TextNormalizer.DEFAULT_MAX_SUBWORDS,
    val charBuckets: Int = TextNormalizer.DEFAULT_CHAR_BUCKETS,
    val tokenThreshold: Float = BioSpanDecoder.DEFAULT_TOKEN_THRESHOLD,
    val spanThreshold: Float = BioSpanDecoder.DEFAULT_SPAN_THRESHOLD
)

/**
 * Inferensi TFLite v2.1: Dual-input Subword-Aware Additive-Mask Transformer-CNN BIO Tagger (FP32).
 * Memakai direct ByteBuffer (`ByteOrder.nativeOrder()`) + validasi ukuran tensor eksplisit
 * untuk menghindari overhead JNI dan bug array multidimensi pada TFLite Android.
 */
class TfliteIntentClassifier(
    private val assetManager: AssetManager,
    private val modelAssetName: String = "smartcar_intent.tflite",
    private val vocabAssetName: String = "vocab.json",
    private val bioLabelsAssetName: String = "bio_labels.json",
    private val configAssetName: String = "model_config.json"
) : IntentClassifier, AutoCloseable {

    private val config: ModelRuntimeConfig by lazy { loadConfig() }
    private val vocab: Map<String, Int> by lazy { loadVocab() }
    private val oovIndex: Int by lazy { vocab[TextNormalizer.OOV_TOKEN] ?: TextNormalizer.OOV_ID }
    private val bioLabels: List<String> by lazy { loadBioLabels() }
    private val interpreter: Interpreter by lazy { Interpreter(loadModelBuffer()) }

    private var buffersInitialized = false
    private var wordInputIndex = 0
    private var subwordInputIndex = 1
    private lateinit var wordByteBuffer: ByteBuffer
    private lateinit var wordIntBuffer: IntBuffer
    private lateinit var subwordByteBuffer: ByteBuffer
    private lateinit var subwordIntBuffer: IntBuffer
    private lateinit var outputByteBuffer: ByteBuffer
    private lateinit var outputFloatBuffer: FloatBuffer
    private val zeroSubwords: IntArray by lazy { IntArray(config.maxSubwords) }
    private val lock = Any()

    override fun predict(clause: String): IntentPrediction {
        val first = predictSequence(clause).firstOrNull()
        return if (first == null) {
            IntentPrediction(IntentLabel.UNKNOWN, 0f)
        } else {
            IntentPrediction(first.intent, first.confidence)
        }
    }

    override fun predictSequence(fullCommand: String): List<ActionSpanPrediction> {
        val tokens = TextNormalizer.tokenizeForSequence(fullCommand)
        if (tokens.isEmpty()) return emptyList()

        val cfg = config
        val maxLen = cfg.maxSeqLen
        val allSpans = mutableListOf<ActionSpanPrediction>()

        var offset = 0
        while (offset < tokens.size) {
            val end = minOf(offset + maxLen, tokens.size)
            val chunk = tokens.subList(offset, end)
            val probs = runWindow(chunk, cfg)
            val rawChunk = chunk.map { it.raw }
            allSpans.addAll(
                BioSpanDecoder.decode(
                    rawTokens = rawChunk,
                    probs = probs,
                    bioLabels = bioLabels,
                    tokenThreshold = cfg.tokenThreshold,
                    spanThreshold = cfg.spanThreshold
                )
            )
            offset = end
        }
        return allSpans
    }

    private fun runWindow(
        chunk: List<TextNormalizer.SequenceToken>,
        cfg: ModelRuntimeConfig
    ): Array<FloatArray> {
        val maxLen = cfg.maxSeqLen
        val maxSub = cfg.maxSubwords
        val buckets = cfg.charBuckets
        val numLabels = bioLabels.size

        return synchronized(lock) {
            ensureBuffersInitializedLocked(maxLen, maxSub, numLabels)

            wordByteBuffer.clear()
            wordIntBuffer.clear()
            subwordByteBuffer.clear()
            subwordIntBuffer.clear()
            outputByteBuffer.clear()
            outputFloatBuffer.clear()

            for (i in 0 until maxLen) {
                if (i < chunk.size) {
                    val tok = chunk[i].modelToken
                    wordIntBuffer.put(vocab[tok] ?: oovIndex)
                    subwordIntBuffer.put(TextNormalizer.extractSubwordIds(tok, maxSub, buckets))
                } else {
                    wordIntBuffer.put(TextNormalizer.PAD_ID)
                    subwordIntBuffer.put(zeroSubwords)
                }
            }
            wordByteBuffer.rewind()
            subwordByteBuffer.rewind()

            val inputs = Array<Any>(2) { wordByteBuffer }
            inputs[wordInputIndex] = wordByteBuffer
            inputs[subwordInputIndex] = subwordByteBuffer
            val outputs = mapOf(0 to outputByteBuffer)

            interpreter.runForMultipleInputsOutputs(inputs, outputs)

            outputByteBuffer.rewind()
            outputFloatBuffer.rewind()
            Array(maxLen) {
                FloatArray(numLabels).also { row ->
                    outputFloatBuffer.get(row)
                }
            }
        }
    }

    private fun ensureBuffersInitializedLocked(maxLen: Int, maxSub: Int, numLabels: Int) {
        if (buffersInitialized) return

        var wIdx = -1
        var sIdx = -1
        val count = interpreter.inputTensorCount
        for (i in 0 until count) {
            val tensor = interpreter.getInputTensor(i)
            val name = tensor.name().lowercase()
            val rank = tensor.shape().size
            when {
                "subword" in name || rank == 3 -> sIdx = i
                "word" in name || rank == 2 -> wIdx = i
            }
        }
        if (wIdx == -1 || sIdx == -1 || wIdx == sIdx) {
            throw IllegalStateException(
                "Gagal mengenali tensor input TFLite (word=$wIdx, subword=$sIdx, count=$count)"
            )
        }

        val expectedWordBytes = maxLen * Int.SIZE_BYTES
        val expectedSubwordBytes = maxLen * maxSub * Int.SIZE_BYTES
        val expectedOutputBytes = maxLen * numLabels * Float.SIZE_BYTES

        val actualWordBytes = interpreter.getInputTensor(wIdx).numBytes()
        val actualSubwordBytes = interpreter.getInputTensor(sIdx).numBytes()
        val actualOutputBytes = interpreter.getOutputTensor(0).numBytes()

        check(actualWordBytes == expectedWordBytes) {
            "Ukuran tensor word_ids tidak cocok: expected=$expectedWordBytes actual=$actualWordBytes"
        }
        check(actualSubwordBytes == expectedSubwordBytes) {
            "Ukuran tensor subword_ids tidak cocok: expected=$expectedSubwordBytes actual=$actualSubwordBytes"
        }
        check(actualOutputBytes == expectedOutputBytes) {
            "Ukuran tensor output tidak cocok: expected=$expectedOutputBytes actual=$actualOutputBytes"
        }

        wordInputIndex = wIdx
        subwordInputIndex = sIdx

        wordByteBuffer = ByteBuffer.allocateDirect(expectedWordBytes).order(ByteOrder.nativeOrder())
        wordIntBuffer = wordByteBuffer.asIntBuffer()
        subwordByteBuffer = ByteBuffer.allocateDirect(expectedSubwordBytes).order(ByteOrder.nativeOrder())
        subwordIntBuffer = subwordByteBuffer.asIntBuffer()
        outputByteBuffer = ByteBuffer.allocateDirect(expectedOutputBytes).order(ByteOrder.nativeOrder())
        outputFloatBuffer = outputByteBuffer.asFloatBuffer()
        buffersInitialized = true
    }

    private fun loadConfig(): ModelRuntimeConfig {
        return runCatching {
            val raw = assetManager.open(configAssetName).bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            ModelRuntimeConfig(
                maxSeqLen = json.optInt("max_seq_len", 48),
                maxSubwords = json.optInt("max_subwords", TextNormalizer.DEFAULT_MAX_SUBWORDS),
                charBuckets = json.optInt("char_buckets", TextNormalizer.DEFAULT_CHAR_BUCKETS),
                tokenThreshold = json.optDouble(
                    "token_threshold",
                    BioSpanDecoder.DEFAULT_TOKEN_THRESHOLD.toDouble()
                ).toFloat(),
                spanThreshold = json.optDouble(
                    "span_threshold",
                    BioSpanDecoder.DEFAULT_SPAN_THRESHOLD.toDouble()
                ).toFloat()
            )
        }.getOrDefault(ModelRuntimeConfig())
    }

    private fun loadVocab(): Map<String, Int> {
        val raw = assetManager.open(vocabAssetName).bufferedReader().use { it.readText() }
        val json = JSONObject(raw)
        val map = HashMap<String, Int>(json.length())
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = json.getInt(k)
        }
        return map
    }

    private fun loadBioLabels(): List<String> {
        val raw = assetManager.open(bioLabelsAssetName).bufferedReader().use { it.readText() }
        val array = JSONArray(raw)
        return List(array.length()) { index -> array.getString(index) }
    }

    private fun loadModelBuffer(): ByteBuffer {
        return try {
            assetManager.openFd(modelAssetName).use { fd ->
                FileInputStream(fd.fileDescriptor).use { fis ->
                    val channel = fis.channel
                    channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
        } catch (_: Exception) {
            val bytes = assetManager.open(modelAssetName).use { it.readBytes() }
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                rewind()
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            interpreter.close()
        }
    }
}
