/*
 * StitchPicksGames.kt
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * Stitch Picks → Games on Discover: gaming lives on right now (a tap joins),
 * then gaming videos (a tap plays). Both come from picks_games (server
 * picksGames.js): a live counts when it's still beating and names a game;
 * videos are originals the classifier filed under "gaming".
 */

package com.stitchsocial.club.landing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

data class GamingLive(
    val streamID: String, val creatorID: String, val username: String,
    val profileImageURL: String, val title: String, val game: String, val viewers: Int,
    val categoryID: String? = null,
)

data class GamingVideo(
    val videoID: String, val thumbnailURL: String, val title: String,
    val username: String, val hypeCount: Int,
    val categoryIDs: List<String> = emptyList(),
)

/** A game with its own page (server GAME_CATEGORIES): NBA 2K, GTA 6, Call of Duty, Fortnite. */
data class GameCategory(
    val id: String, val name: String, val accent: Color, val imageURL: String?,
    val liveCount: Int, val videoCount: Int,
) {
    val countLine: String
        get() = listOfNotNull(
            liveCount.takeIf { it > 0 }?.let { "$it live" },
            videoCount.takeIf { it > 0 }?.let { if (it == 1) "1 clip" else "$it clips" },
        ).joinToString(" · ").ifEmpty { "Be the first" }
}

data class GamesShelf(
    val live: List<GamingLive>,
    val videos: List<GamingVideo>,
    val categories: List<GameCategory> = emptyList(),
) {
    /** The hub card's line: "2 live now · 10 videos". */
    val summary: String
        get() = listOfNotNull(
            live.size.takeIf { it > 0 }?.let { "$it live now" },
            videos.size.takeIf { it > 0 }?.let { if (it == 1) "1 video" else "$it videos" },
        ).joinToString(" · ").ifEmpty { "Coming soon" }
}

private fun parseHex(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(StitchPicksVertical.GAMES.accent)

object GamesShelfService {
    private val functions by lazy { FirebaseFunctions.getInstance("us-central1") }

    /** null when the call fails — the page says so instead of showing nothing. */
    @Suppress("UNCHECKED_CAST")
    suspend fun load(): GamesShelf? = runCatching {
        val data = functions.getHttpsCallable("picks_games").call(emptyMap<String, Any>()).await()
            .data as? Map<String, Any?> ?: emptyMap()
        fun list(k: String) = (data[k] as? List<*>).orEmpty().mapNotNull { it as? Map<String, Any?> }
        fun Map<String, Any?>.s(k: String) = this[k] as? String ?: ""
        fun Map<String, Any?>.i(k: String) = (this[k] as? Number)?.toInt() ?: 0
        GamesShelf(
            live = list("live").mapNotNull { m ->
                val sid = m.s("streamID"); val cid = m.s("creatorID")
                if (sid.isBlank() || cid.isBlank()) null
                else GamingLive(sid, cid, m.s("username"), m.s("profileImageURL"), m.s("title"), m.s("game"), m.i("viewers"),
                    m.s("categoryID").ifBlank { null })
            },
            videos = list("videos").mapNotNull { m ->
                val id = m.s("videoID")
                if (id.isBlank()) null else GamingVideo(id, m.s("thumbnailURL"), m.s("title"), m.s("username"), m.i("hypeCount"),
                    (m["categoryIDs"] as? List<*>).orEmpty().filterIsInstance<String>())
            },
            categories = list("categories").mapNotNull { m ->
                val id = m.s("id")
                if (id.isBlank()) null else GameCategory(
                    id, m.s("name"), parseHex(m.s("accent")), m.s("imageURL").takeIf { it.startsWith("https://") },
                    m.i("liveCount"), m.i("videoCount"),
                )
            },
        )
    }.onFailure { android.util.Log.w("STITCH_GAMES", "picks_games failed: ${it.javaClass.simpleName}: ${it.message}") }
        .getOrNull()
}

@Composable
fun StitchPicksGamesView(
    onOpenLive: (GamingLive) -> Unit,
    onOpenVideo: (String) -> Unit,
    onClose: () -> Unit,
) {
    var shelf by remember { mutableStateOf<GamesShelf?>(null) }
    var failed by remember { mutableStateOf(false) }
    var game by remember { mutableStateOf<GameCategory?>(null) }
    LaunchedEffect(Unit) {
        val loaded = GamesShelfService.load()
        failed = loaded == null
        shelf = loaded
    }
    BackHandler { if (game != null) game = null else onClose() }
    val accent = StitchPicksVertical.GAMES.accent
    val g = game

    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black).displayCutoutPadding().padding(top = 8.dp)
    ) {
        IconButton(onClick = { if (game != null) game = null else onClose() }) {
            Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (g == null) {
                StitchPicksVerticalCover(StitchPicksVertical.GAMES, Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)))
            } else {
                GameBanner(g, Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(150.dp), big = true)
            }
            val s = shelf
            when {
                s == null && !failed -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accent)
                }
                s == null -> Note("Couldn't load games right now. Go back and try again.")
                else -> {
                    val live = if (g == null) s.live else s.live.filter { it.categoryID == g.id }
                    val clips = if (g == null) s.videos else s.videos.filter { g.id in it.categoryIDs }
                    if (g == null && s.categories.isNotEmpty()) {
                        Heading("Games")
                        s.categories.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { c ->
                                    GameBanner(c, Modifier.weight(1f).height(110.dp).clickable(onClickLabel = c.name) { game = c })
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    if (live.isNotEmpty()) {
                        Heading("Live now")
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) { live.forEach { LiveCard(it, accent) { onOpenLive(it) } } }
                    }
                    if (clips.isNotEmpty()) {
                        Heading(if (g == null) "Gaming clips" else "Clips")
                        clips.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { v -> VideoTile(v, Modifier.weight(1f)) { onOpenVideo(v.videoID) } }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    if (live.isEmpty() && clips.isEmpty()) {
                        Note(
                            if (g == null) "No gaming lives or clips yet. Go live with a game set, or post a clip with #gaming, and it shows up here."
                            else "Nothing for ${g.name} yet. Go live playing it, or post a clip tagged #${g.id}, and it shows up here."
                        )
                    }
                }
            }
        }
    }
}

