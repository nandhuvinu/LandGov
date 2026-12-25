package com.landgov.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.landgov.app.ui.theme.DisplayFontFamily
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

private val GRID_COORDS = listOf(-0.54f, -0.36f, -0.18f, 0f, 0.18f, 0.36f, 0.54f)

private val POLYGON_PTS = listOf(
    -0.36f to -0.36f,
    0.24f to -0.62f,
    0.44f to -0.22f,
    0.39f to -0.02f,
    0.0f to 0.48f,
    -0.50f to 0.18f
)

private val RIBBON_PTS = listOf(
    0.24f to -0.62f,
    0.44f to -0.22f,
    0.0f to 0.48f,
    0.08f to 0.32f,
    0.36f to -0.19f,
    0.20f to -0.53f
)

private fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)

private fun easeOutCubic(t: Float): Float {
    val x = clamp01(t)
    val inv = 1f - x
    return 1f - inv * inv * inv
}

private fun easeInOutCubic(t: Float): Float {
    val x = clamp01(t)
    return if (x < 0.5f) 4f * x * x * x else {
        val k = -2f * x + 2f
        1f - (k * k * k) / 2f
    }
}

private fun easeOutBack(t: Float): Float {
    val x = clamp01(t)
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val xm1 = x - 1f
    return 1f + c3 * xm1 * xm1 * xm1 + c1 * xm1 * xm1
}

