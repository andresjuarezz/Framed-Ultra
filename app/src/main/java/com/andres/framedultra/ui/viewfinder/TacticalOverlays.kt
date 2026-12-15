package com.andres.framedultra.ui.viewfinder

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andres.framedultra.ai.FramingCandidate
import com.andres.framedultra.spatial.GuidanceState
import com.andres.framedultra.spatial.LockState
import com.andres.framedultra.ui.ViewfinderHelpers
import com.andres.framedultra.ui.theme.FramedColors
import com.andres.framedultra.ui.theme.FramedTypography
import com.andres.framedultra.ui.theme.SmokedGlassPill
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draws the optional 15% opacity 3x3 composition grid and a minimalist central Leica horizon bar.
 * Reads [rollDegProvider] strictly inside DrawScope so 120 Hz sensor updates incur zero recompositions.
 */
@Composable
fun HorizonAndGridCanvas(
    showGrid: Boolean,
    rollDegProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
    ) {
        val w = size.width
        val h = size.height

        if (showGrid) {
            val gridColor = Color.White.copy(alpha = 0.15f)
            val stroke = 0.8.dp.toPx()
            for (i in 1..2) {
                val x = w * (i / 3f)
                val y = h * (i / 3f)
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = stroke)
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = stroke)
            }
        }

        val roll = rollDegProvider()
        val isLevel = abs(roll) < 1.5f
        val barColor = if (isLevel) {
            FramedColors.LockEmerald.copy(alpha = 0.9f)
        } else {
            FramedColors.BoneWhite.copy(alpha = 0.55f)
        }

        val cx = w * 0.5f
        val cy = h * 0.5f
        val halfSpan = 26.dp.toPx()
        val gap = 7.dp.toPx()
        val strokePx = if (isLevel) 1.6.dp.toPx() else 1.2.dp.toPx()

        // Fixed outer reference ticks
        val refColor = Color.White.copy(alpha = 0.25f)
        drawLine(
            refColor,
            Offset(cx - halfSpan - 10.dp.toPx(), cy),
            Offset(cx - halfSpan - 3.dp.toPx(), cy),
            strokeWidth = 1.dp.toPx()
        )
        drawLine(
            refColor,
            Offset(cx + halfSpan + 3.dp.toPx(), cy),
            Offset(cx + halfSpan + 10.dp.toPx(), cy),
            strokeWidth = 1.dp.toPx()
        )

        rotate(degrees = -roll, pivot = Offset(cx, cy)) {
            drawLine(
                color = barColor,
                start = Offset(cx - halfSpan, cy),
                end = Offset(cx - gap, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = barColor,
                start = Offset(cx + gap, cy),
                end = Offset(cx + halfSpan, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = barColor,
                radius = 1.8.dp.toPx(),
                center = Offset(cx, cy)
            )
        }
    }
}

/**
 * Subtle golden optical sweep animation shown while Gemini 4 analyzes the scene.
 */
@Composable
fun OpticalScanSweepOverlay(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "optical_scan_sweep")
    val sweepProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep_y"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
            val y = size.height * sweepProgress
            val bandHeight = 84.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        FramedColors.LeicaAmber.copy(alpha = 0.18f),
                        FramedColors.LeicaAmber.copy(alpha = 0.45f),
                        Color.Transparent
                    ),
                    startY = (y - bandHeight).coerceAtLeast(0f),
                    endY = (y + 12.dp.toPx()).coerceAtMost(size.height)
                ),
                topLeft = Offset(0f, (y - bandHeight).coerceAtLeast(0f)),
                size = Size(size.width, bandHeight + 12.dp.toPx())
            )
            drawLine(
                color = FramedColors.LeicaAmber.copy(alpha = 0.85f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.25.dp.toPx()
            )
        }

        SmokedGlassPill(
            modifier = Modifier.align(Alignment.Center),
            borderColor = FramedColors.LeicaAmber.copy(alpha = 0.55f)
        ) {
            Text(
                text = "Analizando luz y planos...",
                style = FramedTypography.InstrumentLabel,
                color = FramedColors.BoneWhite,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
    }
}

/**
 * Renders the 3 Gemini-proposed hidden framings with crisp L-corners mapped to PreviewView coordinates.
 * When one box is selected, the remaining boxes dim to 20% opacity.
 */
