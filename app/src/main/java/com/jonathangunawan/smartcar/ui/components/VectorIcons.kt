package com.jonathangunawan.smartcar.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun StopOctagonIcon(color: Color, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val c = 0.30f
                val octagon = Path().apply {
                    moveTo(w * c, h * 0.08f)
                    lineTo(w * (1f - c), h * 0.08f)
                    lineTo(w * 0.92f, h * c)
                    lineTo(w * 0.92f, h * (1f - c))
                    lineTo(w * (1f - c), h * 0.92f)
                    lineTo(w * c, h * 0.92f)
                    lineTo(w * 0.08f, h * (1f - c))
                    lineTo(w * 0.08f, h * c)
                    close()
                }
                val strokeStyle = Stroke(width = w * 0.1f, join = StrokeJoin.Round)
                val innerTopLeft = Offset(w * 0.34f, h * 0.34f)
                val innerSize = Size(w * 0.32f, h * 0.32f)
                val innerRadius = CornerRadius(w * 0.06f, w * 0.06f)

                onDrawBehind {
                    drawPath(path = octagon, color = color, style = strokeStyle)
                    drawRoundRect(
                        color = color,
                        topLeft = innerTopLeft,
                        size = innerSize,
                        cornerRadius = innerRadius
                    )
                }
            }
    )
}

@Composable
fun HeadlightIcon(isOn: Boolean, color: Color, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val strokeWidth = w * 0.1f
                val strokeStyle = Stroke(width = strokeWidth, join = StrokeJoin.Round)
                val housing = Path().apply {
                    moveTo(w * 0.42f, h * 0.22f)
                    lineTo(w * 0.48f, h * 0.22f)
                    lineTo(w * 0.48f, h * 0.78f)
                    lineTo(w * 0.42f, h * 0.78f)
                    cubicTo(w * 0.14f, h * 0.78f, w * 0.14f, h * 0.22f, w * 0.42f, h * 0.22f)
                    close()
                }
                val r1Start = Offset(w * 0.60f, h * 0.30f)
                val r1End = Offset(w * 0.88f, h * 0.22f)
                val r2Start = Offset(w * 0.60f, h * 0.50f)
                val r2End = Offset(w * 0.90f, h * 0.50f)
                val r3Start = Offset(w * 0.60f, h * 0.70f)
                val r3End = Offset(w * 0.88f, h * 0.78f)

                onDrawBehind {
                    if (isOn) {
                        drawPath(path = housing, color = color)
                    } else {
                        drawPath(path = housing, color = color, style = strokeStyle)
                    }
                    val rayColor = color.copy(alpha = if (isOn) 1f else 0.45f)
                    drawLine(rayColor, r1Start, r1End, strokeWidth, cap = StrokeCap.Round)
                    drawLine(rayColor, r2Start, r2End, strokeWidth, cap = StrokeCap.Round)
                    drawLine(rayColor, r3Start, r3End, strokeWidth, cap = StrokeCap.Round)
                }
            }
    )
}

@Composable
fun SpeedGaugeIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.11f

        drawArc(
            color = color.copy(alpha = 0.35f),
            startAngle = 145f,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = Offset(w * 0.12f, h * 0.14f),
            size = Size(w * 0.76f, h * 0.76f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = 145f,
            sweepAngle = 155f,
            useCenter = false,
            topLeft = Offset(w * 0.12f, h * 0.14f),
            size = Size(w * 0.76f, h * 0.76f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.50f, h * 0.54f),
            end = Offset(w * 0.70f, h * 0.32f),
            strokeWidth = stroke * 0.95f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = color,
            radius = w * 0.09f,
            center = Offset(w * 0.50f, h * 0.54f)
        )
    }
}

