package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.LlmProviderPreset
import com.jonathangunawan.smartcar.ui.theme.AccentOnPrimary
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.BgRecessed
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TelemetryLabelStyle
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun SettingsSheetContent(
    currentSettings: AppSettings,
    onLiveUpdate: (AppSettings) -> Unit,
    onSaveAndClose: (AppSettings) -> Unit
) {
    var draft by remember { mutableStateOf(currentSettings) }
    var showApiKey by remember { mutableStateOf(false) }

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

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item(key = "header") {
            Text(
                text = "PENGATURAN SISTEM",
                style = TelemetryLabelStyle,
                color = AccentPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        item(key = "wemos") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("KONEKSI WEMOS & KONTROL")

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
                    title = "Balik Arah Belok (Kiri ↔ Kanan)",
                    checked = draft.invertSteering,
                    onCheckedChange = { updateAndPersistLive(draft.copy(invertSteering = it)) }
                )

                SettingsToggleRow(
                    title = "Tukar Posisi Pad & Throttle",
                    checked = draft.swapControlSides,
                    onCheckedChange = { updateAndPersistLive(draft.copy(swapControlSides = it)) }
                )

                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "voice") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("VOICE & TTS")

                CompactInputField(
                    label = "Nama Bot",
                    value = draft.botName,
                    placeholder = "smart car",
                    onValueChange = { draft = draft.copy(botName = it) }
                )

                SettingsToggleRow(
                    title = "Wajibkan Wake Word (\"Hei ${draft.botName.ifBlank { "smart car" }}\")",
                    checked = draft.requireWakeWord,
                    onCheckedChange = { updateAndPersistLive(draft.copy(requireWakeWord = it)) }
                )

                SettingsToggleRow(
                    title = "Suara Balasan (TTS)",
                    checked = draft.ttsEnabled,
                    onCheckedChange = { updateAndPersistLive(draft.copy(ttsEnabled = it)) }
                )

                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "router") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("LLM ROUTER PROVIDER")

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
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (showApiKey) "Tutup" else "Lihat",
                                color = AccentPrimary,
                                fontSize = 11.sp
                            )
                        }
                    }
                )

                HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
            }
        }

        item(key = "advanced") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsToggleRow(
                    title = "Kalibrasi Fisik (Advanced)",
                    checked = draft.advancedCalibrationEnabled,
                    onCheckedChange = { updateAndPersistLive(draft.copy(advancedCalibrationEnabled = it)) }
                )

                if (draft.advancedCalibrationEnabled) {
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
                            label = "Maks Durasi (ms)",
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
                            label = "PWM Pelan",
                            value = slowPwmText,
                            placeholder = "120",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { slowPwmText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "PWM Sedang",
                            value = mediumPwmText,
                            placeholder = "180",
                            keyboardType = KeyboardType.Number,
                            onValueChange = { mediumPwmText = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(1f)
                        )
                        CompactInputField(
                            label = "PWM Cepat",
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
                                text = "Reset Kalibrasi Default",
                                color = AccentPrimary,
                                fontSize = 12.sp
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
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "SIMPAN & TUTUP", fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = TelemetryLabelStyle,
        color = AccentPrimary,
        fontSize = 11.sp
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
        color = if (selected) AccentPrimary else SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) AccentPrimary else HairlineBorder)
    ) {
        Text(
            text = label,
            color = if (selected) AccentOnPrimary else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Surface(
            color = BgRecessed,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                        cursorBrush = SolidColor(AccentPrimary),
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