@Composable
fun SelectionBoxesOverlay(
    candidates: List<FramingCandidate>,
    selectedId: String?,
    onSelect: (FramingCandidate) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportW = with(density) { maxWidth.toPx() }
        val viewportH = with(density) { maxHeight.toPx() }

        Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
            val cornerLen = 18.dp.toPx()
            candidates.forEach { candidate ->
                val rect = ViewfinderHelpers.mapNormalizedBoxToViewport(
                    candidate.box,
                    viewportW,
                    viewportH
                )
                val isSelected = selectedId == candidate.id
                val alpha = when {
                    selectedId == null -> 0.92f
                    isSelected -> 1.0f
                    else -> 0.20f
                }
                val color = if (isSelected) {
                    FramedColors.LeicaAmber
                } else {
                    FramedColors.BoneWhite.copy(alpha = alpha)
                }
                val stroke = if (isSelected) 2.2.dp.toPx() else 1.5.dp.toPx()

                // Subtle fill tint on selected candidate
                if (isSelected) {
                    drawRect(
                        color = FramedColors.LeicaAmber.copy(alpha = 0.08f),
                        topLeft = Offset(rect.leftPx, rect.topPx),
                        size = Size(rect.widthPx, rect.heightPx)
                    )
                }

                // Top-left L
                drawLine(color, Offset(rect.leftPx, rect.topPx), Offset(rect.leftPx + cornerLen, rect.topPx), stroke)
                drawLine(color, Offset(rect.leftPx, rect.topPx), Offset(rect.leftPx, rect.topPx + cornerLen), stroke)
                // Top-right L
                drawLine(color, Offset(rect.rightPx - cornerLen, rect.topPx), Offset(rect.rightPx, rect.topPx), stroke)
                drawLine(color, Offset(rect.rightPx, rect.topPx), Offset(rect.rightPx, rect.topPx + cornerLen), stroke)
                // Bottom-left L
                drawLine(color, Offset(rect.leftPx, rect.bottomPx - cornerLen), Offset(rect.leftPx, rect.bottomPx), stroke)
                drawLine(color, Offset(rect.leftPx, rect.bottomPx), Offset(rect.leftPx + cornerLen, rect.bottomPx), stroke)
                // Bottom-right L
                drawLine(color, Offset(rect.rightPx - cornerLen, rect.bottomPx), Offset(rect.rightPx, rect.bottomPx), stroke)
                drawLine(color, Offset(rect.rightPx, rect.bottomPx - cornerLen), Offset(rect.rightPx, rect.bottomPx), stroke)
            }
        }

        candidates.forEach { candidate ->
            val rect = ViewfinderHelpers.mapNormalizedBoxToViewport(
                candidate.box,
                viewportW,
                viewportH
            )
            val isSelected = selectedId == candidate.id
            val alpha = when {
                selectedId == null -> 1.0f
                isSelected -> 1.0f
                else -> 0.20f
            }
            val widthDp = with(density) { rect.widthPx.toDp() }
            val heightDp = with(density) { rect.heightPx.toDp() }

            Box(
                modifier = Modifier
                    .offset { IntOffset(rect.leftPx.roundToInt(), rect.topPx.roundToInt()) }
                    .size(width = widthDp, height = heightDp)
                    .graphicsLayer { this.alpha = alpha }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(candidate)
                    }
            ) {
                SmokedGlassPill(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                    shape = RoundedCornerShape(6.dp),
                    borderColor = if (isSelected) FramedColors.LeicaAmber else FramedColors.GlassBorder
                ) {
                    Text(
                        text = "${candidate.focalMm}mm · ${ViewfinderHelpers.shortCategoryTag(candidate.category)}",
                        style = FramedTypography.TabularMicro,
                        color = if (isSelected) FramedColors.LeicaAmber else FramedColors.BoneWhite,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

/**
 * 120 Hz 3D Tactical Reticle rendered strictly inside Canvas + graphicsLayer.
 * Never triggers composable recomposition during 120 Hz sensor updates.
 */
@Composable
fun TacticalReticle3DCanvas(
    guidanceProvider: () -> GuidanceState,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
    ) {
        val state = guidanceProvider()
        if (!state.active) return@Canvas

        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f

        val activeColor = lerp(
            FramedColors.LeicaAmber,
            FramedColors.LockEmerald,
            state.alignmentProgress.coerceIn(0f, 1f)
        )
        val isLocked = state.lockState == LockState.LOCKED

        // 1. Center stationary optical gate ring + crosshairs
        val gateRadius = 28.dp.toPx()
        drawCircle(
            color = activeColor.copy(alpha = if (isLocked) 0.95f else 0.40f),
            radius = gateRadius,
            center = Offset(cx, cy),
            style = Stroke(width = if (isLocked) 2.2.dp.toPx() else 1.2.dp.toPx())
        )

        // Lock hold arc (350 ms progress)
        if (state.lockState == LockState.STABILIZING || isLocked) {
            val sweep = if (isLocked) 360f else (state.lockHoldMs / 350f).coerceIn(0f, 1f) * 360f
            drawArc(
                color = FramedColors.LockEmerald,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(cx - gateRadius - 5.dp.toPx(), cy - gateRadius - 5.dp.toPx()),
                size = Size((gateRadius + 5.dp.toPx()) * 2f, (gateRadius + 5.dp.toPx()) * 2f),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Horizon roll indicator inside center gate
        val rollBarHalf = 14.dp.toPx()
        rotate(degrees = -state.rollDeg, pivot = Offset(cx, cy)) {
            drawLine(
                color = if (abs(state.rollDeg) < 2.0f) FramedColors.LockEmerald else FramedColors.BoneWhite.copy(alpha = 0.7f),
                start = Offset(cx - rollBarHalf, cy),
                end = Offset(cx + rollBarHalf, cy),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // 2. Live 3D anchored target or offscreen directional arrow
        if (state.isOnScreen) {
            val tx = (state.projectedXNorm * w).coerceIn(16f, w - 16f)
            val ty = (state.projectedYNorm * h).coerceIn(16f, h - 16f)
            val targetHalf = 18.dp.toPx()
            val bracket = 8.dp.toPx()
            val stroke = 2.dp.toPx()

            // Guide line from center gate to moving 3D target when separated
            val dist = kotlin.math.hypot((tx - cx).toDouble(), (ty - cy).toDouble()).toFloat()
            if (dist > gateRadius + 6f) {
                drawLine(
                    color = activeColor.copy(alpha = 0.35f),
                    start = Offset(cx, cy),
                    end = Offset(tx, ty),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Target L-brackets
            drawLine(activeColor, Offset(tx - targetHalf, ty - targetHalf), Offset(tx - targetHalf + bracket, ty - targetHalf), stroke)
            drawLine(activeColor, Offset(tx - targetHalf, ty - targetHalf), Offset(tx - targetHalf, ty - targetHalf + bracket), stroke)

            drawLine(activeColor, Offset(tx + targetHalf - bracket, ty - targetHalf), Offset(tx + targetHalf, ty - targetHalf), stroke)
            drawLine(activeColor, Offset(tx + targetHalf, ty - targetHalf), Offset(tx + targetHalf, ty - targetHalf + bracket), stroke)

            drawLine(activeColor, Offset(tx - targetHalf, ty + targetHalf - bracket), Offset(tx - targetHalf, ty + targetHalf), stroke)
            drawLine(activeColor, Offset(tx - targetHalf, ty + targetHalf), Offset(tx - targetHalf + bracket, ty + targetHalf), stroke)

            drawLine(activeColor, Offset(tx + targetHalf - bracket, ty + targetHalf), Offset(tx + targetHalf, ty + targetHalf), stroke)
            drawLine(activeColor, Offset(tx + targetHalf, ty + targetHalf - bracket), Offset(tx + targetHalf, ty + targetHalf), stroke)

            drawCircle(
                color = activeColor,
                radius = 2.5.dp.toPx(),
                center = Offset(tx, ty)
            )
        } else if (state.offscreenArrow.visible) {
            val ax = state.offscreenArrow.edgeXNorm * w
            val ay = state.offscreenArrow.edgeYNorm * h
            val angleDeg = (state.offscreenArrow.angleRad * 180.0 / PI).toFloat()
            val arrowLen = 14.dp.toPx()

            rotate(degrees = angleDeg, pivot = Offset(ax, ay)) {
                val path = Path().apply {
                    moveTo(ax + arrowLen, ay)
                    lineTo(ax - arrowLen * 0.6f, ay - arrowLen * 0.7f)
                    lineTo(ax - arrowLen * 0.25f, ay)
                    lineTo(ax - arrowLen * 0.6f, ay + arrowLen * 0.7f)
                    close()
                }
                drawPath(path = path, color = FramedColors.LeicaAmber)
            }
        }
    }
}

/**
 * Tap-to-focus square and vertical EV compensation bar.
 */
@Composable
fun FocusEvIndicatorOverlay(
    focusPointNorm: Offset?,
    evValue: Float,
    modifier: Modifier = Modifier
) {
    if (focusPointNorm == null) return
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val w = with(density) { maxWidth.toPx() }
        val h = with(density) { maxHeight.toPx() }
        val fx = (focusPointNorm.x * w).roundToInt()
        val fy = (focusPointNorm.y * h).roundToInt()
        val boxSizePx = with(density) { 62.dp.toPx() }.roundToInt()

        Box(
            modifier = Modifier
                .offset { IntOffset(fx - boxSizePx / 2, fy - boxSizePx / 2) }
                .size(62.dp)
                .border(1.4.dp, FramedColors.LeicaAmber, RoundedCornerShape(4.dp))
        )

        // Vertical EV bar next to focus reticle
        val evNorm = ((evValue + 2.0f) / 4.0f).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .offset {
                    val barX = if (fx + boxSizePx < w - 40f) fx + boxSizePx / 2 + 12 else fx - boxSizePx / 2 - 28
                    IntOffset(barX, fy - boxSizePx / 2)
                }
                .size(width = 18.dp, height = 62.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                drawLine(
                    color = FramedColors.LeicaAmber.copy(alpha = 0.45f),
                    start = Offset(cx, 4.dp.toPx()),
                    end = Offset(cx, size.height - 4.dp.toPx()),
                    strokeWidth = 1.4.dp.toPx()
                )
                val sunY = (1f - evNorm) * (size.height - 12.dp.toPx()) + 6.dp.toPx()
                drawCircle(
                    color = FramedColors.LeicaAmber,
                    radius = 4.5.dp.toPx(),
                    center = Offset(cx, sunY)
                )
            }
        }

        SmokedGlassPill(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 92.dp),
            borderColor = FramedColors.LeicaAmber.copy(alpha = 0.4f)
        ) {
            Text(
                text = String.format(java.util.Locale.US, "EV %+.1f", evValue),
                style = FramedTypography.TabularMicro,
                color = FramedColors.LeicaAmber,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}