@Composable
fun SonarRadarIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.10f

        drawCircle(
            color = color,
            radius = w * 0.11f,
            center = Offset(w * 0.24f, h * 0.50f)
        )
        drawArc(
            color = color.copy(alpha = 0.85f),
            startAngle = -48f,
            sweepAngle = 96f,
            useCenter = false,
            topLeft = Offset(w * 0.08f, h * 0.24f),
            size = Size(w * 0.52f, h * 0.52f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawArc(
            color = color.copy(alpha = 0.48f),
            startAngle = -52f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = Offset(w * 0.02f, h * 0.10f),
            size = Size(w * 0.82f, h * 0.80f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun MicCapsuleIcon(color: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.10f

        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.35f, h * 0.10f),
            size = Size(w * 0.30f, h * 0.46f),
            cornerRadius = CornerRadius(w * 0.15f, w * 0.15f)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.24f),
            size = Size(w * 0.56f, h * 0.46f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = color,
            start = Offset(w * 0.50f, h * 0.70f),
            end = Offset(w * 0.50f, h * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(w * 0.34f, h * 0.88f),
            end = Offset(w * 0.66f, h * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun SendCommandIcon(color: Color, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val path = Path().apply {
                    moveTo(w * 0.16f, h * 0.18f)
                    lineTo(w * 0.88f, h * 0.50f)
                    lineTo(w * 0.16f, h * 0.82f)
                    lineTo(w * 0.30f, h * 0.50f)
                    close()
                }
                onDrawBehind {
                    drawPath(path = path, color = color)
                }
            }
    )
}

@Composable
fun MachinedGearIcon(color: Color, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .drawWithCache {
                val w = this.size.width
                val cx = w / 2f
                val cy = this.size.height / 2f
                val teeth = 8
                val outerR = w * 0.44f
                val rootR = w * 0.33f
                val innerR = w * 0.16f
                val step = (2.0 * PI) / teeth

                val gearPath = Path()
                for (i in 0 until teeth) {
                    val baseAngle = i * step
                    val a1 = baseAngle - step * 0.26
                    val a2 = baseAngle - step * 0.13
                    val a3 = baseAngle + step * 0.13
                    val a4 = baseAngle + step * 0.26

                    val p1 = Offset((cx + rootR * cos(a1)).toFloat(), (cy + rootR * sin(a1)).toFloat())
                    val p2 = Offset((cx + outerR * cos(a2)).toFloat(), (cy + outerR * sin(a2)).toFloat())
                    val p3 = Offset((cx + outerR * cos(a3)).toFloat(), (cy + outerR * sin(a3)).toFloat())
                    val p4 = Offset((cx + rootR * cos(a4)).toFloat(), (cy + rootR * sin(a4)).toFloat())

                    if (i == 0) gearPath.moveTo(p1.x, p1.y) else gearPath.lineTo(p1.x, p1.y)
                    gearPath.lineTo(p2.x, p2.y)
                    gearPath.lineTo(p3.x, p3.y)
                    gearPath.lineTo(p4.x, p4.y)
                }
                gearPath.close()
                val strokeStyle = Stroke(width = w * 0.085f, join = StrokeJoin.Round)
                val center = Offset(cx, cy)

                onDrawBehind {
                    drawPath(path = gearPath, color = color, style = strokeStyle)
                    drawCircle(color = color, radius = innerR, center = center, style = strokeStyle)
                }
            }
    )
}

@Composable
fun SignalAntennaIcon(
    activeBars: Int,
    activeColor: Color,
    inactiveColor: Color,
    size: Dp
) {
    Canvas(modifier = Modifier.size(size)) {
        val totalBars = 4
        val w = this.size.width
        val h = this.size.height
        val gap = w * 0.10f
        val barWidth = (w - gap * (totalBars - 1)) / totalBars

        for (i in 0 until totalBars) {
            val fraction = 0.28f + i * 0.24f
            val barHeight = h * fraction
            val left = i * (barWidth + gap)
            val top = h - barHeight
            drawRoundRect(
                color = if (i < activeBars) activeColor else inactiveColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth * 0.30f, barWidth * 0.30f)
            )
        }
    }
}
