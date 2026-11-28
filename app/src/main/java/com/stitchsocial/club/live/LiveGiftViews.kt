package com.stitchsocial.club.live

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stitchsocial.club.services.HypeCoinCoordinator
import com.stitchsocial.club.R
import com.stitchsocial.club.services.HypeCoinService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ─────────────────────────────────────────────────────────────────────────────
// Everything you see of a live gift: the tray, the on-stream alert for each
// tier, Top Gifters, the pinned Legend, supporter badges, the crowned and
// glowing names in chat, and the host's thank-you chip. Mirrors iOS
// LiveGiftViews.swift.
// ─────────────────────────────────────────────────────────────────────────────

private val Gold = Color(0xFFFFC83D)
private val GoldText = Color(0xFFFFD978)
private val GoldPale = Color(0xFFFFE8A8)
private val Magenta = Color(0xFFE91E63)
private val Pink = Color(0xFFF74198)
private val TrayBg = Color(0xFF14141F)
private val BadgeInk = Color(0xFF0D0D14)
private val SendGradient = Brush.horizontalGradient(listOf(Magenta, Pink))

@Composable
private fun reducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

private fun fmt(n: Int): String = "%,d".format(n)

// MARK: - Small pieces

@Composable
fun GiftArt(gift: LiveGift?, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val res = gift?.artRes
    if (res != null) {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            modifier = modifier.size(size),
        )
    } else {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(gift?.boostType?.emoji ?: "🎁", fontSize = (size.value * 0.62f).sp)
        }
    }
}

@Composable
fun HypeCoinGlyph(size: Dp) {
    Image(
        painter = painterResource(R.drawable.ic_notif_hype_coin),
        contentDescription = null,
        modifier = Modifier.size(size),
    )
}

@Composable
fun SupporterBadge(level: SupporterLevel, small: Boolean = true) {
    Text(
        level.label,
        fontSize = if (small) 8.sp else 10.sp,
        fontWeight = FontWeight.ExtraBold,
        color = BadgeInk,
        maxLines = 1,
        modifier = Modifier
            .semantics { contentDescription = "${level.raw} supporter" }
            .background(level.fill, RoundedCornerShape(5.dp))
            .padding(horizontal = if (small) 5.dp else 7.dp, vertical = 1.5.dp),
    )
}

@Composable
fun CrownGlyph(size: Dp = 11.dp) {
    Canvas(Modifier.size(size).semantics { contentDescription = "Top gifter" }) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(0f, h * 0.28f)
            lineTo(w * 0.28f, h * 0.55f)
            lineTo(w * 0.5f, h * 0.08f)
            lineTo(w * 0.72f, h * 0.55f)
            lineTo(w, h * 0.28f)
            lineTo(w * 0.87f, h * 0.88f)
            lineTo(w * 0.13f, h * 0.88f)
            close()
        }
        drawPath(p, Gold)
    }
}

/**
 * A chat author's name with this stream's status: crown for #1 gifter, glow
 * after a Moment, supporter level after.
 */
@Composable
fun LiveChatName(
    userID: String,
    username: String,
    isCreator: Boolean,
    supporter: SupporterLevel?,
    room: LiveGiftRoomState,
) {
    val crowned = !isCreator && room.crownedUserID == userID
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (crowned) CrownGlyph()
        if (isCreator) Text("👑", fontSize = 9.sp)
        if (!isCreator && room.isGlowing(userID)) {
            GlowingName("@$username")
        } else {
            Text(
                "@$username",
                fontSize = 11.sp,
                fontWeight = if (isCreator) FontWeight.Black else FontWeight.Bold,
                color = when {
                    isCreator -> Color.Cyan
                    crowned -> GoldText
                    else -> Color.White
                },
                maxLines = 1,
            )
        }
        if (supporter != null && !isCreator) SupporterBadge(supporter)
    }
}

