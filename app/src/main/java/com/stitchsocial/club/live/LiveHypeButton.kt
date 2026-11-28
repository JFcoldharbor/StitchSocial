package com.stitchsocial.club.live

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stitchsocial.club.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The live Hype button. Mirrors iOS `LiveHypeButton` (LiveHypeViews.swift).
 *
 * A charge of 30 taps drains as you tap and tops up once you pause. Run it dry
 * and it locks for 4 s while the ring refills, with a countdown in the middle,
 * so people see when they can hype again instead of tapping a dead button.
 * Flames are the feed's FloatingIconManager: one per tap, an explosion on
 * every 10th tap in a combo (with a ×N pop).
 */
private object HypeCharge {
    const val CAPACITY = 30.0
    const val REGEN_PER_SECOND = 6.0
    const val IDLE_BEFORE_REGEN_MS = 600L
    const val LOCK_MS = 4_000L
}

private class ChargeState {
    var stored = HypeCharge.CAPACITY
    var lastTapMs = 0L
    var lockedUntilMs: Long? = null

    fun isLocked(now: Long) = lockedUntilMs?.let { now < it } ?: false

    fun level(now: Long): Double {
        lockedUntilMs?.let { until ->
            return if (now < until) HypeCharge.CAPACITY * (1 - (until - now).toDouble() / HypeCharge.LOCK_MS)
            else HypeCharge.CAPACITY
        }
        val idle = (now - lastTapMs - HypeCharge.IDLE_BEFORE_REGEN_MS) / 1000.0
        if (idle <= 0) return stored
        return min(HypeCharge.CAPACITY, stored + idle * HypeCharge.REGEN_PER_SECOND)
    }

    fun secondsLeft(now: Long): Int {
        val until = lockedUntilMs ?: return 0
        return if (now < until) ceil((until - now) / 1000.0).toInt() else 0
    }

    fun isFull(now: Long) = level(now) >= HypeCharge.CAPACITY - 0.001

    /** Spend one tap; false (nothing spent) while locked. */
    fun spend(now: Long): Boolean {
        if (isLocked(now)) return false
        if (lockedUntilMs != null) lockedUntilMs = null
        stored = level(now) - 1
        lastTapMs = now
        if (stored < 1) {
            stored = 0.0
            lockedUntilMs = now + HypeCharge.LOCK_MS
        }
        return true
    }
}

@Composable
fun LiveHypeButton(
    onHype: () -> Unit,
    iconManager: com.stitchsocial.club.viewmodels.FloatingIconManager,
    userTier: com.stitchsocial.club.foundation.UserTier,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val charge = remember { ChargeState() }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var tick by remember { mutableIntStateOf(0) }   // bumps on tap so the ticker restarts
    var buttonPosition by remember { mutableStateOf(Offset.Zero) }
    var combo by remember { mutableIntStateOf(0) }
    var lastComboMs by remember { mutableLongStateOf(0L) }
    var comboPop by remember { mutableStateOf<Int?>(null) }
    var pressed by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }

    // Tick only while the ring is moving.
    LaunchedEffect(tick) {
        while (true) {
            now = System.currentTimeMillis()
            if (charge.isFull(now)) break
            delay(33)
        }
    }

    val locked = charge.isLocked(now)
    val fraction = (charge.level(now) / HypeCharge.CAPACITY).toFloat().coerceIn(0f, 1f)
    val ringColor = when {
        locked -> Color.White.copy(alpha = 0.7f)
        fraction > 0.5f -> Color(0xFFFF8C42)
        fraction > 0.2f -> Color(0xFFFFD60A)
        else -> Color(0xFFFF3B30)
    }
    val pressScale by animateFloatAsState(
        if (pressed) 0.88f else 1f,
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessHigh),
        label = "hypePress",
    )

    fun tap() {
        val t = System.currentTimeMillis()
        if (!charge.spend(t)) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                repeat(2) {
                    shake.animateTo(6f, tween(40)); shake.animateTo(-6f, tween(40))
                }
                shake.animateTo(0f, tween(40))
            }
            return
        }
        onHype()
        now = t
        tick++

        combo = if (t - lastComboMs < 1_500) combo + 1 else 1
        lastComboMs = t
        val burst = combo % 10 == 0
        // The feed's own flames (FloatingIconManager), same as ProgressiveHypeButton3D.
        if (burst) iconManager.spawnHypeExplosion(buttonPosition, userTier)
        else iconManager.spawnHypeIcon(from = buttonPosition, userTier = userTier)

        haptics.performHapticFeedback(
            if (burst) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
        )
        if (burst) {
            val shown = combo
            comboPop = shown
            scope.launch { delay(900); if (comboPop == shown) comboPop = null }
        }
        if (charge.isLocked(t)) combo = 0

        pressed = true
        scope.launch { delay(80); pressed = false }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(55.dp)
                .onGloballyPositioned { c ->
                    val p = c.positionInRoot()
                    buttonPosition = Offset(p.x + c.size.width / 2f, p.y)
                }
                .offset { IntOffset((shake.value * density).roundToInt(), 0) }
                .scale(pressScale)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { tap() },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (locked) Brush.linearGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.12f)))
                        else Brush.linearGradient(listOf(Color(0xFFFF6B1A).copy(alpha = 0.75f), Color.Red.copy(alpha = 0.55f)))
                    )
            )

            Canvas(Modifier.size(55.dp)) {
                val w = 3.5.dp.toPx()
                val inset = w / 2
                val arcSize = Size(size.width - w, size.height - w)
                drawArc(Color.White.copy(alpha = 0.15f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
                drawArc(ringColor, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
            }

            if (locked) {
                Text(
                    "${charge.secondsLeft(now)}",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                )
            } else {
                Image(
                    painter = painterResource(R.drawable.ic_notif_hype),
                    contentDescription = "Hype",
                    modifier = Modifier.size(26.dp),
                )
            }

            if (combo > 1 && !locked) {
                Box(
                    modifier = Modifier
                        .offset(x = 18.dp, y = (-18).dp)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFFFF8C42))
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$combo", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black)
                }
            }

            comboPop?.let { pop ->
                Text(
                    "×$pop",
                    color = Color(0xFFFFD60A),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.offset(x = (-44).dp, y = (-26).dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (locked) "Recharging" else "Hype",
            color = Color.White.copy(alpha = if (locked) 0.45f else 0.6f),
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
