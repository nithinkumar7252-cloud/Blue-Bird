package com.bluebird.drone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bluebird.drone.data.DroneConstants
import com.bluebird.drone.ui.theme.DroneColors
import kotlin.math.roundToInt

/**
 * Mode-2 Left Joystick: Throttle (Y, sticky/relative drag) + Yaw (X, self-centering).
 * Uses independent per-pad pointer tracking for reliable simultaneous multi-touch.
 */
@Composable
fun ThrottleYawPad(
    thr: Int,
    rud: Int,
    syncToken: Int,
    armed: Boolean,
    modifier: Modifier = Modifier,
    onChanged: (thr: Int, rud: Int) -> Unit
) {
    val latestThr by rememberUpdatedState(thr)
    val latestOnChanged by rememberUpdatedState(onChanged)
    val latestSyncToken by rememberUpdatedState(syncToken)

    val normX = ((rud - DroneConstants.CH_MIN).toFloat() /
        (DroneConstants.CH_MAX - DroneConstants.CH_MIN)).coerceIn(0f, 1f)
    val normY = (1f - (thr - DroneConstants.THR_MIN).toFloat() /
        (DroneConstants.THR_MAX - DroneConstants.THR_MIN)).coerceIn(0f, 1f)

    val pct = (((thr - DroneConstants.THR_MIN).toFloat() /
        (DroneConstants.THR_MAX - DroneConstants.THR_MIN)) * 100f)
        .roundToInt()
        .coerceIn(0, 100)

    val puckColor = if (armed) DroneColors.ArmedGreen else DroneColors.Accent

    var lastObservedSync by remember { mutableIntStateOf(syncToken) }
    var dragStartY by remember { mutableFloatStateOf(0f) }
    var dragStartThr by remember { mutableIntStateOf(thr) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "THROTTLE / YAW",
                color = DroneColors.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            Text(
                text = "THR $pct%  ·  YAW $rud",
                color = if (armed) DroneColors.ArmedGreen else DroneColors.TextPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .aspectRatio(1f, matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(22.dp))
                .background(DroneColors.Surface)
                .border(
                    width = 1.5.dp,
                    color = if (armed) DroneColors.ArmedGreen.copy(alpha = 0.55f) else DroneColors.Border,
                    shape = RoundedCornerShape(22.dp)
                )
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)

                        var currX = (down.position.x / w).coerceIn(0f, 1f)
                        var currY = (down.position.y / h).coerceIn(0f, 1f)

                        // Relative throttle drag prevents sudden jumps when touching the pad
                        dragStartY = currY
                        dragStartThr = latestThr
                        lastObservedSync = latestSyncToken

                        val initRud = (DroneConstants.CH_MIN + currX * (DroneConstants.CH_MAX - DroneConstants.CH_MIN))
                            .roundToInt()
                            .coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
                        latestOnChanged(dragStartThr, initRud)
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                // Release: center yaw, keep throttle where left
                                change.consume()
                                latestOnChanged(latestThr, DroneConstants.CH_CENTER)
                                break
                            }

                            currX = (change.position.x / w).coerceIn(0f, 1f)
                            currY = (change.position.y / h).coerceIn(0f, 1f)

                            if (lastObservedSync != latestSyncToken) {
                                dragStartY = currY
                                dragStartThr = latestThr
                                lastObservedSync = latestSyncToken
                            }

                            val nextRud = (DroneConstants.CH_MIN + currX * (DroneConstants.CH_MAX - DroneConstants.CH_MIN))
                                .roundToInt()
                                .coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
                            val nextThr = (dragStartThr + (dragStartY - currY) * (DroneConstants.THR_MAX - DroneConstants.THR_MIN))
                                .roundToInt()
                                .coerceIn(DroneConstants.THR_MIN, DroneConstants.THR_MAX)

                            latestOnChanged(nextThr, nextRud)
                            change.consume()
                        }
                    }
                }
        ) {
            JoystickCanvas(
                normX = normX,
                normY = normY,
                puckColor = puckColor,
                throttleFillFraction = (1f - normY),
                showThrottleRail = true
            )
        }
    }
}

/**
 * Mode-2 Right Joystick: Pitch (Y, self-centering) + Roll (X, self-centering).
 * Uses independent per-pad pointer tracking for reliable simultaneous multi-touch.
 */