@Composable
private fun GlowingName(text: String) {
    val reduce = reducedMotion()
    val phase = if (reduce) 0f else {
        val t = rememberInfiniteTransition(label = "glow")
        t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
            label = "glowPhase",
        ).value
    }
    val glow = lerp(Color(0xFFFF4F9A), Color.Cyan, phase)
    Text(
        text,
        maxLines = 1,
        style = TextStyle(
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            color = Color(0xFFFFE0F0),
            shadow = Shadow(color = glow.copy(alpha = 0.9f), offset = Offset.Zero, blurRadius = 12f),
        ),
    )
}

/**
 * One stream chat line, host and viewer alike. Gift lines show the art and
 * the run's ×N; the host's thank-yous are highlighted; everyone else's name
 * carries their crown / glow / supporter level.
 */
@Composable
fun LiveChatRow(
    msg: StreamChatMessage,
    room: LiveGiftRoomState,
    creatorID: String,
    onUser: ((String) -> Unit)? = null,
) {
    // System lines ("joined", hype bursts) have no person behind them.
    val tappable = onUser != null && !msg.isSystem && msg.authorID.isNotBlank() && msg.authorID != "system"
    Box(if (tappable) Modifier.clickable { onUser?.invoke(msg.authorID) } else Modifier) {
        LiveChatRowBody(msg, room, creatorID)
    }
}

@Composable
private fun LiveChatRowBody(msg: StreamChatMessage, room: LiveGiftRoomState, creatorID: String) {
    val levels by SupporterService.shared.levels.collectAsState()
    val level = msg.supporter ?: levels[creatorID]?.get(msg.authorID)
    val gift = msg.liveGift

    when {
        msg.isGift && gift != null -> {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Gold.copy(alpha = 0.15f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GiftArt(gift, size = 22.dp)
                LiveChatName(msg.authorID, msg.authorUsername, false, level, room)
                Text(
                    if (msg.combo > 1) "sent ${gift.name} ×${msg.combo}" else "sent ${gift.name}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = GoldText,
                )
            }
        }
        // Older announcements (boost lines, free hype bursts) carry their
        // whole sentence in the body.
        msg.isGift || msg.isFreeHype -> {
            val tint = if (msg.isGift) Color(0xFFFFC107) else Color(0xFFFF8A3D)
            Text(
                text = msg.body,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = tint,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(tint.copy(alpha = 0.15f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        msg.isThanks -> {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Pink.copy(alpha = 0.2f))
                    .border(1.dp, Pink.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("HOST", fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color.Cyan)
                Text(msg.body, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFFE0F0))
            }
        }
        else -> {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.5f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiveChatName(msg.authorID, msg.authorUsername, msg.isCreator, level, room)
                Text(
                    msg.body,
                    fontSize = 11.sp,
                    color = if (msg.isSystem) Color.White.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.8f),
                )
            }
        }
    }
}

/** Room goal goal_500 — sits next to the LIVE pill on both host and viewer screens. */
@Composable
fun HotPill(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFF8C42), Magenta)))
            .semantics { contentDescription = "Hot stream" }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        androidx.compose.material3.Icon(
            imageVector = Icons.Filled.LocalFireDepartment,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(12.dp),
        )
        Text("HOT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
    }
}

// MARK: - Top Gifters + pinned Legend

@Composable
fun TopGiftersStrip(gifters: List<LiveTopGifter>, modifier: Modifier = Modifier, onUser: ((String) -> Unit)? = null) {
    if (gifters.isEmpty()) return
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .semantics { contentDescription = "Top gifters: " + gifters.joinToString(", ") { it.username } },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        gifters.forEachIndexed { i, g ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (i == 0) Gold.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.45f))
                    .then(if (onUser != null) Modifier.clickable { onUser(g.userID) } else Modifier)
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (i == 0) {
                    CrownGlyph(10.dp)
                } else {
                    Text(
                        "${i + 1}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = if (i == 1) Color(0xFFCCCCCC) else Color(0xFFCD8B4E),
                    )
                }
                Text(
                    g.username,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 110.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    HypeCoinGlyph(9.dp)
                    Text(shortCount(g.coins), fontSize = 9.sp, fontWeight = FontWeight.Black, color = GoldText)
                }
            }
        }
    }
}

