package com.jonathangunawan.smartcar.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.AlertDeliveryStatus
import com.jonathangunawan.smartcar.domain.model.AlertOutboxRecord
import com.jonathangunawan.smartcar.domain.model.AlertOutboxStats
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.DatadogPipelineStats
import com.jonathangunawan.smartcar.domain.model.DatadogSite
import com.jonathangunawan.smartcar.domain.model.LlmProviderPreset
import com.jonathangunawan.smartcar.domain.model.LogLevel
import com.jonathangunawan.smartcar.domain.model.SpeechLanguage
import com.jonathangunawan.smartcar.ui.theme.AccentInk
import com.jonathangunawan.smartcar.ui.theme.AccentOnPrimary
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.BgRecessed
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.HairlineStrong
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.SurfaceActive
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TelemetryLabelStyle
import com.jonathangunawan.smartcar.ui.theme.TelemetryValueStyle
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SheetTab { SETTINGS, OUTBOX }
private enum class OutboxFilter(val label: String) {
    ALL("Semua"),
    QUEUED("Di Outbox"),
    SENT("Sukses")
}

@Composable
fun SettingsSheetContent(
    currentSettings: AppSettings,
    outboxStats: AlertOutboxStats = AlertOutboxStats(),
    outboxRecords: List<AlertOutboxRecord> = emptyList(),
    twilioTestStatus: String? = null,
    datadogStats: DatadogPipelineStats = DatadogPipelineStats(),
    datadogTestStatus: String? = null,
    onLiveUpdate: (AppSettings) -> Unit,
    onSendTestWhatsApp: (AppSettings) -> Unit = {},
    onRetryOutboxAlerts: () -> Unit = {},
    onClearSentOutbox: () -> Unit = {},
    onClearAllOutbox: () -> Unit = {},
    onSendTestDatadog: (AppSettings) -> Unit = {},
    onFlushDatadog: () -> Unit = {},
    onSaveAndClose: (AppSettings) -> Unit
) {
    var activeTab by remember { mutableStateOf(SheetTab.SETTINGS) }
    var draft by remember { mutableStateOf(currentSettings) }
    var showApiKey by remember { mutableStateOf(false) }
    var showTwilioToken by remember { mutableStateOf(false) }
    var showDatadogKey by remember { mutableStateOf(false) }

    var msPerMeterText by remember { mutableStateOf(currentSettings.msPerMeter.toString()) }
    var msPerCmText by remember { mutableStateOf(currentSettings.msPerCm.toString()) }
    var turn90DegText by remember { mutableStateOf(currentSettings.turn90DegMs.toString()) }
    var slowPwmText by remember { mutableStateOf(currentSettings.slowPwm.toString()) }
    var mediumPwmText by remember { mutableStateOf(currentSettings.mediumPwm.toString()) }
    var fastPwmText by remember { mutableStateOf(currentSettings.fastPwm.toString()) }
    var maxDurText by remember { mutableStateOf(currentSettings.maxActionDurationMs.toString()) }

    fun buildNormalizedDraft(base: AppSettings = draft): AppSettings {
        return base.copy(
            msPerMeter = msPerMeterText.toIntOrNull() ?: base.msPerMeter,
            msPerCm = msPerCmText.toIntOrNull() ?: base.msPerCm,
            turn90DegMs = turn90DegText.toIntOrNull() ?: base.turn90DegMs,
            slowPwm = slowPwmText.toIntOrNull() ?: base.slowPwm,
            mediumPwm = mediumPwmText.toIntOrNull() ?: base.mediumPwm,
            fastPwm = fastPwmText.toIntOrNull() ?: base.fastPwm,
            maxActionDurationMs = maxDurText.toIntOrNull() ?: base.maxActionDurationMs
        ).normalized()
    }

    fun updateAndPersistLive(next: AppSettings) {
        draft = next
        onLiveUpdate(buildNormalizedDraft(next))
    }

    fun resetCalibrationToDefaults() {
        msPerMeterText = AppSettings.DEFAULT_MS_PER_METER.toString()
        msPerCmText = AppSettings.DEFAULT_MS_PER_CM.toString()
        turn90DegText = AppSettings.DEFAULT_TURN_90_DEG_MS.toString()
        slowPwmText = AppSettings.DEFAULT_SLOW_PWM.toString()
        mediumPwmText = AppSettings.DEFAULT_MEDIUM_PWM.toString()
        fastPwmText = AppSettings.DEFAULT_FAST_PWM.toString()
        maxDurText = AppSettings.DEFAULT_MAX_DURATION_MS.toString()
        updateAndPersistLive(
            draft.copy(
                msPerMeter = AppSettings.DEFAULT_MS_PER_METER,
                msPerCm = AppSettings.DEFAULT_MS_PER_CM,
                turn90DegMs = AppSettings.DEFAULT_TURN_90_DEG_MS,
                slowPwm = AppSettings.DEFAULT_SLOW_PWM,
                mediumPwm = AppSettings.DEFAULT_MEDIUM_PWM,
                fastPwm = AppSettings.DEFAULT_FAST_PWM,
                maxActionDurationMs = AppSettings.DEFAULT_MAX_DURATION_MS
            )
        )
    }

    val currentOnLiveUpdate by rememberUpdatedState(onLiveUpdate)
    DisposableEffect(Unit) {
        onDispose {
            // Pastikan perubahan teks tetap tersimpan meski user menutup sheet dengan swipe down
            currentOnLiveUpdate(buildNormalizedDraft())
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SheetTabButton(
                label = "Pengaturan",
                selected = activeTab == SheetTab.SETTINGS,
                hasPendingDot = false,
                onClick = { activeTab = SheetTab.SETTINGS },
                modifier = Modifier.weight(1f)
            )
            SheetTabButton(
                label = "Outbox (${outboxRecords.size})",
                selected = activeTab == SheetTab.OUTBOX,
                hasPendingDot = outboxStats.activeQueueCount > 0,
                onClick = { activeTab = SheetTab.OUTBOX },
                modifier = Modifier.weight(1f)
            )
        }

        AnimatedContent(
            targetState = activeTab,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 340.dp),
            transitionSpec = {
                val movingToOutbox = targetState == SheetTab.OUTBOX
                val slideSpec = tween<androidx.compose.ui.unit.IntOffset>(
                    durationMillis = 420,
                    easing = FastOutSlowInEasing
                )
                val enterFade = tween<Float>(durationMillis = 360, easing = FastOutSlowInEasing)
                val exitFade = tween<Float>(durationMillis = 280, easing = FastOutSlowInEasing)

                val enter = slideInHorizontally(animationSpec = slideSpec) { width ->
                    if (movingToOutbox) width else -width
                } + fadeIn(animationSpec = enterFade)

                val exit = slideOutHorizontally(animationSpec = slideSpec) { width ->
                    if (movingToOutbox) -width / 2 else width / 2
                } + fadeOut(animationSpec = exitFade)

                (enter togetherWith exit).using(
                    SizeTransform(clip = true) { _, _ ->
                        tween(durationMillis = 400, easing = FastOutSlowInEasing)
                    }
                )
            },
            label = "settings_outbox_tab_transition"
        ) { currentTab ->
            if (currentTab == SheetTab.OUTBOX) {
                OutboxInspectorColumn(
                    outboxStats = outboxStats,
                    outboxRecords = outboxRecords,
                    twilioTestStatus = twilioTestStatus,
                    canSendTest = draft.isTwilioConfigured,
                    onSendTest = {
                        val normalized = buildNormalizedDraft()
                        draft = normalized
                        onSendTestWhatsApp(normalized)
                    },
                    onRetryAll = onRetryOutboxAlerts,
                    onClearSent = onClearSentOutbox,
                    onClearAll = onClearAllOutbox
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
        item(key = "wemos") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader("Koneksi Wemos & kontrol")

                CompactInputField(
                    label = "Alamat Wemos",
                    value = draft.wemosUrl,
                    placeholder = "http://smartcar.local",
                    onValueChange = { draft = draft.copy(wemosUrl = it) }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickPresetChip(
                        label = "AP (192.168.4.1)",
                        selected = draft.wemosUrl.contains("192.168.4.1"),
                        onClick = { updateAndPersistLive(draft.copy(wemosUrl = "http://192.168.4.1")) }
                    )
                    QuickPresetChip(
                        label = "mDNS (smartcar.local)",
                        selected = draft.wemosUrl.contains("smartcar.local"),
                        onClick = { updateAndPersistLive(draft.copy(wemosUrl = "http://smartcar.local")) }
                    )
                }

                SettingsToggleRow(
                    title = "Balik arah belok (kiri ↔ kanan)",
                    checked = draft.invertSteering,
                    onCheckedChange = { updateAndPersistLive(draft.copy(invertSteering = it)) }
                )

                SettingsToggleRow(
                    title = "Tukar posisi pad & throttle",
                    checked = draft.swapControlSides,
                    onCheckedChange = { updateAndPersistLive(draft.copy(swapControlSides = it)) }
                )

                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "voice") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader("Suara & TTS")

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Bahasa pengenalan suara (STT)",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeechLanguage.entries.forEach { lang ->
                            QuickPresetChip(
                                label = lang.displayLabel,
                                selected = draft.speechLanguage == lang,
                                onClick = { updateAndPersistLive(draft.copy(speechLanguage = lang)) }
                            )
                        }
                    }
                }

                CompactInputField(
                    label = "Nama bot",
                    value = draft.botName,
                    placeholder = "smart car",
                    onValueChange = { draft = draft.copy(botName = it) }
                )

                SettingsToggleRow(
                    title = "Wajibkan wake word (\"Hei ${draft.botName.ifBlank { "smart car" }}\")",
                    checked = draft.requireWakeWord,
                    onCheckedChange = { updateAndPersistLive(draft.copy(requireWakeWord = it)) }
                )

                SettingsToggleRow(
                    title = "Suara balasan (TTS)",
                    checked = draft.ttsEnabled,
                    onCheckedChange = { updateAndPersistLive(draft.copy(ttsEnabled = it)) }
                )

                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "router") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader("Provider LLM router")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LlmProviderPreset.entries.forEach { preset ->
                        QuickPresetChip(
                            label = preset.displayName,
                            selected = draft.providerPreset == preset,
                            onClick = {
                                val previousPreset = draft.providerPreset
                                val nextUrl = if (
                                    draft.routerUrl.isBlank() ||
                                    draft.routerUrl == previousPreset.defaultBaseUrl
                                ) {
                                    preset.defaultBaseUrl
                                } else if (preset != LlmProviderPreset.CUSTOM && preset.defaultBaseUrl.isNotEmpty()) {
                                    preset.defaultBaseUrl
                                } else {
                                    draft.routerUrl
                                }
                                val nextModel = if (
                                    draft.routerModel.isBlank() ||
                                    draft.routerModel == previousPreset.defaultModelHint
                                ) {
                                    preset.defaultModelHint
                                } else {
                                    draft.routerModel
                                }
                                updateAndPersistLive(
                                    draft.copy(
                                        providerPreset = preset,
                                        routerUrl = nextUrl,
                                        routerModel = nextModel
                                    )
                                )
                            }
                        )
                    }
                }

                CompactInputField(
                    label = draft.providerPreset.urlFieldLabel,
                    value = draft.routerUrl,
                    placeholder = draft.providerPreset.defaultBaseUrl.ifEmpty { "https://api.example.com/v1" },
                    onValueChange = { draft = draft.copy(routerUrl = it) }
                )

                CompactInputField(
                    label = draft.providerPreset.modelFieldLabel,
                    value = draft.routerModel,
                    placeholder = draft.providerPreset.defaultModelHint,
                    onValueChange = { draft = draft.copy(routerModel = it) }
                )

                CompactInputField(
                    label = "API Key",
                    value = draft.routerApiKey,
                    placeholder = "sk-...",
                    onValueChange = { draft = draft.copy(routerApiKey = it) },
                    isPassword = !showApiKey,
                    trailingAction = {
                        TextButton(
                            onClick = { showApiKey = !showApiKey },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (showApiKey) "Tutup" else "Lihat",
                                color = AccentInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                )

                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "whatsapp_twilio") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                SectionHeader("Alert WhatsApp (Twilio)")
                Spacer(modifier = Modifier.height(8.dp))

                SettingsToggleRow(
                    title = "Kirim error ke WhatsApp",
                    checked = draft.whatsappAlertEnabled,
                    onCheckedChange = { updateAndPersistLive(draft.copy(whatsappAlertEnabled = it)) }
                )

                SmoothExpandSection(visible = draft.whatsappAlertEnabled) {
                    CompactInputField(
                        label = "Account SID",
                        value = draft.twilioAccountSid,
                        placeholder = "AC...",
                        onValueChange = { draft = draft.copy(twilioAccountSid = it) }
                    )

                    CompactInputField(
                        label = "Auth Token",
                        value = draft.twilioAuthToken,
                        placeholder = "Twilio Auth Token",
                        onValueChange = { draft = draft.copy(twilioAuthToken = it) },
                        isPassword = !showTwilioToken,
                        trailingAction = {
                            TextButton(
                                onClick = { showTwilioToken = !showTwilioToken },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (showTwilioToken) "Tutup" else "Lihat",
                                    color = AccentInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactInputField(
                            label = "Pengirim (Sandbox)",
                            value = draft.twilioFromNumber,
                            placeholder = "whatsapp:+14155238886",
                            onValueChange = { draft = draft.copy(twilioFromNumber = it) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "Tujuan (WA)",
                            value = draft.twilioToNumber,
                            placeholder = "+628...",
                            keyboardType = KeyboardType.Phone,
                            onValueChange = { draft = draft.copy(twilioToNumber = it) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    CompactInputField(
                        label = "Content SID (Opsional)",
                        value = draft.twilioContentSid,
                        placeholder = "HX...",
                        onValueChange = { draft = draft.copy(twilioContentSid = it) }
                    )
                }

                SmoothExpandSection(
                    visible = draft.whatsappAlertEnabled ||
                        outboxStats.activeQueueCount > 0 ||
                        outboxStats.deadLetterCount > 0 ||
                        outboxRecords.isNotEmpty()
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = BgRecessed,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (outboxStats.activeQueueCount > 0) {
                                    "Outbox: ${outboxStats.activeQueueCount} antrean (retry tiap 30 dtk) · ${outboxStats.sentCount} terkirim"
                                } else {
                                    "Outbox: ${outboxStats.sentCount} terkirim"
                                },
                                style = TelemetryValueStyle,
                                color = when {
                                    outboxStats.activeQueueCount > 0 -> StatusWarning
                                    outboxStats.sentCount > 0 -> StatusConnected
                                    else -> TextSecondary
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            val detailMsg = twilioTestStatus ?: outboxStats.lastError
                            if (!detailMsg.isNullOrBlank()) {
                                Text(
                                    text = detailMsg,
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (draft.whatsappAlertEnabled) {
                            QuickPresetChip(
                                label = "Tes kirim WA",
                                selected = true,
                                onClick = {
                                    val normalized = buildNormalizedDraft()
                                    draft = normalized
                                    onSendTestWhatsApp(normalized)
                                }
                            )
                        }
                        QuickPresetChip(
                            label = "Lihat Outbox (${outboxRecords.size})",
                            selected = false,
                            onClick = { activeTab = SheetTab.OUTBOX }
                        )
                        if (outboxStats.activeQueueCount > 0 || outboxStats.deadLetterCount > 0) {
                            QuickPresetChip(
                                label = "Kirim ulang antrean",
                                selected = false,
                                onClick = onRetryOutboxAlerts
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "datadog") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                SectionHeader("Datadog Logs")
                Spacer(modifier = Modifier.height(8.dp))

                SettingsToggleRow(
                    title = "Kirim log terstruktur ke Datadog",
                    checked = draft.datadogEnabled,
                    onCheckedChange = { updateAndPersistLive(draft.copy(datadogEnabled = it)) }
                )

                SmoothExpandSection(visible = draft.datadogEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Site Datadog",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DatadogSite.entries.forEach { site ->
                                QuickPresetChip(
                                    label = site.shortLabel,
                                    selected = draft.datadogSite == site,
                                    onClick = { updateAndPersistLive(draft.copy(datadogSite = site)) }
                                )
                            }
                        }
                    }

                    CompactInputField(
                        label = "Datadog API Key",
                        value = draft.datadogApiKey,
                        placeholder = "API Key (32 karakter hex)",
                        onValueChange = { draft = draft.copy(datadogApiKey = it) },
                        isPassword = !showDatadogKey,
                        trailingAction = {
                            TextButton(
                                onClick = { showDatadogKey = !showDatadogKey },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (showDatadogKey) "Tutup" else "Lihat",
                                    color = AccentInk,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Level minimum log",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LogLevel.entries.forEach { lvl ->
                                QuickPresetChip(
                                    label = lvl.label,
                                    selected = draft.datadogMinLevel == lvl,
                                    onClick = { updateAndPersistLive(draft.copy(datadogMinLevel = lvl)) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactInputField(
                            label = "Service",
                            value = draft.datadogServiceName,
                            placeholder = AppSettings.DEFAULT_DATADOG_SERVICE,
                            onValueChange = { draft = draft.copy(datadogServiceName = it) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "Environment",
                            value = draft.datadogEnv,
                            placeholder = AppSettings.DEFAULT_DATADOG_ENV,
                            onValueChange = { draft = draft.copy(datadogEnv = it) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = BgRecessed,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Datadog: ${datadogStats.sentCount} terkirim · ${datadogStats.queuedCount} di buffer",
                                style = TelemetryValueStyle,
                                color = when {
                                    datadogStats.lastError != null -> StatusWarning
                                    datadogStats.sentCount > 0 -> StatusConnected
                                    else -> TextSecondary
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            val ddDetail = datadogTestStatus ?: datadogStats.lastError
                            if (!ddDetail.isNullOrBlank()) {
                                Text(
                                    text = ddDetail,
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickPresetChip(
                            label = "Tes kirim log",
                            selected = true,
                            onClick = {
                                val normalized = buildNormalizedDraft()
                                draft = normalized
                                onSendTestDatadog(normalized)
                            }
                        )
                        if (datadogStats.queuedCount > 0) {
                            QuickPresetChip(
                                label = "Kirim batch (${datadogStats.queuedCount})",
                                selected = false,
                                onClick = onFlushDatadog
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "advanced") {
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                SettingsToggleRow(
                    title = "Kalibrasi fisik (lanjutan)",
                    checked = draft.advancedCalibrationEnabled,
                    onCheckedChange = { updateAndPersistLive(draft.copy(advancedCalibrationEnabled = it)) }
                )

                SmoothExpandSection(visible = draft.advancedCalibrationEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactInputField(
                            label = "1 Meter (ms)",
                            value = msPerMeterText,
                            placeholder = "2250",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { msPerMeterText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "1 cm (ms)",
                            value = msPerCmText,
                            placeholder = "25",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { msPerCmText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactInputField(
                            label = "Belok 90° (ms)",
                            value = turn90DegText,
                            placeholder = "700",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { turn90DegText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "Maks durasi (ms)",
                            value = maxDurText,
                            placeholder = "30000",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { maxDurText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactInputField(
                            label = "PWM pelan",
                            value = slowPwmText,
                            placeholder = "120",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { slowPwmText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "PWM sedang",
                            value = mediumPwmText,
                            placeholder = "180",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { mediumPwmText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "PWM cepat",
                            value = fastPwmText,
                            placeholder = "255",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { fastPwmText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { resetCalibrationToDefaults() }) {
                            Text(
                                text = "Reset kalibrasi default",
                                color = AccentInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

            item(key = "save") {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = { onSaveAndClose(buildNormalizedDraft()) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentPrimary,
                        contentColor = AccentOnPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Simpan pengaturan",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        }
        }
    }
}

@Composable
private fun SmoothExpandSection(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top
        ) + fadeIn(
            animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)
        ),
        exit = shrinkVertically(
            animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top
        ) + fadeOut(
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
        )
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        content()
    }
    }
}

@Composable
private fun SheetTabButton(
    label: String,
    selected: Boolean,
    hasPendingDot: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animSpec = tween<androidx.compose.ui.graphics.Color>(durationMillis = 320, easing = FastOutSlowInEasing)
    val bgColor by animateColorAsState(
        targetValue = if (selected) SurfaceActive else BgRecessed,
        animationSpec = animSpec,
        label = "tab_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) HairlineStrong else HairlineBorder,
        animationSpec = animSpec,
        label = "tab_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) TextPrimary else TextMuted,
        animationSpec = animSpec,
        label = "tab_text"
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (hasPendingDot) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(StatusWarning)
                )
                Spacer(modifier = Modifier.size(8.dp))
            }
            Text(
                text = label,
                style = TelemetryLabelStyle,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun OutboxInspectorColumn(
    outboxStats: AlertOutboxStats,
    outboxRecords: List<AlertOutboxRecord>,
    twilioTestStatus: String?,
    canSendTest: Boolean,
    onSendTest: () -> Unit,
    onRetryAll: () -> Unit,
    onClearSent: () -> Unit,
    onClearAll: () -> Unit
) {
    var filter by remember { mutableStateOf(OutboxFilter.ALL) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(outboxStats.activeQueueCount) {
        nowMs = System.currentTimeMillis()
        while (outboxStats.activeQueueCount > 0) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }

    val filteredRecords = remember(outboxRecords, filter) {
        when (filter) {
            OutboxFilter.ALL -> outboxRecords
            OutboxFilter.QUEUED -> outboxRecords.filter { it.status != AlertDeliveryStatus.SENT }
            OutboxFilter.SENT -> outboxRecords.filter { it.status == AlertDeliveryStatus.SENT }
        }
    }

    val schedulerBanner = when {
        outboxStats.activeQueueCount > 0 ->
            "Scheduler aktif · ${outboxStats.activeQueueCount} antrean (retry tiap 30 dtk)"
        outboxStats.sentCount > 0 ->
            "Scheduler standby · Semua pesan terkirim (${outboxStats.sentCount})"
        else ->
            "Outbox kosong · Belum ada alert error"
    }
    val schedulerColor = when {
        outboxStats.activeQueueCount > 0 -> StatusWarning
        outboxStats.sentCount > 0 -> StatusConnected
        else -> TextSecondary
    }

    val timeFormatter = remember { SimpleDateFormat(AlertOutboxRecord.TIMESTAMP_PATTERN, Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "scheduler_summary") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, schedulerColor.copy(alpha = 0.40f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = schedulerBanner,
                        style = TelemetryValueStyle,
                        color = schedulerColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )

                    if (!twilioTestStatus.isNullOrBlank()) {
                        Text(
                            text = twilioTestStatus,
                            color = TextPrimary,
                            fontSize = 12.sp
                        )
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (canSendTest) {
                            QuickPresetChip(
                                label = "Tes kirim WA",
                                selected = true,
                                onClick = onSendTest
                            )
                        }
                        if (outboxStats.activeQueueCount > 0) {
                            QuickPresetChip(
                                label = "Kirim ulang sekarang",
                                selected = false,
                                onClick = onRetryAll
                            )
                        }
                        if (outboxStats.sentCount > 0) {
                            QuickPresetChip(
                                label = "Bersihkan sukses",
                                selected = false,
                                onClick = onClearSent
                            )
                        }
                        if (outboxRecords.isNotEmpty()) {
                            QuickPresetChip(
                                label = "Hapus semua",
                                selected = false,
                                onClick = onClearAll
                            )
                        }
                    }
                }
            }
        }

        item(key = "outbox_filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutboxFilter.entries.forEach { itemFilter ->
                    val count = when (itemFilter) {
                        OutboxFilter.ALL -> outboxRecords.size
                        OutboxFilter.QUEUED -> outboxRecords.count { it.status != AlertDeliveryStatus.SENT }
                        OutboxFilter.SENT -> outboxRecords.count { it.status == AlertDeliveryStatus.SENT }
                    }
                    QuickPresetChip(
                        label = "${itemFilter.label} ($count)",
                        selected = filter == itemFilter,
                        onClick = { filter = itemFilter }
                    )
                }
            }
        }

        if (filteredRecords.isEmpty()) {
            item(key = "empty_outbox") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = BgRecessed,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    Text(
                        text = "Tidak ada pesan pada kategori ini",
                        color = TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(filteredRecords, key = { it.id }) { record ->
                OutboxRecordCard(
                    record = record,
                    nowMs = nowMs,
                    timeFormatter = timeFormatter,
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(durationMillis = 300),
                        fadeOutSpec = tween(durationMillis = 220),
                        placementSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing)
                    )
                )
            }
        }
    }
}

@Composable
private fun OutboxRecordCard(
    record: AlertOutboxRecord,
    nowMs: Long,
    timeFormatter: SimpleDateFormat,
    modifier: Modifier = Modifier
) {
    val isSent = record.status == AlertDeliveryStatus.SENT
    val isVerifying = record.status == AlertDeliveryStatus.VERIFYING
    val isRetrying = record.status == AlertDeliveryStatus.RETRYING ||
        record.status == AlertDeliveryStatus.DEAD_LETTER

    val statusColor = when {
        isSent -> StatusConnected
        isRetrying -> StatusWarning
        else -> AccentInk
    }
    val statusBadge = when {
        isSent -> "Terkirim"
        isVerifying -> "Cek status Twilio"
        isRetrying -> "Retry ke-${record.attemptCount + 1}"
        else -> "Menunggu"
    }

    val schedulerNote = when {
        isSent ->
            "Dikonfirmasi terkirim via Twilio (percobaan ke-${record.attemptCount + 1}) · ${timeFormatter.format(Date(record.updatedAtMs))}"
        isVerifying -> {
            val secLeft = ((record.nextRetryAtMs - nowMs) / 1000L).coerceAtLeast(0L)
            if (secLeft > 0L) {
                "Diterima antrean Twilio · Verifikasi status delivery dalam ${secLeft} dtk"
            } else {
                "Diterima antrean Twilio · Memeriksa status ke server Twilio"
            }
        }
        isRetrying -> {
            val secLeft = ((record.nextRetryAtMs - nowMs) / 1000L).coerceAtLeast(0L)
            if (secLeft > 0L) {
                "Nyangkut di Outbox · Scheduler aktif, coba lagi dalam ${secLeft} dtk"
            } else {
                "Nyangkut di Outbox · Scheduler menunggu koneksi"
            }
        }
        else -> "Di Outbox · Menunggu pengiriman pertama"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = BgRecessed,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isSent) HairlineBorder else statusColor.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.40f))
                ) {
                    Text(
                        text = statusBadge,
                        style = TelemetryValueStyle,
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = timeFormatter.format(Date(record.createdAtMs)),
                    style = TelemetryValueStyle,
                    color = TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal
                )
            }

            Text(
                text = record.title,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )

            if (record.body.isNotBlank()) {
                Text(
                    text = record.body,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            Text(
                text = schedulerNote,
                style = TelemetryValueStyle,
                color = statusColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )

            if (!record.lastError.isNullOrBlank() && !isSent) {
                Text(
                    text = if (isVerifying) {
                        "Info Twilio: ${record.lastError}"
                    } else {
                        "Error terakhir: ${record.lastError}"
                    },
                    color = TextMuted,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = TelemetryLabelStyle,
        color = TextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun QuickPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (selected) SurfaceActive else SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) HairlineStrong else HairlineBorder)
    ) {
        Text(
            text = label,
            color = if (selected) AccentInk else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = TextPrimary,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentOnPrimary,
                checkedTrackColor = AccentPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceElevated,
                uncheckedBorderColor = HairlineBorder
            )
        )
    }
}

/**
 * Input teks ringan berbasis BasicTextField (tanpa overhead OutlinedTextField Material3)
 * agar animasi buka/scroll ModalBottomSheet tetap ringan tanpa frame drop.
 */
@Composable
private fun CompactInputField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailingAction: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        Surface(
            color = BgRecessed,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = TextMuted,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(AccentInk),
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        visualTransformation = if (isPassword) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (trailingAction != null) {
                    trailingAction()
                }
            }
        }
    }
}
