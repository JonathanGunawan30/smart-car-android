package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

@Composable
fun ArrowTriangleIcon(color: Color, angleDegrees: Float, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            when (angleDegrees) {
                0f -> {
                    moveTo(w * 0.5f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.78f)
                    lineTo(w * 0.16f, h * 0.78f)
                }
                180f -> {
                    moveTo(w * 0.5f, h * 0.82f)
                    lineTo(w * 0.84f, h * 0.22f)
                    lineTo(w * 0.16f, h * 0.22f)
                }
                -90f -> {
                    moveTo(w * 0.18f, h * 0.5f)
                    lineTo(w * 0.78f, h * 0.16f)
                    lineTo(w * 0.78f, h * 0.84f)
                }
                else -> {
                    moveTo(w * 0.82f, h * 0.5f)
                    lineTo(w * 0.22f, h * 0.16f)
                    lineTo(w * 0.22f, h * 0.84f)
                }
            }
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
fun MicIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.1f

        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.34f, h * 0.08f),
            size = Size(w * 0.32f, h * 0.5f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.2f, h * 0.26f),
            size = Size(w * 0.6f, h * 0.46f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.5f, h * 0.72f),
            end = Offset(w * 0.5f, h * 0.9f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.32f, h * 0.9f),
            end = Offset(w * 0.68f, h * 0.9f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun SendIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.14f, h * 0.16f)
            lineTo(w * 0.88f, h * 0.5f)
            lineTo(w * 0.14f, h * 0.84f)
            lineTo(w * 0.28f, h * 0.5f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
fun GearIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val center = Offset(w / 2f, this.size.height / 2f)
        val stroke = w * 0.12f

        drawCircle(
            color = color,
            radius = w * 0.22f,
            center = center,
            style = Stroke(width = stroke)
        )
        drawCircle(
            color = color,
            radius = w * 0.38f,
            center = center,
            style = Stroke(
                width = stroke * 0.9f,
                join = StrokeJoin.Round,
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(w * 0.16f, w * 0.14f),
                    0f
                )
            )
        )
    }
}

@Composable
fun SignalBarsIcon(
    activeBars: Int,
    activeColor: Color,
    inactiveColor: Color,
    size: Dp
) {
    Canvas(modifier = Modifier.size(size)) {
        val totalBars = 4
        val w = this.size.width
        val h = this.size.height
        val gap = w * 0.1f
        val barWidth = (w - gap * (totalBars - 1)) / totalBars

        for (i in 0 until totalBars) {
            val fraction = 0.32f + i * 0.22f
            val barHeight = h * fraction
            val left = i * (barWidth + gap)
            val top = h - barHeight
            drawRoundRect(
                color = if (i < activeBars) activeColor else inactiveColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth * 0.35f, barWidth * 0.35f)
            )
        }
    }
}
