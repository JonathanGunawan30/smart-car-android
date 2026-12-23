package com.jonathangunawan.smartcar.data.remote

import com.jonathangunawan.smartcar.domain.model.ActionStep
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.MoveDirection
import com.jonathangunawan.smartcar.domain.model.RobotAction
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.domain.parser.ActionParameterExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class LlmPlanResponse(
    val voiceReply: String,
    val steps: List<ActionStep>
) {
    val actions: List<RobotAction>
        get() = steps.map { it.action }
}

class LlmRouterClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()
) {
    suspend fun query(
        userCommand: String,
        settings: AppSettings
    ): Result<LlmPlanResponse> = withContext(Dispatchers.IO) {
        val cal = settings.normalized()
        val rawUrl = cal.routerUrl
        val modelName = cal.routerModel
        val apiKey = cal.routerApiKey
        val botName = cal.botName

        if (rawUrl.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("URL Router LLM belum diisi"))
        }
        if (modelName.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Model / Combo belum diisi"))
        }

        return@withContext try {
            val targetUrl = normalizeChatCompletionsUrl(rawUrl)

            val payload = JSONObject().apply {
                put("model", modelName)
                put("temperature", 0.2)
                put("max_tokens", DEFAULT_MAX_TOKENS)
                put("stream", false)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", buildSystemPrompt(botName, cal))
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", userCommand)
                        })
                    }
                )
            }

            val requestBuilder = Request.Builder()
                .url(targetUrl)
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")

            if (apiKey.isNotEmpty()) {
                requestBuilder.header("Authorization", "Bearer $apiKey")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("HTTP ${response.code}: ${extractErrorMessage(rawBody)}")
                    )
                }

                val finishReason = extractFinishReason(rawBody)
                if (finishReason.equals("length", ignoreCase = true)) {
                    return@withContext Result.failure(
                        IllegalStateException("Output LLM terpotong batas token (finish_reason=length)")
                    )
                }

                val content = extractAssistantContent(rawBody)
                if (content.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Respon AI kosong"))
                }

                val plan = parsePlanJson(content, cal)
                Result.success(plan)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_MAX_TOKENS = 1024
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val JSON_BLOCK_REGEX = Regex("""\{[\s\S]*\}""")

        fun normalizeChatCompletionsUrl(rawUrl: String): String {
            var url = rawUrl.trim().trimEnd('/')
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                url = "http://$url"
            }
            url = url.replace("/v1/v1", "/v1")

            url = when {
                url.endsWith("/chat/completions") -> url
                url.endsWith("/v1") || url.endsWith("/openai") -> "$url/chat/completions"
                else -> "$url/v1/chat/completions"
            }
            return url.replace("/v1/v1", "/v1")
        }

        fun extractFinishReason(rawText: String): String? {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) return null
            return try {
                val first = JSONObject(trimmed).optJSONArray("choices")?.optJSONObject(0)
                first?.optString("finish_reason", "")?.takeIf { it.isNotBlank() && it != "null" }
            } catch (_: Exception) {
                if (trimmed.contains("data:")) {
                    var lastReason: String? = null
                    trimmed.lineSequence().forEach { line ->
                        val clean = line.trim()
                        if (clean.startsWith("data:") && !clean.contains("[DONE]")) {
                            runCatching {
                                val chunk = JSONObject(clean.removePrefix("data:").trim())
                                val choice = chunk.optJSONArray("choices")?.optJSONObject(0)
                                val reason = choice?.optString("finish_reason", "")
                                if (!reason.isNullOrBlank() && reason != "null") {
                                    lastReason = reason
                                }
                            }
                        }
                    }
                    lastReason
                } else {
                    null
                }
            }
        }

        fun extractAssistantContent(rawText: String): String {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) return ""

            return try {
                val data = JSONObject(trimmed)
                val choices = data.optJSONArray("choices") ?: return ""
                if (choices.length() == 0) return ""
                val first = choices.getJSONObject(0)
                first.optJSONObject("message")?.optString("content").orEmpty()
            } catch (_: Exception) {
                if (trimmed.contains("data:")) {
                    buildString {
                        trimmed.lineSequence().forEach { line ->
                            val clean = line.trim()
                            if (clean.startsWith("data:") && !clean.contains("[DONE]")) {
                                val jsonPart = clean.removePrefix("data:").trim()
                                runCatching {
                                    val chunk = JSONObject(jsonPart)
                                    val choice = chunk.optJSONArray("choices")?.optJSONObject(0)
                                    val delta = choice?.optJSONObject("delta")?.optString("content")
                                        ?.takeIf { it.isNotEmpty() }
                                        ?: choice?.optJSONObject("message")?.optString("content")
                                        ?: ""
                                    append(delta)
                                }
                            }
                        }
                    }
                } else {
                    throw IllegalStateException("Respon bukan JSON valid: ${trimmed.take(120)}")
                }
            }
        }

        fun parsePlanJson(content: String, settings: AppSettings = AppSettings()): LlmPlanResponse {
            val cal = settings.normalized()
            val stripped = content
                .replace("```json", "", ignoreCase = true)
                .replace("```", "")
                .trim()
            val jsonMatch = JSON_BLOCK_REGEX.find(stripped)?.value
                ?: throw IllegalStateException("Format AI tidak memuat JSON rencana")

            val root = JSONObject(jsonMatch)
            val voiceReply = root.optString("voice_reply", "").trim()
                .ifEmpty { "Perintah diproses." }
            val actionsArray = root.optJSONArray("actions") ?: JSONArray()
            val steps = mutableListOf<ActionStep>()

            for (i in 0 until actionsArray.length()) {
                val obj = actionsArray.optJSONObject(i) ?: continue
                parseActionStep(obj, cal)?.let(steps::add)
            }

            return LlmPlanResponse(voiceReply = voiceReply, steps = steps)
        }

        private fun parseActionStep(obj: JSONObject, cal: AppSettings): ActionStep? {
            val cmd = obj.optString("cmd", "").trim().lowercase()
            val dur = if (obj.has("dur") && !obj.isNull("dur")) {
                obj.optInt("dur", 0).takeIf { it > 0 }?.coerceIn(100, cal.maxActionDurationMs)
            } else {
                null
            }

            val action = when (cmd) {
                "forward" -> RobotAction.Move(MoveDirection.FORWARD, dur)
                "backward" -> RobotAction.Move(MoveDirection.BACKWARD, dur)
                "left" -> RobotAction.Move(MoveDirection.LEFT, dur ?: cal.turn90DegMs)
                "right" -> RobotAction.Move(MoveDirection.RIGHT, dur ?: cal.turn90DegMs)
                "stop" -> RobotAction.Stop(dur)
                "speed" -> RobotAction.SetSpeed(obj.optInt("val", 220).coerceIn(100, 255))
                "light" -> {
                    val rawState = obj.opt("state")
                    val on = when (rawState) {
                        is Boolean -> rawState
                        is Number -> rawState.toInt() != 0
                        is String -> rawState.equals("1", true) ||
                            rawState.equals("true", true) ||
                            rawState.equals("on", true)
                        else -> false
                    }
                    RobotAction.SetLight(on)
                }
                "autodim" -> {
                    val rawState = when {
                        obj.has("state") && !obj.isNull("state") -> obj.opt("state")
                        obj.has("val") && !obj.isNull("val") -> obj.opt("val")
                        else -> null
                    }
                    val on = when (rawState) {
                        is Boolean -> rawState
                        is Number -> rawState.toInt() != 0
                        is String -> rawState.equals("1", true) ||
                            rawState.equals("true", true) ||
                            rawState.equals("on", true)
                        else -> true
                    }
                    RobotAction.SetAutoDim(on)
                }
                "mode" -> RobotAction.SetMode(RobotMode.fromId(obj.optInt("val", 0)))
                else -> null
            } ?: return null

            val customSay = obj.optString("say", "").trim()
            val spokenCue = if (customSay.isNotEmpty()) {
                customSay
            } else {
                ActionParameterExtractor.toNarratedStep(action).spokenCue
            }
            return ActionStep(action = action, spokenCue = spokenCue)
        }

        private fun extractErrorMessage(rawBody: String): String {
            return runCatching {
                val obj = JSONObject(rawBody)
                obj.optJSONObject("error")?.optString("message")
                    ?.takeIf { it.isNotBlank() }
                    ?: obj.optString("message").takeIf { it.isNotBlank() }
                    ?: rawBody.take(120)
            }.getOrDefault(rawBody.take(120))
        }

        fun buildSystemPrompt(botName: String, settings: AppSettings = AppSettings()): String {
            val cal = settings.normalized()
            val tenCmMs = cal.msPerCm * 10
            return """
                Kamu adalah AI controller untuk robot mobil fisik bernama '$botName'.
                Tugasmu: Konversi instruksi bahasa alami pengguna menjadi array aksi robotik berurutan.
                Kalibrasi fisik robot saat ini:
                - 1 meter = ${cal.msPerMeter} ms. 1 cm = ${cal.msPerCm} ms (10 cm = $tenCmMs ms).
                - Belok 90 derajat = ${cal.turn90DegMs} ms.
                - Durasi maksimal per langkah = ${cal.maxActionDurationMs} ms.
                - Preset PWM: pelan=${cal.slowPwm}, sedang=${cal.mediumPwm}, cepat=${cal.fastPwm}.
                Daftar perintah valid ("actions"), sertakan field "say" singkat bahasa Indonesia untuk dibacakan tepat saat langkah itu berjalan:
                - {"cmd": "forward", "dur": ms, "say": "Maju satu meter"} -> dur opsional
                - {"cmd": "backward", "dur": ms, "say": "Mundur"} -> dur opsional
                - {"cmd": "left", "dur": ms, "say": "Belok kiri"}
                - {"cmd": "right", "dur": ms, "say": "Belok kanan"}
                - {"cmd": "stop", "dur": ms, "say": "Diam sebentar"} -> dur opsional
                - {"cmd": "speed", "val": 100-255, "say": "Atur kecepatan"}
                - {"cmd": "light", "state": 1, "say": "Nyalakan lampu"} -> 1 nyala, 0 mati
                - {"cmd": "autodim", "state": 1, "say": "Aktifkan auto dim"} -> 1 aktifkan auto dim (lampu kedip otomatis saat dekat halangan), 0 matikan auto dim (bedakan dari "light" untuk lampu biasa)
                - {"cmd": "mode", "val": 0|1|2|3|4, "say": "Aktifkan mode ..."} -> 0: Manual, 1: Hindari Tabrakan, 2: Ikuti Objek, 3: Spinning (Berputar), 4: Patroli
                Jika perintah bukan fitur mobil (misal kayang, salto, terbang, klakson, musik), kembalikan "actions":[] dan jelaskan singkat di "voice_reply".

                Format WAJIB HANYA 1 baris JSON ringkas (minified, tanpa indentasi/spasi berlebih/newline/markdown).
                Buat "voice_reply" singkat (maksimal 1 kalimat pendek, jangan ulangi semua langkah karena tiap aksi sudah punya "say").
                Contoh: {"voice_reply":"Siap menjalankan perintah.","actions":[{"cmd":"forward","dur":${cal.msPerMeter},"say":"Maju satu meter"}]}
            """.trimIndent()
        }
    }
}
