package com.jonathangunawan.smartcar.data.remote

import com.jonathangunawan.smartcar.domain.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class TwilioSendResult(
    val sid: String,
    val status: String
)

class TwilioDeliveryException(
    message: String,
    val isRetryable: Boolean,
    val httpCode: Int? = null
) : IOException(message)

/**
 * Klien resmi Twilio REST API (/2010-04-01/Accounts/{Sid}/Messages.json) untuk alert WhatsApp.
 * Memakai OkHttpClient internet standar (bukan Wi-Fi fallback AP lokal) agar pesan tetap
 * terkirim melalui data seluler meski HP sedang terhubung ke AP SmartCar-WiFi.
 */
class TwilioWhatsAppClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6000, TimeUnit.MILLISECONDS)
        .readTimeout(8000, TimeUnit.MILLISECONDS)
        .writeTimeout(6000, TimeUnit.MILLISECONDS)
        .build(),
    private val defaultBaseUrl: String = DEFAULT_TWILIO_BASE_URL
) {
    suspend fun sendWhatsAppMessage(
        settings: AppSettings,
        title: String,
        bodyText: String,
        baseUrlOverride: String? = null
    ): Result<TwilioSendResult> = withContext(Dispatchers.IO) {
        val sid = settings.twilioAccountSid.trim()
        val token = settings.twilioAuthToken.trim()
        val from = normalizeWhatsAppAddress(settings.twilioFromNumber)
        val to = normalizeWhatsAppAddress(settings.twilioToNumber)
        val contentSid = settings.twilioContentSid.trim()

        if (sid.isEmpty() || token.isEmpty() || from.isEmpty() || to.isEmpty()) {
            return@withContext Result.failure(
                TwilioDeliveryException(
                    "Konfigurasi Twilio (Account SID, Token, From, To) belum lengkap",
                    isRetryable = false
                )
            )
        }

        val base = (baseUrlOverride ?: defaultBaseUrl).trimEnd('/')
        val url = "$base/2010-04-01/Accounts/$sid/Messages.json"

        val formBuilder = FormBody.Builder()
            .add("From", from)
            .add("To", to)

        if (contentSid.isNotEmpty()) {
            val varsJson = JSONObject().apply {
                put("1", title.take(180))
                put("2", bodyText.take(800))
            }.toString()
            formBuilder
                .add("ContentSid", contentSid)
                .add("ContentVariables", varsJson)
        } else {
            val fullMessage = buildString {
                append(title.trim())
                if (bodyText.isNotBlank()) {
                    append('\n')
                    append(bodyText.trim())
                }
            }.take(1500)
            formBuilder.add("Body", fullMessage)
        }

        val request = Request.Builder()
            .url(url)
            .header("Authorization", Credentials.basic(sid, token))
            .post(formBuilder.build())
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = runCatching { JSONObject(rawBody) }.getOrNull()
                    return@withContext Result.success(
                        TwilioSendResult(
                            sid = json?.optString("sid", "").orEmpty(),
                            status = json?.optString("status", "queued").orEmpty()
                        )
                    )
                }

                val code = response.code
                val twilioMsg = extractTwilioError(rawBody)
                val retryable = (code == 429 || code in 500..599)
                val detail = twilioMsg ?: "HTTP $code"
                Result.failure(
                    TwilioDeliveryException(
                        message = "Twilio gagal ($code): $detail",
                        isRetryable = retryable,
                        httpCode = code
                    )
                )
            }
        } catch (e: IOException) {
            Result.failure(
                TwilioDeliveryException(
                    message = e.message ?: "Koneksi ke Twilio gagal",
                    isRetryable = true
                )
            )
        } catch (e: Exception) {
            Result.failure(
                TwilioDeliveryException(
                    message = e.message ?: "Error tidak terduga saat kirim ke Twilio",
                    isRetryable = false
                )
            )
        }
    }

    private fun extractTwilioError(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        return runCatching {
            val json = JSONObject(rawBody)
            val errCode = json.optInt("code", 0)
            val msg = json.optString("message", "").trim()
            when {
                msg.isNotEmpty() && errCode > 0 -> "[$errCode] $msg"
                msg.isNotEmpty() -> msg
                else -> rawBody.take(140)
            }
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_TWILIO_BASE_URL = "https://api.twilio.com"

        /**
         * Menormalisasi nomor seperti `0812...`, `62812...`, `+62812...`, atau `whatsapp:+1415...`
         * ke format E.164 Twilio `whatsapp:+...`.
         */
        fun normalizeWhatsAppAddress(raw: String): String {
            val strippedPrefix = raw.trim().removePrefix("whatsapp:").trim()
            if (strippedPrefix.isEmpty()) return ""
            val compact = strippedPrefix.filter { it == '+' || it.isDigit() }
            if (compact.isEmpty()) return ""

            val e164 = when {
                compact.startsWith("+") -> compact
                compact.startsWith("00") -> "+" + compact.drop(2)
                compact.startsWith("0") -> "+62" + compact.drop(1)
                else -> "+$compact"
            }
            return "whatsapp:$e164"
        }
    }
}
