package com.jonathangunawan.smartcar.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.DatadogSite
import com.jonathangunawan.smartcar.domain.model.LlmProviderPreset
import com.jonathangunawan.smartcar.domain.model.LogLevel
import com.jonathangunawan.smartcar.domain.model.SpeechLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "smart_car_settings")

interface SettingsRepository {
    val settingsFlow: Flow<AppSettings>
    suspend fun updateSettings(settings: AppSettings)
}

class DataStoreSettingsRepository(
    private val context: Context
) : SettingsRepository {

    private object Keys {
        val WEMOS_URL = stringPreferencesKey("wemos_url")
        val BOT_NAME = stringPreferencesKey("bot_name")
        val SPEECH_LANGUAGE = stringPreferencesKey("speech_language")
        val REQUIRE_WAKE_WORD = booleanPreferencesKey("require_wake_word")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val PROVIDER_PRESET = stringPreferencesKey("provider_preset")
        val ROUTER_URL = stringPreferencesKey("router_url")
        val ROUTER_MODEL = stringPreferencesKey("router_model")
        val ROUTER_API_KEY = stringPreferencesKey("router_api_key")
        val INVERT_STEERING = booleanPreferencesKey("invert_steering")
        val SWAP_CONTROL_SIDES = booleanPreferencesKey("swap_control_sides")
        val ADVANCED_CAL_ENABLED = booleanPreferencesKey("advanced_cal_enabled")
        val MS_PER_METER = intPreferencesKey("ms_per_meter")
        val MS_PER_CM = intPreferencesKey("ms_per_cm")
        val TURN_90_DEG_MS = intPreferencesKey("turn_90_deg_ms")
        val SLOW_PWM = intPreferencesKey("slow_pwm")
        val MEDIUM_PWM = intPreferencesKey("medium_pwm")
        val FAST_PWM = intPreferencesKey("fast_pwm")
        val MAX_ACTION_DUR_MS = intPreferencesKey("max_action_dur_ms")
        val WHATSAPP_ALERT_ENABLED = booleanPreferencesKey("whatsapp_alert_enabled")
        val TWILIO_ACCOUNT_SID = stringPreferencesKey("twilio_account_sid")
        val TWILIO_AUTH_TOKEN = stringPreferencesKey("twilio_auth_token")
        val TWILIO_FROM_NUMBER = stringPreferencesKey("twilio_from_number")
        val TWILIO_TO_NUMBER = stringPreferencesKey("twilio_to_number")
        val TWILIO_CONTENT_SID = stringPreferencesKey("twilio_content_sid")
        val DATADOG_ENABLED = booleanPreferencesKey("datadog_enabled")
        val DATADOG_SITE = stringPreferencesKey("datadog_site")
        val DATADOG_API_KEY = stringPreferencesKey("datadog_api_key")
        val DATADOG_SERVICE_NAME = stringPreferencesKey("datadog_service_name")
        val DATADOG_ENV = stringPreferencesKey("datadog_env")
        val DATADOG_MIN_LEVEL = stringPreferencesKey("datadog_min_level")
    }

    override val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val defaultSettings = AppSettings()
        AppSettings(
            wemosUrl = prefs[Keys.WEMOS_URL] ?: defaultSettings.wemosUrl,
            botName = prefs[Keys.BOT_NAME] ?: defaultSettings.botName,
            speechLanguage = SpeechLanguage.fromTag(prefs[Keys.SPEECH_LANGUAGE]),
            requireWakeWord = prefs[Keys.REQUIRE_WAKE_WORD] ?: defaultSettings.requireWakeWord,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: defaultSettings.ttsEnabled,
            providerPreset = LlmProviderPreset.fromId(prefs[Keys.PROVIDER_PRESET]),
            routerUrl = prefs[Keys.ROUTER_URL] ?: defaultSettings.routerUrl,
            routerModel = prefs[Keys.ROUTER_MODEL] ?: defaultSettings.routerModel,
            routerApiKey = prefs[Keys.ROUTER_API_KEY] ?: defaultSettings.routerApiKey,
            invertSteering = prefs[Keys.INVERT_STEERING] ?: defaultSettings.invertSteering,
            swapControlSides = prefs[Keys.SWAP_CONTROL_SIDES] ?: defaultSettings.swapControlSides,
            advancedCalibrationEnabled = prefs[Keys.ADVANCED_CAL_ENABLED]
                ?: defaultSettings.advancedCalibrationEnabled,
            msPerMeter = prefs[Keys.MS_PER_METER] ?: defaultSettings.msPerMeter,
            msPerCm = prefs[Keys.MS_PER_CM] ?: defaultSettings.msPerCm,
            turn90DegMs = prefs[Keys.TURN_90_DEG_MS] ?: defaultSettings.turn90DegMs,
            slowPwm = prefs[Keys.SLOW_PWM] ?: defaultSettings.slowPwm,
            mediumPwm = prefs[Keys.MEDIUM_PWM] ?: defaultSettings.mediumPwm,
            fastPwm = prefs[Keys.FAST_PWM] ?: defaultSettings.fastPwm,
            maxActionDurationMs = prefs[Keys.MAX_ACTION_DUR_MS] ?: defaultSettings.maxActionDurationMs,
            whatsappAlertEnabled = prefs[Keys.WHATSAPP_ALERT_ENABLED]
                ?: defaultSettings.whatsappAlertEnabled,
            twilioAccountSid = prefs[Keys.TWILIO_ACCOUNT_SID] ?: defaultSettings.twilioAccountSid,
            twilioAuthToken = prefs[Keys.TWILIO_AUTH_TOKEN] ?: defaultSettings.twilioAuthToken,
            twilioFromNumber = prefs[Keys.TWILIO_FROM_NUMBER] ?: defaultSettings.twilioFromNumber,
            twilioToNumber = prefs[Keys.TWILIO_TO_NUMBER] ?: defaultSettings.twilioToNumber,
            twilioContentSid = prefs[Keys.TWILIO_CONTENT_SID] ?: defaultSettings.twilioContentSid,
            datadogEnabled = prefs[Keys.DATADOG_ENABLED] ?: defaultSettings.datadogEnabled,
            datadogSite = DatadogSite.fromId(prefs[Keys.DATADOG_SITE]),
            datadogApiKey = prefs[Keys.DATADOG_API_KEY] ?: defaultSettings.datadogApiKey,
            datadogServiceName = prefs[Keys.DATADOG_SERVICE_NAME] ?: defaultSettings.datadogServiceName,
            datadogEnv = prefs[Keys.DATADOG_ENV] ?: defaultSettings.datadogEnv,
            datadogMinLevel = LogLevel.fromId(prefs[Keys.DATADOG_MIN_LEVEL])
        ).normalized()
    }

    override suspend fun updateSettings(settings: AppSettings) {
        val clean = settings.normalized()
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.WEMOS_URL] = clean.wemosUrl
            prefs[Keys.BOT_NAME] = clean.botName
            prefs[Keys.SPEECH_LANGUAGE] = clean.speechLanguage.localeTag
            prefs[Keys.REQUIRE_WAKE_WORD] = clean.requireWakeWord
            prefs[Keys.TTS_ENABLED] = clean.ttsEnabled
            prefs[Keys.PROVIDER_PRESET] = clean.providerPreset.id
            prefs[Keys.ROUTER_URL] = clean.routerUrl
            prefs[Keys.ROUTER_MODEL] = clean.routerModel
            prefs[Keys.ROUTER_API_KEY] = clean.routerApiKey
            prefs[Keys.INVERT_STEERING] = clean.invertSteering
            prefs[Keys.SWAP_CONTROL_SIDES] = clean.swapControlSides
            prefs[Keys.ADVANCED_CAL_ENABLED] = clean.advancedCalibrationEnabled
            prefs[Keys.MS_PER_METER] = clean.msPerMeter
            prefs[Keys.MS_PER_CM] = clean.msPerCm
            prefs[Keys.TURN_90_DEG_MS] = clean.turn90DegMs
            prefs[Keys.SLOW_PWM] = clean.slowPwm
            prefs[Keys.MEDIUM_PWM] = clean.mediumPwm
            prefs[Keys.FAST_PWM] = clean.fastPwm
            prefs[Keys.MAX_ACTION_DUR_MS] = clean.maxActionDurationMs
            prefs[Keys.WHATSAPP_ALERT_ENABLED] = clean.whatsappAlertEnabled
            prefs[Keys.TWILIO_ACCOUNT_SID] = clean.twilioAccountSid
            prefs[Keys.TWILIO_AUTH_TOKEN] = clean.twilioAuthToken
            prefs[Keys.TWILIO_FROM_NUMBER] = clean.twilioFromNumber
            prefs[Keys.TWILIO_TO_NUMBER] = clean.twilioToNumber
            prefs[Keys.TWILIO_CONTENT_SID] = clean.twilioContentSid
            prefs[Keys.DATADOG_ENABLED] = clean.datadogEnabled
            prefs[Keys.DATADOG_SITE] = clean.datadogSite.id
            prefs[Keys.DATADOG_API_KEY] = clean.datadogApiKey
            prefs[Keys.DATADOG_SERVICE_NAME] = clean.datadogServiceName
            prefs[Keys.DATADOG_ENV] = clean.datadogEnv
            prefs[Keys.DATADOG_MIN_LEVEL] = clean.datadogMinLevel.id
        }
    }
}
