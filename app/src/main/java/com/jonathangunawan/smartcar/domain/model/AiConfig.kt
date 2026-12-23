package com.jonathangunawan.smartcar.domain.model

import androidx.compose.runtime.Immutable

enum class AiEngineMode(val label: String) {
    AUTO("Auto"),
    LLM("LLM"),
    ML("ML Offline")
}

enum class ActiveAiSource(val badgeText: String) {
    IDLE("Siap"),
    AUTO_TRYING_LLM("Auto • Mencoba LLM..."),
    AUTO_LLM("Auto • LLM"),
    AUTO_ML_FALLBACK("Auto • ML Offline (Fallback)"),
    LLM_ONLY("LLM"),
    ML_ONLY("ML Offline")
}

enum class LlmProviderPreset(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModelHint: String,
    val urlFieldLabel: String,
    val modelFieldLabel: String
) {
    NINE_ROUTER(
        id = "9router",
        displayName = "9Router",
        defaultBaseUrl = "http://192.168.0.7:20128/v1",
        defaultModelHint = "auto-combo",
        urlFieldLabel = "9Router URL",
        modelFieldLabel = "Model / Combo"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModelHint = "google/gemini-2.0-flash-001",
        urlFieldLabel = "OpenRouter Base URL",
        modelFieldLabel = "Model ID"
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelHint = "gpt-4o-mini",
        urlFieldLabel = "OpenAI Base URL",
        modelFieldLabel = "Model"
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModelHint = "llama-3.3-70b-versatile",
        urlFieldLabel = "Groq Base URL",
        modelFieldLabel = "Model"
    ),
    CUSTOM(
        id = "custom",
        displayName = "Lainnya (Custom)",
        defaultBaseUrl = "",
        defaultModelHint = "nama-model",
        urlFieldLabel = "Base URL (/v1)",
        modelFieldLabel = "Model / Combo"
    );

    companion object {
        fun fromId(id: String?): LlmProviderPreset =
            entries.firstOrNull { it.id == id } ?: NINE_ROUTER
    }
}

enum class SpeechLanguage(
    val localeTag: String,
    val shortLabel: String,
    val displayLabel: String
) {
    INDONESIAN("id-ID", "ID", "Indonesia (id-ID)"),
    ENGLISH("en-US", "EN", "English (en-US)");

    companion object {
        fun fromTag(tag: String?): SpeechLanguage =
            entries.firstOrNull { it.localeTag.equals(tag, ignoreCase = true) } ?: INDONESIAN
    }
}

@Immutable
data class AppSettings(
    val wemosUrl: String = "http://192.168.4.1",
    val botName: String = "smart car",
    val speechLanguage: SpeechLanguage = SpeechLanguage.INDONESIAN,
    val requireWakeWord: Boolean = false,
    val ttsEnabled: Boolean = true,
    val providerPreset: LlmProviderPreset = LlmProviderPreset.NINE_ROUTER,
    val routerUrl: String = LlmProviderPreset.NINE_ROUTER.defaultBaseUrl,
    val routerModel: String = LlmProviderPreset.NINE_ROUTER.defaultModelHint,
    val routerApiKey: String = "",
    val invertSteering: Boolean = false,
    val swapControlSides: Boolean = false,
    val advancedCalibrationEnabled: Boolean = false,
    val msPerMeter: Int = DEFAULT_MS_PER_METER,
    val msPerCm: Int = DEFAULT_MS_PER_CM,
    val turn90DegMs: Int = DEFAULT_TURN_90_DEG_MS,
    val slowPwm: Int = DEFAULT_SLOW_PWM,
    val mediumPwm: Int = DEFAULT_MEDIUM_PWM,
    val fastPwm: Int = DEFAULT_FAST_PWM,
    val maxActionDurationMs: Int = DEFAULT_MAX_DURATION_MS,
    val whatsappAlertEnabled: Boolean = false,
    val twilioAccountSid: String = "",
    val twilioAuthToken: String = "",
    val twilioFromNumber: String = DEFAULT_TWILIO_SANDBOX_FROM,
    val twilioToNumber: String = "",
    val twilioContentSid: String = "",
    val datadogEnabled: Boolean = false,
    val datadogSite: DatadogSite = DatadogSite.US1,
    val datadogApiKey: String = "",
    val datadogServiceName: String = DEFAULT_DATADOG_SERVICE,
    val datadogEnv: String = DEFAULT_DATADOG_ENV,
    val datadogMinLevel: LogLevel = LogLevel.TRACE
) {
    val isTwilioConfigured: Boolean
        get() = twilioAccountSid.isNotBlank() &&
            twilioAuthToken.isNotBlank() &&
            twilioFromNumber.isNotBlank() &&
            twilioToNumber.isNotBlank()

    val isDatadogConfigured: Boolean
        get() = datadogApiKey.isNotBlank()

    fun normalized(): AppSettings = copy(
        wemosUrl = wemosUrl.trim(),
        botName = botName.trim().ifEmpty { "smart car" },
        routerUrl = routerUrl.trim(),
        routerModel = routerModel.trim(),
        routerApiKey = routerApiKey.trim(),
        msPerMeter = msPerMeter.coerceIn(300, 20_000),
        msPerCm = msPerCm.coerceIn(5, 500),
        turn90DegMs = turn90DegMs.coerceIn(100, 10_000),
        slowPwm = slowPwm.coerceIn(100, 255),
        mediumPwm = mediumPwm.coerceIn(100, 255),
        fastPwm = fastPwm.coerceIn(100, 255),
        maxActionDurationMs = maxActionDurationMs.coerceIn(1_000, 60_000),
        twilioAccountSid = twilioAccountSid.trim(),
        twilioAuthToken = twilioAuthToken.trim(),
        twilioFromNumber = twilioFromNumber.trim().ifEmpty { DEFAULT_TWILIO_SANDBOX_FROM },
        twilioToNumber = twilioToNumber.trim(),
        twilioContentSid = twilioContentSid.trim(),
        datadogApiKey = datadogApiKey.trim(),
        datadogServiceName = datadogServiceName.trim().ifEmpty { DEFAULT_DATADOG_SERVICE },
        datadogEnv = datadogEnv.trim().ifEmpty { DEFAULT_DATADOG_ENV }
    )

    companion object {
        const val DEFAULT_MS_PER_METER = 2250
        const val DEFAULT_MS_PER_CM = 25
        const val DEFAULT_TURN_90_DEG_MS = 700
        const val DEFAULT_SLOW_PWM = 120
        const val DEFAULT_MEDIUM_PWM = 180
        const val DEFAULT_FAST_PWM = 255
        const val DEFAULT_MAX_DURATION_MS = 30_000
        const val DEFAULT_TWILIO_SANDBOX_FROM = "whatsapp:+14155238886"
        const val DEFAULT_DATADOG_SERVICE = "smart-car-android"
        const val DEFAULT_DATADOG_ENV = "mobile"
    }
}
