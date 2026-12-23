package com.hark.dan.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hark.dan.Phase
import com.hark.dan.R
import com.hark.dan.ui.theme.DanColors
import com.hark.dan.ui.theme.tint

/**
 * The connect control. Its motion says what the session is doing without words:
 * a still blue rim when idle, a sweeping arc with outgoing pulses while it searches
 * and verifies, a closed emerald ring that slowly breathes once the exit is
 * verified, and a solid rose core while the kill switch holds traffic.
 */
@Composable
fun ConnectOrb(
    phase: Phase,
    actionLabel: String,
    stateLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 236.dp,
) {
    val haptics = LocalHapticFeedback.current
    val tint by animateColorAsState(phase.tint(), tween(600), label = "tint")
    val busy = phase == Phase.STARTING || phase == Phase.RECONNECTING || phase == Phase.STOPPING
    val connected = phase == Phase.CONNECTED
    val blocked = phase == Phase.BLOCKED

    val loop = rememberInfiniteTransition(label = "orb")
    val spin by loop.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "spin")
    val pulse by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing)), label = "pulse")
    val breathe by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")

    val ringFill by animateFloatAsState(if (connected || blocked) 1f else 0f, tween(900, easing = FastOutSlowInEasing), label = "ring")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "press")

    val coreTop by animateColorAsState(
        when {
            connected -> Color(0xFF10B981)
            blocked -> Color(0xFFE11D48)
            else -> Color(0xFF1B2A4A)
        }, tween(600), label = "coreTop",
    )
    val coreBottom by animateColorAsState(
        when {
            connected -> Color(0xFF047857)
            blocked -> Color(0xFF881337)
            else -> Color(0xFF0B1326)
        }, tween(600), label = "coreBottom",
    )
    val iconColor by animateColorAsState(if (connected || blocked) Color.White else tint, tween(600), label = "icon")

    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension / 2f
            val ringR = r * 0.74f

            // Halo: always present, stronger and breathing once connected.
            val haloAlpha = when {
                connected -> 0.22f + 0.14f * breathe
                busy -> 0.16f
                blocked -> 0.2f
                else -> 0.10f
            }
            drawCircle(
                Brush.radialGradient(listOf(tint.copy(alpha = haloAlpha), Color.Transparent), c, r),
                radius = r, center = c,
            )

            // Outgoing pulses while searching.
            if (busy) {
                for (k in 0..1) {
                    val t = (pulse + k * 0.5f) % 1f
                    drawCircle(
                        tint.copy(alpha = (1f - t) * 0.45f),
                        radius = ringR + (r - ringR) * t,
                        center = c,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }

            // Track.
            drawCircle(DanColors.StrokeStrong, radius = ringR, center = c, style = Stroke(width = 3.dp.toPx()))

            // Busy: a sweeping comet arc. Connected/blocked: the ring closes.
            val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            val box = androidx.compose.ui.geometry.Size(ringR * 2, ringR * 2)
            val tl = Offset(c.x - ringR, c.y - ringR)
            if (busy) {
                rotate(spin, c) {
                    drawArc(
                        Brush.sweepGradient(listOf(Color.Transparent, tint.copy(alpha = 0.2f), tint), c),
                        startAngle = 0f, sweepAngle = 300f, useCenter = false, topLeft = tl, size = box, style = stroke,
                    )
                }
            } else if (ringFill > 0f) {
                drawArc(
                    Brush.sweepGradient(listOf(tint, tint.copy(alpha = 0.55f), tint), c),
                    startAngle = -90f, sweepAngle = 360f * ringFill, useCenter = false, topLeft = tl, size = box, style = stroke,
                )
            } else {
                drawArc(
                    DanColors.brand, startAngle = -90f, sweepAngle = 360f, useCenter = false, topLeft = tl, size = box,
                    style = Stroke(width = 2.dp.toPx()), alpha = 0.55f,
                )
            }
        }

        // The pressable core.
        Box(
            Modifier
                .size(size * 0.56f)
                .scale(press)
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
                .semantics {
                    contentDescription = actionLabel
                    stateDescription = stateLabel
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Brush.linearGradient(listOf(coreTop, coreBottom), Offset.Zero, Offset(this.size.width, this.size.height)))
                // Glass highlight on the upper half.
                drawCircle(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.Transparent), 0f, this.size.height * 0.55f),
                    radius = this.size.minDimension / 2f * 0.96f,
                )
                drawCircle(Color.White.copy(alpha = 0.10f), style = Stroke(width = 1.dp.toPx()))
            }
            Icon(painterResource(R.drawable.ic_power), null, tint = iconColor, modifier = Modifier.size(size * 0.22f))
        }
    }
}
