package com.andres.framedultra.ui.darkroom

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.andres.framedultra.ui.theme.FramedColors
import com.andres.framedultra.ui.theme.FramedTypography
import java.util.Locale
import kotlin.math.abs

/**
 * Photographic ruler-style slider with center 0 notch, haptic zero-crossing,
 * and double-tap reset to [defaultValue].
 */
@Composable
fun OpticalRulerSlider(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    defaultValue: Float = 0f,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    val formattedValue = String.format(Locale.US, "%+.2f", value)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = FramedTypography.InstrumentLabel,
                color = FramedColors.BoneWhite
            )
            Text(
                text = if (abs(value) < 0.005f) "0.00" else formattedValue,
                style = FramedTypography.TabularTelemetry,
                color = if (abs(value - defaultValue) < 0.01f) {
                    FramedColors.MutedSilver
                } else {
                    FramedColors.LeicaAmber
                }
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .pointerInput(min, max, defaultValue) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnValueChange(defaultValue)
                        }
                    )
                }
                .pointerInput(min, max, defaultValue) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        val span = max - min
                        val prev = currentValue
                        val rawNext = (prev + (dragAmount / widthPx) * span).coerceIn(min, max)

                        val crossedZero = (prev < 0f && rawNext >= 0f) || (prev > 0f && rawNext <= 0f)
                        val zeroSnapBand = span * 0.014f
                        val next = if (min < 0f && max > 0f && abs(rawNext) < zeroSnapBand && crossedZero) {
                            0f
                        } else {
                            rawNext
                        }

                        if (crossedZero || (prev != 0f && next == 0f)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        currentOnValueChange(next)
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val cy = h * 0.52f
            val span = (max - min).coerceAtLeast(0.001f)

            // Tick ruler marks
            val tickCount = 36
            for (i in 0..tickCount) {
                val frac = i / tickCount.toFloat()
                val x = frac * w
                val isMajor = i % 6 == 0
                val tickHalf = if (isMajor) 7.dp.toPx() else 3.5.dp.toPx()
                drawLine(
                    color = if (isMajor) FramedColors.MutedSilver.copy(alpha = 0.65f) else FramedColors.GlassBorder,
                    start = Offset(x, cy - tickHalf),
                    end = Offset(x, cy + tickHalf),
                    strokeWidth = if (isMajor) 1.3.dp.toPx() else 0.9.dp.toPx()
                )
            }

            // Center 0 marker if range spans 0
            if (min < 0f && max > 0f) {
                val zeroX = ((0f - min) / span) * w
                drawLine(
                    color = FramedColors.BoneWhite.copy(alpha = 0.65f),
                    start = Offset(zeroX, cy - 10.dp.toPx()),
                    end = Offset(zeroX, cy + 10.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Active value indicator needle
            val valNorm = ((value - min) / span).coerceIn(0f, 1f)
            val needleX = valNorm * w
            drawLine(
                color = FramedColors.LeicaAmber,
                start = Offset(needleX, 2.dp.toPx()),
                end = Offset(needleX, h - 2.dp.toPx()),
                strokeWidth = 2.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = FramedColors.LeicaAmber,
                radius = 3.5.dp.toPx(),
                center = Offset(needleX, cy)
            )
        }
    }
}
