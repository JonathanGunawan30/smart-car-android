package com.jonathangunawan.smartcar.data.local

import android.content.res.AssetManager
import com.jonathangunawan.smartcar.domain.model.IntentLabel
import com.jonathangunawan.smartcar.domain.parser.TextNormalizer
import org.json.JSONArray
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.sqrt

data class IntentPrediction(
    val intent: IntentLabel,
    val confidence: Float
)

interface IntentClassifier {
    fun predict(clause: String): IntentPrediction
}

class TfliteIntentClassifier(
    private val assetManager: AssetManager,
    private val modelAssetName: String = "smartcar_intent.tflite",
    private val vocabAssetName: String = "vocab.json",
    private val labelsAssetName: String = "labels.json",
    private val confidenceThreshold: Float = 0.65f
) : IntentClassifier, AutoCloseable {

    private val vocab: Map<String, Int> by lazy { loadVocab() }
    private val vocabSize: Int by lazy { (vocab.values.maxOrNull() ?: 0) + 1 }
    private val oovIndex: Int by lazy { vocab["<OOV>"] ?: 0 }
    private val labels: List<IntentLabel> by lazy { loadLabels() }
    private val interpreter: Interpreter by lazy { Interpreter(loadModelBuffer()) }

    private val lock = Any()

    override fun predict(clause: String): IntentPrediction {
        val normText = TextNormalizer.normalizeForModel(clause)
        if (normText.isBlank()) {
            return IntentPrediction(IntentLabel.UNKNOWN, 0f)
        }

        val input = vectorize(normText)
        val output = Array(1) { FloatArray(labels.size) }

        synchronized(lock) {
            interpreter.run(input, output)
        }

        val probs = output[0]
        var bestIdx = 0
        var bestConf = -1f
        for (i in probs.indices) {
            if (probs[i] > bestConf) {
                bestConf = probs[i]
                bestIdx = i
            }
        }

        val label = labels.getOrElse(bestIdx) { IntentLabel.UNKNOWN }
        return if (bestConf < confidenceThreshold) {
            IntentPrediction(IntentLabel.UNKNOWN, bestConf)
        } else {
            IntentPrediction(label, bestConf)
        }
    }

    private fun vectorize(normText: String): Array<FloatArray> {
        val vec = FloatArray(vocabSize)
        val tokens = normText.split(' ')
        for (tok in tokens) {
            if (tok.isNotEmpty()) {
                val idx = vocab[tok] ?: oovIndex
                if (idx in vec.indices) {
                    vec[idx] += 1f
                }
            }
        }
        var sumSq = 0.0
        for (v in vec) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm > 0f) {
            for (i in vec.indices) {
                vec[i] /= norm
            }
        }
        return arrayOf(vec)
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

    private fun loadLabels(): List<IntentLabel> {
        val raw = assetManager.open(labelsAssetName).bufferedReader().use { it.readText() }
        val array = JSONArray(raw)
        return List(array.length()) { index ->
            IntentLabel.fromRaw(array.getString(index))
        }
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