/**
 * A game's banner: our own design (the game's name in its colour over a dark
 * gradient, a gamepad mark) — not the publisher's key art. When licensed art
 * is set server-side (appConfig/picksGames) it shows that image instead.
 */
@Composable
fun GameBanner(c: GameCategory, modifier: Modifier, big: Boolean = false) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(c.accent.copy(alpha = 0.55f), Color(0xFF0E1117))))
            .border(1.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
    ) {
        if (c.imageURL != null) {
            // The game's cover carries its own logo: show it whole, nothing on
            // top of it (every corner holds a logo on one of the covers); the
            // count sits in a strip under it.
            Column(Modifier.fillMaxSize()) {
                AsyncImage(model = c.imageURL, contentDescription = c.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().weight(1f))
                Text(
                    c.countLine, color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF10151C)).padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            return@Box
        } else if (c.id in GAME_ART) {
            GameArt(c.id, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))))
        } else {
            Icon(
                androidx.compose.material.icons.Icons.Default.SportsEsports, contentDescription = null,
                tint = c.accent.copy(alpha = 0.22f),
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(if (big) 110.dp else 64.dp)
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(c.name.uppercase(), color = Color.White, fontSize = if (big) 30.sp else 18.sp, fontWeight = FontWeight.Black,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (big) 32.sp else 20.sp)
            Text(c.countLine, color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun Note(text: String) {
    Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp))
}

@Composable
private fun LiveCard(l: GamingLive, accent: Color, onTap: () -> Unit) {
    Column(
        modifier = Modifier
            .width(170.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Color(0xFFFF3B30).copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .background(Color(0xFF10151C))
            .clickable(onClick = onTap)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xFF232833))) {
                if (l.profileImageURL.isNotBlank()) AsyncImage(model = l.profileImageURL, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Text(
                "LIVE", fontSize = 11.sp, fontWeight = FontWeight.Black, color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFFFF3B30)).padding(horizontal = 6.dp, vertical = 2.dp)
            )
            if (l.viewers > 0) Text("${l.viewers}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
        }
        Text("@${l.username}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(l.game, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (l.title.isNotBlank()) Text(l.title, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VideoTile(v: GamingVideo, modifier: Modifier, onTap: () -> Unit) {
    Box(
        modifier = modifier.aspectRatio(9f / 14f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF10151C)).clickable(onClick = onTap)
    ) {
        AsyncImage(model = v.thumbnailURL, contentDescription = v.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(80.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
            if (v.title.isNotBlank()) Text(v.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (v.username.isNotBlank()) Text("@${v.username}", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, maxLines = 1)
        }
    }
}


// ── Game art ────────────────────────────────────────────────────────────────
// Original artwork in each game's look — NOT the publisher's key art or logo
// (that needs their permission; licensed art goes in appConfig/picksGames and
// replaces this). Drawn, so it scales to any banner size.

private val GAME_ART = setOf("gta6", "nba2k", "cod", "fortnite")

@Composable
private fun GameArt(id: String, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height
        when (id) {
            "gta6" -> {
                // Vice City sunset: sky, striped sun on the horizon, palms.
                drawRect(Brush.verticalGradient(listOf(Color(0xFF2B1055), Color(0xFFD7266D), Color(0xFFFF8A3D)), endY = h * 0.72f))
                drawRect(Color(0xFF1A0B2E), topLeft = androidx.compose.ui.geometry.Offset(0f, h * 0.72f))
                val cx = w * 0.68f; val cy = h * 0.72f; val r = h * 0.42f
                drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE66D), Color(0xFFFF4FA3)), startY = cy - r, endY = cy), r,
                    androidx.compose.ui.geometry.Offset(cx, cy))
                for (i in 1..4) {
                    val y = cy - r * (0.12f * i + 0.05f)
                    drawRect(Color(0xFFD7266D), topLeft = androidx.compose.ui.geometry.Offset(cx - r, y), size = androidx.compose.ui.geometry.Size(r * 2, h * 0.018f * i))
                }
                drawRect(Color(0xFF1A0B2E), topLeft = androidx.compose.ui.geometry.Offset(0f, cy))
                fun palm(x: Float, top: Float) {
                    val trunk = androidx.compose.ui.graphics.Path().apply {
                        moveTo(x, h); quadraticBezierTo(x + w * 0.03f, (h + top) / 2, x + w * 0.015f, top)
                    }
                    drawPath(trunk, Color(0xFF12061F), style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.012f))
                    val leaf = w * 0.09f
                    listOf(-1f to -0.25f, 1f to -0.2f, -0.8f to 0.25f, 0.9f to 0.3f, 0f to -0.6f).forEach { (dx, dy) ->
                        val p = androidx.compose.ui.graphics.Path().apply {
                            moveTo(x + w * 0.015f, top)
                            quadraticBezierTo(x + w * 0.015f + dx * leaf * 0.6f, top + dy * leaf - leaf * 0.35f, x + w * 0.015f + dx * leaf, top + dy * leaf + leaf * 0.25f)
                        }
                        drawPath(p, Color(0xFF12061F), style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.014f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    }
                }
                palm(w * 0.12f, h * 0.22f); palm(w * 0.9f, h * 0.3f)
            }
            "nba2k" -> {
                // Hardwood under arena light: court lines and a ball.
                drawRect(Brush.linearGradient(listOf(Color(0xFF0B1D3A), Color(0xFF071022))))
                val line = Color(0xFFF5A623).copy(alpha = 0.55f)
                val st = androidx.compose.ui.graphics.drawscope.Stroke(width = h * 0.02f)
                drawCircle(line, h * 0.55f, androidx.compose.ui.geometry.Offset(w * 0.1f, h * 1.05f), style = st)
                drawLine(line, androidx.compose.ui.geometry.Offset(w * 0.45f, 0f), androidx.compose.ui.geometry.Offset(w * 0.45f, h), h * 0.02f)
                drawCircle(line, h * 0.28f, androidx.compose.ui.geometry.Offset(w * 0.45f, h * 0.5f), style = st)
                val bc = androidx.compose.ui.geometry.Offset(w * 0.8f, h * 0.38f); val br = h * 0.3f
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFA347), Color(0xFFE0661B)), center = bc, radius = br), br, bc)
                val seam = androidx.compose.ui.graphics.drawscope.Stroke(width = br * 0.07f)
                drawLine(Color(0xFF3A1A06), androidx.compose.ui.geometry.Offset(bc.x - br, bc.y), androidx.compose.ui.geometry.Offset(bc.x + br, bc.y), br * 0.07f)
                drawLine(Color(0xFF3A1A06), androidx.compose.ui.geometry.Offset(bc.x, bc.y - br), androidx.compose.ui.geometry.Offset(bc.x, bc.y + br), br * 0.07f)
                drawArc(Color(0xFF3A1A06), -60f, 120f, false, topLeft = androidx.compose.ui.geometry.Offset(bc.x - br * 1.6f, bc.y - br),
                    size = androidx.compose.ui.geometry.Size(br * 1.6f, br * 2), style = seam)
                drawArc(Color(0xFF3A1A06), 120f, 120f, false, topLeft = androidx.compose.ui.geometry.Offset(bc.x, bc.y - br),
                    size = androidx.compose.ui.geometry.Size(br * 1.6f, br * 2), style = seam)
            }
            "cod" -> {
                // Tactical: dark olive, hazard stripes, a sniper reticle.
                drawRect(Brush.linearGradient(listOf(Color(0xFF2A3320), Color(0xFF0C0F0A))))
                val stripe = Color(0xFF8FD14F).copy(alpha = 0.10f)
                var x = -h
                while (x < w) {
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(x, h); lineTo(x + h * 0.25f, h); lineTo(x + h * 1.25f, 0f); lineTo(x + h, 0f); close()
                    }
                    drawPath(p, stripe); x += h * 0.6f
                }
                val c = androidx.compose.ui.geometry.Offset(w * 0.74f, h * 0.42f); val r = h * 0.32f
                val green = Color(0xFF8FD14F).copy(alpha = 0.75f)
                drawCircle(green, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = h * 0.018f))
                drawCircle(green, r * 0.45f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = h * 0.01f))
                drawLine(green, androidx.compose.ui.geometry.Offset(c.x - r * 1.3f, c.y), androidx.compose.ui.geometry.Offset(c.x - r * 0.15f, c.y), h * 0.012f)
                drawLine(green, androidx.compose.ui.geometry.Offset(c.x + r * 0.15f, c.y), androidx.compose.ui.geometry.Offset(c.x + r * 1.3f, c.y), h * 0.012f)
                drawLine(green, androidx.compose.ui.geometry.Offset(c.x, c.y - r * 1.3f), androidx.compose.ui.geometry.Offset(c.x, c.y - r * 0.15f), h * 0.012f)
                drawLine(green, androidx.compose.ui.geometry.Offset(c.x, c.y + r * 0.15f), androidx.compose.ui.geometry.Offset(c.x, c.y + r * 1.3f), h * 0.012f)
                drawCircle(Color(0xFFFF4A3D), h * 0.025f, c)
            }
            "fortnite" -> {
                // Bright sky, clouds, the storm closing in, a bolt.
                drawRect(Brush.verticalGradient(listOf(Color(0xFF2F80ED), Color(0xFF7FD3FF))))
                val storm = androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.45f)
                drawCircle(Color(0xFF7B2FF7).copy(alpha = 0.55f), h * 0.75f, storm)
                drawCircle(Color(0xFF7FD3FF), h * 0.48f, storm)
                drawCircle(Color(0xFFB98BFF), h * 0.48f, storm, style = androidx.compose.ui.graphics.drawscope.Stroke(width = h * 0.03f))
                fun cloud(cx: Float, cy: Float, s: Float) {
                    drawCircle(Color.White.copy(alpha = 0.9f), s, androidx.compose.ui.geometry.Offset(cx, cy))
                    drawCircle(Color.White.copy(alpha = 0.9f), s * 0.8f, androidx.compose.ui.geometry.Offset(cx - s * 1.1f, cy + s * 0.2f))
                    drawCircle(Color.White.copy(alpha = 0.9f), s * 0.8f, androidx.compose.ui.geometry.Offset(cx + s * 1.1f, cy + s * 0.2f))
                }
                cloud(w * 0.2f, h * 0.25f, h * 0.09f); cloud(w * 0.45f, h * 0.12f, h * 0.06f)
                val bolt = androidx.compose.ui.graphics.Path().apply {
                    val bx = w * 0.78f; val by = h * 0.18f; val u = h * 0.12f
                    moveTo(bx, by); lineTo(bx - u * 0.9f, by + u * 2.1f); lineTo(bx - u * 0.1f, by + u * 2.1f)
                    lineTo(bx - u * 0.6f, by + u * 3.6f); lineTo(bx + u * 0.9f, by + u * 1.4f); lineTo(bx + u * 0.1f, by + u * 1.4f); close()
                }
                drawPath(bolt, Color(0xFFFFE14D))
            }
        }
    }
}
