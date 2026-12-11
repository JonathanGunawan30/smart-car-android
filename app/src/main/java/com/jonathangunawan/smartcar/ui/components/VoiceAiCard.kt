package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.ActiveAiSource
import com.jonathangunawan.smartcar.domain.model.AiEngineMode
import com.jonathangunawan.smartcar.ui.theme.AccentPrimary
import com.jonathangunawan.smartcar.ui.theme.BgCanvas
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.StatusConnected
import com.jonathangunawan.smartcar.ui.theme.StatusWarning
import com.jonathangunawan.smartcar.ui.theme.StopRed
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.SurfaceElevated
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary
import com.jonathangunawan.smartcar.ui.theme.TextSecondary

@Composable
fun VoiceAiCard(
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
    onSend: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Voice & AI",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiEngineMode.entries.forEach { mode ->
                        val selected = mode == aiMode
                        Surface(
                            onClick = { onSelectAiMode(mode) },
                            color = if (selected) AccentPrimary else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) AccentPrimary else HairlineBorder
                            )
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) TextPrimary else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // Indikator status aktif Auto / LLM / ML Offline
            ActiveAiIndicatorRow(
                aiMode = aiMode,
                activeSource = activeAiSource,
                fallbackReason = fallbackReason,
                botName = botName,
                requireWakeWord = requireWakeWord
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onToggleListen,
                    color = if (isListening) StopRed else AccentPrimary,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MicIcon(color = Color.White, size = 20.dp)
                    }
                }

                OutlinedTextField(
                    value = commandText,
                    onValueChange = onCommandTextChange,
                    placeholder = {
                        val hint = when {
                            isListening && partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                            isListening -> "Mendengarkan suara..."
                            requireWakeWord -> "Ketik atau ucapkan \"Hei $botName...\""
                            else -> "Perintah suara / teks..."
                        }
                        Text(
                            text = hint,
                            color = if (isListening) AccentPrimary else TextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPrimary,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = BgCanvas,
                        unfocusedContainerColor = BgCanvas,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    onClick = onSend,
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.size(50.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SendIcon(color = TextPrimary, size = 18.dp)
                    }
                }
            }

            val statusOutput = if (isProcessing) {
                activeAiSource.badgeText
            } else {
                lastResponse
            }

            Text(
                text = statusOutput,
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActiveAiIndicatorRow(
    aiMode: AiEngineMode,
    activeSource: ActiveAiSource,
    fallbackReason: String?,
    botName: String,
    requireWakeWord: Boolean
) {
    val dotColor = when (activeSource) {
        ActiveAiSource.AUTO_LLM, ActiveAiSource.LLM_ONLY -> StatusConnected
        ActiveAiSource.AUTO_ML_FALLBACK -> StatusWarning
        ActiveAiSource.AUTO_TRYING_LLM, ActiveAiSource.ML_ONLY -> AccentPrimary
        ActiveAiSource.IDLE -> TextMuted
    }

    val badgeLabel = when {
        aiMode == AiEngineMode.AUTO && activeSource == ActiveAiSource.IDLE -> "Auto • Prioritas LLM"
        else -> activeSource.badgeText
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = SurfaceElevated,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = badgeLabel,
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        val rightNote = if (fallbackReason != null) {
            fallbackReason
        } else if (requireWakeWord) {
            "Wajib: Hei $botName"
        } else {
            "Wake word opsional"
        }

        Text(
            text = rightNote,
            color = if (fallbackReason != null) StatusWarning else TextMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