fun shortCount(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fK".format(n / 1_000.0)
    else -> n.toString()
}

@Composable
fun PinnedLegendBar(legend: LivePinnedLegend, modifier: Modifier = Modifier, onUser: ((String) -> Unit)? = null) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Gold.copy(alpha = 0.18f))
            .border(1.dp, Gold.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .then(if (onUser != null) Modifier.clickable { onUser(legend.senderID) } else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GiftArt(LiveGift.find(legend.giftID), size = 22.dp)
        Text(
            "@${legend.senderUsername} · Legend of this stream",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = GoldPale,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The pinned Legend, then Top Gifters — top of both the viewer and host screens. */
@Composable
fun GiftStatusHeader(room: LiveGiftRoomState, modifier: Modifier = Modifier, onUser: ((String) -> Unit)? = null) {
    if (room.pinnedLegend == null && room.topGifters.isEmpty()) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        room.pinnedLegend?.let { PinnedLegendBar(it, onUser = onUser) }
        TopGiftersStrip(room.topGifters, onUser = onUser)
    }
}

// MARK: - Tap a person → their profile

/**
 * Full-screen profile for whoever was tapped (a leaderboard row, a supporter,
 * a chat name, a Top Gifter…). A dialog, so it opens over anything —
 * including a live, which keeps playing underneath.
 */
@Composable
fun ProfileOverlay(userID: String?, onDismiss: () -> Unit) {
    if (userID.isNullOrBlank() || userID == "system") return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        com.stitchsocial.club.views.ProfileView(
            userID = userID,
            viewingUserID = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid,
            onDismiss = onDismiss,
        )
    }
}

// MARK: - Keep the screen on during a live

/**
 * Stops the phone sleeping while a live is on screen. Nobody touches the
 * screen while they watch, so without this the display times out and the
 * viewer drops out (and the host's camera stops).
 */
@Composable
fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

// MARK: - Auto-hide for the top overlays

/**
 * The top bar and gift strip fade 5 s after the last tap so they stop covering
 * the stream (a gaming facecam sits up there). Tap the video to bring them back.
 */
class TopAutoHide {
    var visible by mutableStateOf(true)
        private set
    internal var tick by mutableIntStateOf(0)
    fun show() { visible = true; tick++ }
    internal fun hide() { visible = false }
}

@Composable
fun rememberTopAutoHide(): TopAutoHide {
    val state = remember { TopAutoHide() }
    LaunchedEffect(state.tick) {
        delay(5_000)
        state.hide()
    }
    return state
}

/** Fades with [state]. */
@Composable
fun TopAutoHideBox(state: TopAutoHide, content: @Composable ColumnScope.() -> Unit) {
    val a by animateFloatAsState(if (state.visible) 1f else 0f, tween(600), label = "topAutoHide")
    Column(Modifier.fillMaxWidth().alpha(a), content = content)
}

/** Full-screen tap catcher that brings the top overlays back. Put it under the overlays. */
@Composable
fun TopAutoHideTapLayer(state: TopAutoHide) {
    Box(Modifier.fillMaxSize().pointerInput(state) { detectTapGestures { state.show() } })
}

// MARK: - On-stream alerts

/**
 * Watches the room's last gift and plays it at its tier's size. Pops slide in
 * on the left (a continuing combo updates the same banner); Moments play in
 * the middle; Takeovers and Legends fill the screen. Big ones queue so two
 * never play at once. Taps and boosts show only as their chat line / the old
 * hype alert. The gift already on the stream when you joined is not replayed.
 */
@Composable
fun GiftAlertOverlay(room: LiveGiftRoomState, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val seen = remember { mutableSetOf<String>() }
    var primed by remember { mutableStateOf(false) }
    var bannerEvent by remember { mutableStateOf<LiveGiftEvent?>(null) }
    var bannerVisible by remember { mutableStateOf(false) }
    var bannerTick by remember { mutableIntStateOf(0) }
    var stage by remember { mutableStateOf<LiveGiftEvent?>(null) }
    val queue = remember { Channel<LiveGiftEvent>(Channel.UNLIMITED) }

    // Plays one big gift at a time; the channel is the queue.
    LaunchedEffect(Unit) {
        for (g in queue) {
            stage = g
            if (g.tier == LiveGiftTier.TAKEOVERS || g.tier == LiveGiftTier.LEGENDS) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            delay(
                when (g.tier) {
                    LiveGiftTier.MOMENTS -> 4_000L
                    LiveGiftTier.TAKEOVERS -> 6_000L
                    else -> 10_000L
                }
            )
            stage = null
            delay(350)
        }
    }

    LaunchedEffect(room.loaded, room.lastGift?.id) {
        // Empty state between streams: prime again on the next real snapshot.
        if (!room.loaded) { primed = false; return@LaunchedEffect }
        val g = room.lastGift
        if (!primed) {
            primed = true
            g?.let { seen.add(it.id) }
            return@LaunchedEffect
        }
        if (g == null || !seen.add(g.id)) return@LaunchedEffect
        when (g.tier) {
            LiveGiftTier.TAPS, LiveGiftTier.BOOSTS -> Unit
            LiveGiftTier.POPS -> {
                bannerEvent = g
                bannerVisible = true
                bannerTick++
            }
            else -> queue.trySend(g)
        }
    }

    LaunchedEffect(bannerTick) {
        if (bannerTick == 0) return@LaunchedEffect
        delay(3_200)
        bannerVisible = false
    }

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = bannerVisible,
            enter = slideInHorizontally(initialOffsetX = { -it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp).offset(y = 40.dp),
        ) {
            bannerEvent?.let { PopBanner(it) }
        }

        AnimatedVisibility(visible = stage != null, enter = fadeIn(tween(250)), exit = fadeOut(tween(300))) {
            var last by remember { mutableStateOf<LiveGiftEvent?>(null) }
            stage?.let { last = it }
            last?.let { s ->
                key(s.id) {
                    if (s.tier == LiveGiftTier.MOMENTS) MomentStage(s) else TakeoverStage(s)
                }
            }
        }
    }
}