@Composable
fun LandGovHeroLogoCanvas(
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val infiniteTransition = rememberInfiniteTransition(label = "landgov_hero_cinema")
    // Start at phase 2.9s so the initial frame renders the iconic grid + parcel + emerald pin immediately,
    // then loops smoothly through the full 8-second CAD trace -> pin drop -> wordmark lockup.
    val timeSec by infiniteTransition.animateFloat(
        initialValue = 2.8f,
        targetValue = 10.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hero_time"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val t = timeSec % 8.0f

        val fadeIn = easeOutCubic(t / 0.35f)
        val fadeOut = if (t > 7.35f) 1f - easeInOutCubic((t - 7.35f) / 0.65f) else 1f
        val masterAlpha = (fadeIn * fadeOut).coerceIn(0.85f, 1f)
        val camZoom = 1.04f - easeOutCubic(t / 6.5f) * 0.04f

        // Deep studio navy radial backdrop matching web LandGovLogoVideo
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF0E3159), Color(0xFF09223F), Color(0xFF051529)),
                center = Offset(w * 0.5f, h * 0.45f),
                radius = maxOf(w, h) * 0.8f
            )
        )

        val minDim = min(w, h)
        // Subtle concentric radial blueprint rings
        for (i in 1..3) {
            val rFrac = i * 0.25f
            drawCircle(
                color = Color(0xFF7DD3FC).copy(alpha = 0.08f * masterAlpha),
                radius = minDim * rFrac * camZoom,
                center = Offset(w * 0.5f, h * 0.48f),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        val lockupT = easeInOutCubic((t - 4.1f) / 0.9f)
        val emblemScale = minDim * 0.37f * (1f - lockupT * 0.18f) * camZoom
        val cx = w * 0.5f
        val cy = h * (0.5f - lockupT * 0.10f)

        // 1. CAD Survey Grid Lines
        val gridProg = easeOutCubic((t - 0.08f) / 1.1f)
        if (gridProg > 0f) {
            GRID_COORDS.forEachIndexed { idx, g ->
                val distIdx = abs(idx - 3)
                val localP = clamp01((gridProg - distIdx * 0.08f) / 0.7f)
                if (localP > 0f) {
                    val limit = when (idx) {
                        3 -> 0.78f
                        0, 6 -> 0.48f
                        else -> 0.68f
                    }
                    val span = limit * easeOutCubic(localP) * emblemScale
                    val gx = cx + g * emblemScale
                    val gy = cy + g * emblemScale
                    val strokeW = maxOf(1.dp.toPx(), emblemScale * 0.011f)
                    val gridColor = Color.White.copy(alpha = 0.48f * masterAlpha)

                    drawLine(
                        color = gridColor,
                        start = Offset(gx, cy - span),
                        end = Offset(gx, cy + span),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = gridColor,
                        start = Offset(cx - span, gy),
                        end = Offset(cx + span, gy),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Diagonal triangulation lines
            val diagP = easeOutCubic((t - 0.35f) / 0.9f)
            if (diagP > 0f) {
                val diagColor = Color(0xFFE2E8F0).copy(alpha = 0.38f * masterAlpha * diagP)
                val diagStroke = maxOf(0.8.dp.toPx(), emblemScale * 0.008f)
                for (d in -2..2) {
                    val off = d * 0.18f
                    drawLine(
                        color = diagColor,
                        start = Offset(cx + (-0.48f + maxOf(0f, off)) * emblemScale, cy + (-0.48f - minOf(0f, off)) * emblemScale),
                        end = Offset(cx + (0.48f + minOf(0f, off)) * emblemScale, cy + (0.48f - maxOf(0f, off)) * emblemScale),
                        strokeWidth = diagStroke
                    )
                    drawLine(
                        color = diagColor,
                        start = Offset(cx + (-0.48f + maxOf(0f, off)) * emblemScale, cy + (0.48f + minOf(0f, off)) * emblemScale),
                        end = Offset(cx + (0.48f + minOf(0f, off)) * emblemScale, cy + (-0.48f + maxOf(0f, off)) * emblemScale),
                        strokeWidth = diagStroke
                    )
                }
            }
        }

        // 2. Bold Asymmetrical Surveyed Parcel Polygon Trace
        val polyP = clamp01((t - 0.95f) / 1.25f)
        if (polyP > 0f) {
            val segLengths = FloatArray(POLYGON_PTS.size)
            var totalLen = 0f
            for (i in POLYGON_PTS.indices) {
                val (ax, ay) = POLYGON_PTS[i]
                val (bx, by) = POLYGON_PTS[(i + 1) % POLYGON_PTS.size]
                val len = hypot(bx - ax, by - ay)
                segLengths[i] = len
                totalLen += len
            }

            val drawLen = easeInOutCubic(polyP) * totalLen
            var accum = 0f
            val path = Path().apply {
                moveTo(cx + POLYGON_PTS[0].first * emblemScale, cy + POLYGON_PTS[0].second * emblemScale)
                for (i in POLYGON_PTS.indices) {
                    val (ax, ay) = POLYGON_PTS[i]
                    val (bx, by) = POLYGON_PTS[(i + 1) % POLYGON_PTS.size]
                    val segLen = segLengths[i]
                    if (accum + segLen <= drawLen) {
                        lineTo(cx + bx * emblemScale, cy + by * emblemScale)
                        accum += segLen
                    } else {
                        val rem = ((drawLen - accum) / segLen).coerceIn(0f, 1f)
                        lineTo(
                            cx + (ax + (bx - ax) * rem) * emblemScale,
                            cy + (ay + (by - ay) * rem) * emblemScale
                        )
                        break
                    }
                }
            }

            // Soft cyan glow behind polygon
            drawPath(
                path = path,
                color = Color(0xFF7DD3FC).copy(alpha = 0.28f * masterAlpha),
                style = Stroke(width = maxOf(6.dp.toPx(), emblemScale * 0.08f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = path,
                color = Color.White.copy(alpha = masterAlpha),
                style = Stroke(width = maxOf(2.8.dp.toPx(), emblemScale * 0.044f), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Beveled right-edge ribbon
            val ribbonAlpha = easeOutCubic((t - 1.95f) / 0.55f)
            if (ribbonAlpha > 0f) {
                val ribbon = Path().apply {
                    RIBBON_PTS.forEachIndexed { i, (rx, ry) ->
                        val px = cx + rx * emblemScale
                        val py = cy + ry * emblemScale
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
                drawPath(
                    path = ribbon,
                    color = Color.White.copy(alpha = masterAlpha * ribbonAlpha)
                )
            }
        }

        // 3. Emerald Civic Location Pin & Concentric Ripple Rings
        val pinX = cx + 0.08f * emblemScale
        val pinBaseY = cy + 0.07f * emblemScale

        // Concentric verification ripple rings around pin
        val ripplePhase = ((t - 2.4f).coerceAtLeast(0f) % 2.4f) / 2.4f
        for (ringIdx in 0..1) {
            val wp = (ripplePhase + ringIdx * 0.4f) % 1f
            drawCircle(
                color = (if (ringIdx == 0) Color(0xFF34D399) else Color(0xFF7DD3FC))
                    .copy(alpha = masterAlpha * (1f - wp) * 0.65f),
                radius = emblemScale * (0.12f + wp * 0.55f),
                center = Offset(pinX, pinBaseY),
                style = Stroke(width = maxOf(1.5.dp.toPx(), emblemScale * 0.016f))
            )
        }

        val pinDropP = clamp01((t - 2.1f) / 0.6f)
        if (pinDropP > 0f) {
            val dropEase = easeOutBack(pinDropP)
            val dropOffset = (1f - dropEase) * emblemScale * 0.38f
            val pinS = emblemScale * 0.17f * minOf(1f, pinDropP * 2.2f)
            val tipY = pinBaseY - dropOffset

            // Teardrop pin path
            val pinPath = Path().apply {
                moveTo(pinX, tipY)
                cubicTo(
                    pinX - pinS * 0.85f, tipY - pinS * 0.65f,
                    pinX - pinS * 0.92f, tipY - pinS * 1.45f,
                    pinX, tipY - pinS * 1.65f
                )
                cubicTo(
                    pinX + pinS * 0.92f, tipY - pinS * 1.45f,
                    pinX + pinS * 0.85f, tipY - pinS * 0.65f,
                    pinX, tipY
                )
                close()
            }
            drawPath(path = pinPath, color = Color(0xFF1B7A4B).copy(alpha = masterAlpha))
            drawPath(
                path = pinPath,
                color = Color(0xFF6EE7B7).copy(alpha = masterAlpha),
                style = Stroke(width = maxOf(1.2.dp.toPx(), pinS * 0.12f))
            )
            drawCircle(
                color = Color.White.copy(alpha = masterAlpha),
                radius = pinS * 0.27f,
                center = Offset(pinX, tipY - pinS * 1.05f)
            )
        }

        // 4. Wordmark lockup reveal during final phase of the loop
        val wordmarkP = easeOutCubic((t - 4.25f) / 0.8f)
        if (wordmarkP > 0f) {
            drawWordmarkLockup(
                textMeasurer = textMeasurer,
                cx = cx,
                titleY = cy + emblemScale * 0.90f + (1f - wordmarkP) * 10.dp.toPx(),
                alpha = masterAlpha * wordmarkP,
                width = w
            )
        }
    }
}

private fun DrawScope.drawWordmarkLockup(
    textMeasurer: TextMeasurer,
    cx: Float,
    titleY: Float,
    alpha: Float,
    width: Float
) {
    val titleLayout = textMeasurer.measure(
        text = "LandGov",
        style = TextStyle(
            fontFamily = DisplayFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = Color.White.copy(alpha = alpha)
        )
    )
    drawText(
        textLayoutResult = titleLayout,
        topLeft = Offset(cx - titleLayout.size.width / 2f, titleY - titleLayout.size.height / 2f)
    )
    val lineY = titleY + titleLayout.size.height * 0.52f
    val halfLine = minOf(68.dp.toPx(), width * 0.16f)
    drawLine(
        color = Color(0xFF34D399).copy(alpha = alpha),
        start = Offset(cx - halfLine, lineY),
        end = Offset(cx + halfLine, lineY),
        strokeWidth = 2.dp.toPx()
    )
}
