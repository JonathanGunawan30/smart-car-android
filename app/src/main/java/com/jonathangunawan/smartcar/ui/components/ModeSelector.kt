package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jonathangunawan.smartcar.domain.model.RobotMode
import com.jonathangunawan.smartcar.ui.theme.HairlineBorder
import com.jonathangunawan.smartcar.ui.theme.HairlineStrong
import com.jonathangunawan.smartcar.ui.theme.SurfaceActive
import com.jonathangunawan.smartcar.ui.theme.SurfaceCard
import com.jonathangunawan.smartcar.ui.theme.TextMuted
import com.jonathangunawan.smartcar.ui.theme.TextPrimary

private val TopRowModes = listOf(RobotMode.MANUAL, RobotMode.AVOID, RobotMode.FOLLOW)
private val BottomRowModes = listOf(RobotMode.SPIN, RobotMode.PATROL)

@Composable
fun ModeSelector(
    selectedMode: RobotMode,
    onSelectMode: (RobotMode) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceCard)
            .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ModeSelectorRow(
            modes = TopRowModes,
            selectedMode = selectedMode,
            onSelectMode = onSelectMode
        )
        ModeSelectorRow(
            modes = BottomRowModes,
            selectedMode = selectedMode,
            onSelectMode = onSelectMode
        )
    }
}

@Composable
private fun ModeSelectorRow(
    modes: List<RobotMode>,
    selectedMode: RobotMode,
    onSelectMode: (RobotMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        modes.forEach { mode ->
            val selected = mode == selectedMode
            Surface(
                onClick = { onSelectMode(mode) },
                color = if (selected) SurfaceActive else Color.Transparent,
                shape = RoundedCornerShape(8.dp),
                border = if (selected) BorderStroke(1.dp, HairlineStrong) else null,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = mode.label,
                    color = if (selected) TextPrimary else TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                )
            }
        }
    }
}