@Composable
fun PitchRollPad(
    ail: Int,
    ele: Int,
    armed: Boolean,
    modifier: Modifier = Modifier,
    onChanged: (ail: Int, ele: Int) -> Unit
) {
    val latestOnChanged by rememberUpdatedState(onChanged)

    val normX = ((ail - DroneConstants.CH_MIN).toFloat() /
        (DroneConstants.CH_MAX - DroneConstants.CH_MIN)).coerceIn(0f, 1f)
    val normY = (1f - (ele - DroneConstants.CH_MIN).toFloat() /
        (DroneConstants.CH_MAX - DroneConstants.CH_MIN)).coerceIn(0f, 1f)

    val puckColor = if (armed) DroneColors.ArmedGreen else DroneColors.Accent

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PITCH / ROLL",
                color = DroneColors.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp
            )
            Text(
                text = "PIT $ele  ·  ROL $ail",
                color = DroneColors.TextPrimary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .aspectRatio(1f, matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(22.dp))
                .background(DroneColors.Surface)
                .border(
                    width = 1.5.dp,
                    color = if (armed) DroneColors.ArmedGreen.copy(alpha = 0.55f) else DroneColors.Border,
                    shape = RoundedCornerShape(22.dp)
                )
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)

                        fun emit(pos: Offset) {
                            val x = (pos.x / w).coerceIn(0f, 1f)
                            val y = (pos.y / h).coerceIn(0f, 1f)
                            val nextAil = (DroneConstants.CH_MIN + x * (DroneConstants.CH_MAX - DroneConstants.CH_MIN))
                                .roundToInt()
                                .coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
                            val nextEle = (DroneConstants.CH_MAX - y * (DroneConstants.CH_MAX - DroneConstants.CH_MIN))
                                .roundToInt()
                                .coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
                            latestOnChanged(nextAil, nextEle)
                        }

                        emit(down.position)
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                // Release: spring both axes back to center
                                change.consume()
                                latestOnChanged(DroneConstants.CH_CENTER, DroneConstants.CH_CENTER)
                                break
                            }
                            emit(change.position)
                            change.consume()
                        }
                    }
                }
        ) {
            JoystickCanvas(
                normX = normX,
                normY = normY,
                puckColor = puckColor,
                throttleFillFraction = 0f,
                showThrottleRail = false
            )
        }
    }
}

@Composable
private fun JoystickCanvas(
    normX: Float,
    normY: Float,
    puckColor: Color,
    throttleFillFraction: Float,
    showThrottleRail: Boolean
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val pad = 26.dp.toPx()
        val centerX = w / 2f
        val centerY = h / 2f
        val radius = (minOf(w, h) / 2f) - pad

        // Optional vertical throttle bar along the left inside edge
        if (showThrottleRail) {
            val railW = 6.dp.toPx()
            val railX = 12.dp.toPx()
            val railTop = pad
            val railHeight = (h - 2f * pad).coerceAtLeast(1f)
            drawRoundRect(
                color = DroneColors.Border.copy(alpha = 0.7f),
                topLeft = Offset(railX, railTop),
                size = Size(railW, railHeight),
                cornerRadius = CornerRadius(railW / 2f, railW / 2f)
            )
            val fillH = railHeight * throttleFillFraction.coerceIn(0f, 1f)
            if (fillH > 0f) {
                drawRoundRect(
                    color = puckColor,
                    topLeft = Offset(railX, railTop + (railHeight - fillH)),
                    size = Size(railW, fillH),
                    cornerRadius = CornerRadius(railW / 2f, railW / 2f)
                )
            }
        }

        // Crosshair axes
        val axisColor = DroneColors.Border.copy(alpha = 0.85f)
        drawLine(axisColor, Offset(pad, centerY), Offset(w - pad, centerY), strokeWidth = 1.5.dp.toPx())
        drawLine(axisColor, Offset(centerX, pad), Offset(centerX, h - pad), strokeWidth = 1.5.dp.toPx())

        // Concentric guide rings
        drawCircle(
            color = DroneColors.Border.copy(alpha = 0.65f),
            radius = radius,
            center = Offset(centerX, centerY),
            style = Stroke(width = 1.5.dp.toPx())
        )
        drawCircle(
            color = DroneColors.Border.copy(alpha = 0.35f),
            radius = radius * 0.55f,
            center = Offset(centerX, centerY),
            style = Stroke(width = 1.dp.toPx())
        )

        // Active puck position inside pad bounds
        val usableW = (w - 2f * pad).coerceAtLeast(1f)
        val usableH = (h - 2f * pad).coerceAtLeast(1f)
        val puckX = pad + normX * usableW
        val puckY = pad + normY * usableH
        val puckCenter = Offset(puckX, puckY)

        // Tether line from center to puck
        drawLine(
            color = puckColor.copy(alpha = 0.38f),
            start = Offset(centerX, centerY),
            end = puckCenter,
            strokeWidth = 3.dp.toPx()
        )

        // Soft glow halo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(puckColor.copy(alpha = 0.40f), Color.Transparent),
                center = puckCenter,
                radius = 38.dp.toPx()
            ),
            radius = 38.dp.toPx(),
            center = puckCenter
        )

        // Outer thumb ring
        drawCircle(
            color = puckColor,
            radius = 22.dp.toPx(),
            center = puckCenter
        )
        // Inner core
        drawCircle(
            color = DroneColors.Background.copy(alpha = 0.85f),
            radius = 9.dp.toPx(),
            center = puckCenter
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.9f),
            radius = 4.dp.toPx(),
            center = puckCenter
        )
    }
}