@Composable
private fun PopBanner(event: LiveGiftEvent) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.32f), Color(0xFFFF8C42).copy(alpha = 0.1f))))
            .border(1.dp, Gold.copy(alpha = 0.45f), CircleShape)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color.Cyan, Color(0xFF9D5BFF)))),
            contentAlignment = Alignment.Center,
        ) {
            Text(event.senderUsername.take(1).uppercase(), fontSize = 15.sp, fontWeight = FontWeight.Black, color = Color.White)
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("@${event.senderUsername}", fontSize = 12.sp, fontWeight = FontWeight.Black, color = Color.White, maxLines = 1)
            Text("sent ${event.name}", fontSize = 11.sp, color = Color(0xFFFFE6A8), maxLines = 1)
        }
        GiftArt(event.gift, size = 40.dp)
        if (event.combo > 1) {
            AnimatedContent(
                targetState = event.combo,
                transitionSpec = { (scaleIn(initialScale = 1.6f) + fadeIn()) togetherWith fadeOut() },
                label = "combo",
            ) { c ->
                Text("×$c", fontSize = 22.sp, fontWeight = FontWeight.Black, color = Gold)
            }
        }
    }
}

@Composable
private fun MomentStage(event: LiveGiftEvent) {
    val reduce = reducedMotion()
    val pop = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduce) pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow))
    }
    val ring = if (reduce) 0f else rememberInfiniteTransition(label = "rings").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "ring",
    ).value

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(240.dp)) {
            if (!reduce) {
                Canvas(Modifier.fillMaxSize()) {
                    listOf(0f to Pink.copy(alpha = 0.7f), 0.33f to Color.Cyan.copy(alpha = 0.6f)).forEach { (lag, c) ->
                        val p = (ring + lag) % 1f
                        val r = this.size.minDimension / 2f * (0.4f + 1.3f * p)
                        drawCircle(c.copy(alpha = c.alpha * (1f - p)), radius = r, style = Stroke(width = 3.dp.toPx()))
                    }
                }
            }
            GiftArt(
                event.gift,
                size = 190.dp,
                modifier = Modifier
                    .scale(0.3f + 0.7f * pop.value)
                    .rotate(-12f * (1f - pop.value)),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(event.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("@${event.senderUsername} sent ${fmt(event.coins)} coins", fontSize = 13.sp, color = Color(0xFFFFD4E6))
    }
}

@Composable
private fun TakeoverStage(event: LiveGiftEvent) {
    val reduce = reducedMotion()
    val isLegend = event.tier == LiveGiftTier.LEGENDS
    val transition = rememberInfiniteTransition(label = "takeover")
    val spin = if (reduce) 0f else transition.animateFloat(
        0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "spin",
    ).value
    val float = if (reduce) 0f else transition.animateFloat(
        -8f, 8f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "float",
    ).value
    val raysBrush = remember {
        Brush.sweepGradient(
            *(0 until 24).map { i -> (i / 24f) to (if (i % 2 == 0) Gold.copy(alpha = 0.14f) else Color.Transparent) }
                .toTypedArray()
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf((if (isLegend) Gold else Pink).copy(alpha = 0.38f), Color.Transparent), radius = 900f)
            )
        )
        if (isLegend) {
            Box(Modifier.size(620.dp).rotate(spin).clip(CircleShape).background(raysBrush))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GiftArt(event.gift, size = 230.dp, modifier = Modifier.offset(y = float.dp))
            Text(
                if (isLegend) "LEGEND" else "TAKEOVER",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = if (isLegend) GoldText else Pink,
            )
            Text(
                event.name,
                style = TextStyle(
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = Color.White,
                ).let { base ->
                    if (isLegend) base.copy(brush = Brush.horizontalGradient(listOf(Gold, Color(0xFFFFF5C2), Gold))) else base
                },
            )
            Text("@${event.senderUsername} sent ${fmt(event.coins)} coins", fontSize = 14.sp, color = Color(0xFFFFF2C9))
            if (isLegend) {
                Text(
                    "Everyone watching gets +100 XP",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.Cyan,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

// MARK: - Host thank-you

/** Shown to the host for 20 s after a Moment or bigger. One tap posts a highlighted thank-you. */
@Composable
fun HostThankChip(gift: LiveGiftEvent, onThank: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(SendGradient)
            .clickable { onThank() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GiftArt(gift.gift, size = 22.dp)
        Text(
            "Thank @${gift.senderUsername}",
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// MARK: - Gift tray

/**
 * The viewer's gift tray. Tabs per tier, a 4-column grid, the balance chip.
 * Send keeps the tray open so tapping again continues the combo; Takeovers
 * and up ask first and close the tray after sending.
 */
@Composable
fun GiftTraySheet(
    userID: String,
    communityID: String,
    streamID: String,
    onDismiss: () -> Unit,
    onOpenWallet: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val coordinator = remember { HypeCoinCoordinator.getInstance(context) }
    val coordBalance by coordinator.balance.collectAsState()
    val svcBalance by HypeCoinService.shared.balance.collectAsState()
    val balance = (coordBalance?.takeIf { it.userID == userID } ?: svcBalance?.takeIf { it.userID == userID })
        ?.availableCoins ?: 0

    LaunchedEffect(userID) {
        if (coordBalance?.userID != userID && userID.isNotEmpty()) {
            runCatching { HypeCoinService.shared.fetchBalance(userID) }
        }
    }

    var tier by remember { mutableStateOf(LiveGiftTier.POPS) }
    var selected by remember { mutableStateOf(LiveGift.find("mic_drop")) }
    var sending by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<LiveGift?>(null) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var lastCombo by remember { mutableStateOf<Pair<String, Int>?>(null) }

    BackHandler { onDismiss() }

    fun send(g: LiveGift) {
        sending = true
        haptics.performHapticFeedback(
            if (g.tier.rank >= LiveGiftTier.MOMENTS.rank) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
        )
        scope.launch {
            try {
                val r = LiveGiftService.shared.send(g, creatorID = communityID, streamID = streamID, senderID = userID)
                r.balanceAfter?.let { coordinator.applyBalanceAfter(it) }
                lastCombo = g.id to r.combo
                if (g.tier.rank >= LiveGiftTier.TAKEOVERS.rank) onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendError = e.message ?: "Couldn’t send that gift. Try again."
            } finally {
                sending = false
            }
        }
    }

    val canSend = selected?.let { !sending && balance >= it.coins } ?: false
    val noRipple = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = noRipple, indication = null) { onDismiss() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(TrayBg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding(),
        ) {
            // Grabber
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.25f))
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Send a gift", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Gold.copy(alpha = 0.12f))
                        .border(1.dp, Gold.copy(alpha = 0.35f), CircleShape)
                        .clickable(enabled = onOpenWallet != null) { onOpenWallet?.invoke() }
                        .semantics { contentDescription = "$balance HypeCoins. Get more" }
                        .padding(start = 7.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HypeCoinGlyph(18.dp)
                    Text(fmt(balance), fontSize = 13.sp, fontWeight = FontWeight.Black, color = Color.White)
                    if (onOpenWallet != null) Text("+", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Gold)
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LiveGiftTier.entries.forEach { t ->
                    val on = t == tier
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(if (on) Color.White else Color.White.copy(alpha = 0.07f))
                            .clickable {
                                tier = t
                                selected = LiveGift.inTier(t).firstOrNull()
                            }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            t.displayName,
                            fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (on) Color.Black else Color(0xFFD9D9D9),
                        )
                    }
                }
            }
            Text(
                tier.blurb,
                fontSize = 11.sp,
                color = Color(0xFFA8A8A8),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(LiveGift.inTier(tier), key = { it.id }) { g ->
                    val on = selected == g
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 112.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) Pink.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.03f))
                            .border(1.5.dp, if (on) Pink else Color.Transparent, RoundedCornerShape(14.dp))
                            .clickable { selected = g }
                            .semantics { contentDescription = "${g.name}, ${g.coins} coins" + if (on) ", selected" else "" }
                            .padding(vertical = 8.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GiftArt(g, size = 52.dp)
                        Text(
                            g.name,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            lineHeight = 13.sp,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            HypeCoinGlyph(11.dp)
                            Text(
                                fmt(g.coins),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = if (balance >= g.coins) GoldText else Color.Red.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.06f)))
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        selected?.name ?: "Pick a gift",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
                    )
                    val combo = lastCombo
                    if (combo != null && combo.first == selected?.id && combo.second > 1) {
                        Text(
                            "Combo ×${combo.second} — keep tapping Send",
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Gold,
                        )
                    } else {
                        Text(
                            selected?.tier?.blurb ?: "",
                            fontSize = 11.sp, color = Color(0xFFA8A8A8), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .height(46.dp)
                        .alpha(if (canSend) 1f else 0.45f)
                        .clip(CircleShape)
                        .background(SendGradient)
                        .clickable(enabled = canSend) {
                            val g = selected ?: return@clickable
                            if (g.tier.needsConfirm) confirm = g else send(g)
                        }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (sending) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Text("Send", fontSize = 15.sp, fontWeight = FontWeight.Black, color = Color.White)
                    HypeCoinGlyph(16.dp)
                    Text(fmt(selected?.coins ?: 0), fontSize = 15.sp, fontWeight = FontWeight.Black, color = Color.White)
                }
            }
        }
    }

    confirm?.let { g ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Send ${g.name}?") },
            text = { Text(g.tier.blurb) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    send(g)
                }) { Text("Send for ${fmt(g.coins)} HypeCoins") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
    sendError?.let { msg ->
        AlertDialog(
            onDismissRequest = { sendError = null },
            title = { Text("Gift not sent") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { sendError = null }) { Text("OK") } },
        )
    }
}
