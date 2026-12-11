package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.AppSettings
import com.jonathangunawan.smartcar.domain.model.LlmProviderPreset
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.BgCanvas
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun SettingsSheetContent(
    currentSettings: AppSettings,
    onSave: (AppSettings) -> Unit
) {
    var draft by remember(currentSettings) { mutableStateOf(currentSettings) }
    var showApiKey by remember { mutableStateOf(false) }

    var msPerMeterText by remember(currentSettings) { mutableStateOf(currentSettings.msPerMeter.toString()) }
    var msPerCmText by remember(currentSettings) { mutableStateOf(currentSettings.msPerCm.toString()) }
    var turn90DegText by remember(currentSettings) { mutableStateOf(currentSettings.turn90DegMs.toString()) }
    var slowPwmText by remember(currentSettings) { mutableStateOf(currentSettings.slowPwm.toString()) }
    var mediumPwmText by remember(currentSettings) { mutableStateOf(currentSettings.mediumPwm.toString()) }
    var fastPwmText by remember(currentSettings) { mutableStateOf(currentSettings.fastPwm.toString()) }
    var maxDurText by remember(currentSettings) { mutableStateOf(currentSettings.maxActionDurationMs.toString()) }

    fun applyCalibrationStringsToDraft(): AppSettings {
        return draft.copy(
            msPerMeter = msPerMeterText.toIntOrNull() ?: draft.msPerMeter,
            msPerCm = msPerCmText.toIntOrNull() ?: draft.msPerCm,
            turn90DegMs = turn90DegText.toIntOrNull() ?: draft.turn90DegMs,
            slowPwm = slowPwmText.toIntOrNull() ?: draft.slowPwm,
            mediumPwm = mediumPwmText.toIntOrNull() ?: draft.mediumPwm,
            fastPwm = fastPwmText.toIntOrNull() ?: draft.fastPwm,
            maxActionDurationMs = maxDurText.toIntOrNull() ?: draft.maxActionDurationMs
        ).normalized()
    }

    fun resetCalibrationToDefaults() {
        msPerMeterText = AppSettings.DEFAULT_MS_PER_METER.toString()
        msPerCmText = AppSettings.DEFAULT_MS_PER_CM.toString()
        turn90DegText = AppSettings.DEFAULT_TURN_90_DEG_MS.toString()
        slowPwmText = AppSettings.DEFAULT_SLOW_PWM.toString()
        mediumPwmText = AppSettings.DEFAULT_MEDIUM_PWM.toString()
        fastPwmText = AppSettings.DEFAULT_FAST_PWM.toString()
        maxDurText = AppSettings.DEFAULT_MAX_DURATION_MS.toString()
        draft = draft.copy(
            msPerMeter = AppSettings.DEFAULT_MS_PER_METER,
            msPerCm = AppSettings.DEFAULT_MS_PER_CM,
            turn90DegMs = AppSettings.DEFAULT_TURN_90_DEG_MS,
            slowPwm = AppSettings.DEFAULT_SLOW_PWM,
            mediumPwm = AppSettings.DEFAULT_MEDIUM_PWM,
            fastPwm = AppSettings.DEFAULT_FAST_PWM,
            maxActionDurationMs = AppSettings.DEFAULT_MAX_DURATION_MS
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Pengaturan",
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Konfigurasi koneksi Wemos, Voice Wake Word, LLM Router, dan kalibrasi fisik.",
            color = TextSecondary,
            fontSize = 12.sp
        )

        SectionHeader("Koneksi Wemos (ESP8266)")

        ConfigTextField(
            label = "Alamat Wemos",
            value = draft.wemosUrl,
            placeholder = "http://smartcar.local atau http://192.168.4.1",
            onValueChange = { draft = draft.copy(wemosUrl = it) }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickPresetChip(
                label = "AP (192.168.4.1)",
                selected = draft.wemosUrl.contains("192.168.4.1"),
                onClick = { draft = draft.copy(wemosUrl = "http://192.168.4.1") }
            )
            QuickPresetChip(
                label = "mDNS (smartcar.local)",
                selected = draft.wemosUrl.contains("smartcar.local"),
                onClick = { draft = draft.copy(wemosUrl = "http://smartcar.local") }
            )
        }

        HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
        SectionHeader("Voice Recognition & TTS")

        ConfigTextField(
            label = "Nama Bot (Wake Word)",
            value = draft.botName,
            placeholder = "smart car",
            onValueChange = { draft = draft.copy(botName = it) }
        )

        SettingsToggleRow(
            title = "Wajibkan Wake Word (\"Hei ${draft.botName.ifBlank { "smart car" }}\")",
            subtitle = "Nonaktif = opsional, perintah langsung diproses",
            checked = draft.requireWakeWord,
            onCheckedChange = { draft = draft.copy(requireWakeWord = it) }
        )

        SettingsToggleRow(
            title = "Suara Balasan Per-Langkah (TTS)",
            subtitle = "HP mengucapkan aksi saat mobil menjalankannya",
            checked = draft.ttsEnabled,
            onCheckedChange = { draft = draft.copy(ttsEnabled = it) }
        )

        HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
        SectionHeader("Router AI / LLM Provider")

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
                        draft = draft.copy(
                            providerPreset = preset,
                            routerUrl = nextUrl,
                            routerModel = nextModel
                        )
                    }
                )
            }
        }

        ConfigTextField(
            label = draft.providerPreset.urlFieldLabel,
            value = draft.routerUrl,
            placeholder = draft.providerPreset.defaultBaseUrl.ifEmpty { "https://api.example.com/v1" },
            onValueChange = { draft = draft.copy(routerUrl = it) }
        )

        ConfigTextField(
            label = draft.providerPreset.modelFieldLabel,
            value = draft.routerModel,
            placeholder = draft.providerPreset.defaultModelHint,
            onValueChange = { draft = draft.copy(routerModel = it) }
        )

        ConfigTextField(
            label = "API Key",
            value = draft.routerApiKey,
            placeholder = "Opsional untuk lokal / wajib untuk router cloud",
            onValueChange = { draft = draft.copy(routerApiKey = it) },
            isPassword = !showApiKey,
            trailingAction = {
                TextButton(onClick = { showApiKey = !showApiKey }) {
                    Text(
                        text = if (showApiKey) "Tutup" else "Lihat",
                        color = AccentPrimary,
                        fontSize = 12.sp
                    )
                }
            }
        )

        HorizontalDivider(thickness = 1.dp, color = HairlineBorder)
        SettingsToggleRow(
            title = "Pengaturan Advanced (Kalibrasi Fisik)",
            subtitle = "Atur definisi durasi 1 meter, 1 cm, belok 90°, & preset kecepatan",
            checked = draft.advancedCalibrationEnabled,
            onCheckedChange = { draft = draft.copy(advancedCalibrationEnabled = it) }
        )

        if (draft.advancedCalibrationEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NumericConfigField(
                    label = "1 Meter (ms)",
                    value = msPerMeterText,
                    onValueChange = { msPerMeterText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f)
                )
                NumericConfigField(
                    label = "1 cm (ms)",
                    value = msPerCmText,
                    onValueChange = { msPerCmText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NumericConfigField(
                    label = "Belok 90° (ms)",
                    value = turn90DegText,
                    onValueChange = { turn90DegText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f)
                )
                NumericConfigField(
                    label = "Maks Durasi (ms)",
                    value = maxDurText,
                    onValueChange = { maxDurText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NumericConfigField(
                    label = "PWM Pelan",
                    value = slowPwmText,
                    onValueChange = { slowPwmText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f)
                )
                NumericConfigField(
                    label = "PWM Sedang",
                    value = mediumPwmText,
                    onValueChange = { mediumPwmText = it.filter(Char::isDigit) },
                    modifier = Modifier.weight(1f)
                )
                NumericConfigField(
                    label = "PWM Cepat",
                    value = fastPwmText,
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

        Spacer(modifier = Modifier.height(4.dp))
        Button(
            onClick = { onSave(applyCalibrationStringsToDraft()) },
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentPrimary,
                contentColor = TextPrimary
            ),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(text = "Simpan Pengaturan", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        color = AccentPrimary,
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
        color = if (selected) AccentPrimary else SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) AccentPrimary else HairlineBorder)
    ) {
        Text(
            text = label,
            color = if (selected) TextPrimary else TextSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, color = TextPrimary, fontSize = 13.sp)
            Text(text = subtitle, color = TextMuted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextPrimary,
                checkedTrackColor = AccentPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceElevated,
                uncheckedBorderColor = HairlineBorder
            )
        )
    }
}

@Composable
private fun ConfigTextField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        placeholder = { Text(placeholder, color = TextMuted, fontSize = 12.sp) },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = trailingAction,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentPrimary,
            unfocusedBorderColor = HairlineBorder,
            focusedLabelColor = AccentPrimary,
            unfocusedLabelColor = TextSecondary,
            focusedContainerColor = BgCanvas,
            unfocusedContainerColor = BgCanvas,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun NumericConfigField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = AccentPrimary,
            unfocusedBorderColor = HairlineBorder,
            focusedLabelColor = AccentPrimary,
            unfocusedLabelColor = TextSecondary,
            focusedContainerColor = BgCanvas,
            unfocusedContainerColor = BgCanvas,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
        ),
        modifier = modifier
    )
}
