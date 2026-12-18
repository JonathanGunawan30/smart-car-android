package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.ui.theme.AccentInk
import com.jonathangunawan.smartcar.ui.theme.AccentOnPrimary
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.BgRecessed
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.HairlineStrong
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceActive
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TelemetryLabelStyle
import com.jonathangunawan.smartcar.ui.theme.TelemetryValueStyle
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun VoiceAiDock(
    aiMode: AiEngineMode,
    activeAiSource: ActiveAiSource,
    fallbackReason: String?,
    botName: String,
    requireWakeWord: Boolean,
    isProcessing: Boolean,
    isListening: Boolean,
    partialTranscript: String,
    commandText: String,
    lastResponse: String,
    onSelectAiMode: (AiEngineMode) -> Unit,
    onToggleListen: () -> Unit,
    onCommandTextChange: (String) -> Unit,
    onSend: () -> Unit,
    compact: Boolean = false
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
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
                ActiveAiBadge(
                    aiMode = aiMode,
                    activeSource = activeAiSource,
                    fallbackReason = fallbackReason,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(BgRecessed)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AiEngineMode.entries.forEach { mode ->
                        val selected = mode == aiMode
                        Surface(
                            onClick = { onSelectAiMode(mode) },
                            color = if (selected) SurfaceActive else Color.Transparent,
                            shape = RoundedCornerShape(8.dp),
                            border = if (selected) BorderStroke(1.dp, HairlineStrong) else null
                        ) {
                            Text(
                                text = when (mode) {
                                    AiEngineMode.AUTO -> "Auto"
                                    AiEngineMode.LLM -> "LLM"
                                    AiEngineMode.ML -> "ML"
                                },
                                style = TelemetryLabelStyle,
                                color = if (selected) TextPrimary else TextMuted,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Live Step Output Strip
            val statusOutput = when {
                isProcessing -> activeAiSource.badgeText
                fallbackReason != null -> "$lastResponse ($fallbackReason)"
                else -> lastResponse
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgRecessed)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = ">",
                    style = TelemetryValueStyle,
                    color = AccentInk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = statusOutput,
                    color = if (fallbackReason != null) StatusWarning else TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onToggleListen,
                    color = if (isListening) StopRed else AccentPrimary,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MicCapsuleIcon(
                            color = AccentOnPrimary,
                            size = 18.dp
                        )
                    }
                }

                // Input berbasis BasicTextField agar jauh lebih ringan daripada OutlinedTextField Material3
                Surface(
                    color = BgRecessed,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (commandText.isEmpty()) {
                            val hint = when {
                                isListening && partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                                isListening -> "Mendengarkan suara"
                                requireWakeWord -> "Sebut \"Hei $botName\""
                                else -> "Bicara atau ketik perintah"
                            }
                            Text(
                                text = hint,
                                color = if (isListening) AccentInk else TextMuted,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = commandText,
                            onValueChange = onCommandTextChange,
                            singleLine = true,
                            textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(AccentInk),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSend() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Surface(
                    onClick = onSend,
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SendCommandIcon(color = TextPrimary, size = 18.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveAiBadge(
    aiMode: AiEngineMode,
    activeSource: ActiveAiSource,
    fallbackReason: String?,
    modifier: Modifier = Modifier
) {
    val dotColor = when (activeSource) {
        ActiveAiSource.AUTO_LLM, ActiveAiSource.LLM_ONLY -> StatusConnected
        ActiveAiSource.AUTO_ML_FALLBACK -> StatusWarning
        ActiveAiSource.AUTO_TRYING_LLM, ActiveAiSource.ML_ONLY -> AccentInk
        ActiveAiSource.IDLE -> TextMuted
    }

    val badgeLabel = when {
        aiMode == AiEngineMode.AUTO && activeSource == ActiveAiSource.IDLE -> "Auto · Prioritas LLM"
        else -> activeSource.badgeText
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = badgeLabel,
            style = TelemetryLabelStyle,
            color = if (fallbackReason != null) StatusWarning else TextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
