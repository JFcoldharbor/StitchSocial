package com.stitchsocial.club.landing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stitchsocial.club.foundation.ShowGenre
import com.stitchsocial.club.foundation.VideoCollection
import com.stitchsocial.club.services.ShowService

/**
 * Discover's Stitch Picks tab (iOS StitchPicksHubView). One card per vertical:
 * Sports (the Stitch Picks page), Movies, Shows and Music. Each card opens the
 * content where it already lives; nothing here moves or copies it.
 *
 * Movies and Shows are the published episodes the Shows takeover used, split
 * by their show's genre (movie, short film, documentary → Movies).
 *
 * Layer 5: Views
 */
enum class StitchPicksVertical(val label: String, val icon: ImageVector, val accent: Color) {
    SPORTS("Sports", Icons.Default.SportsBasketball, Color(0xFFE8C872)),
    MOVIES("Movies", Icons.Default.Movie, Color(0xFFF0625F)),
    SHOWS("Shows", Icons.Default.LiveTv, Color(0xFFB79BFF)),
    MUSIC("Music", Icons.Default.MusicNote, Color(0xFF5FD8E8)),
    GAMES("Games", Icons.Default.SportsEsports, Color(0xFF7CF29A));

    companion object {
        val movieGenres = setOf(ShowGenre.MOVIE, ShowGenre.SHORT_FILM, ShowGenre.DOCUMENTARY)
    }
}

/** Episodes split into (movies, shows) by their show's genre. A show that can't be read counts as a show. */
suspend fun splitMoviesAndShows(episodes: List<VideoCollection>): Pair<List<VideoCollection>, List<VideoCollection>> {
    val genres = episodes.mapNotNull { it.showId?.takeIf { id -> id.isNotBlank() } }.distinct()
        .associateWith { id -> runCatching { ShowService.shared.getShow(id)?.genre }.getOrNull() }
    return episodes.partition { ep -> genres[ep.showId]?.let { it in StitchPicksVertical.movieGenres } == true }
}

/** The Stitch Picks cover, drawn so every vertical has one. */
@Composable
fun StitchPicksVerticalCover(vertical: StitchPicksVertical, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(2400f / 938f)
            .background(Brush.verticalGradient(listOf(Color(0xFF232833), Color(0xFF0E1117))))
    ) {
        val h = maxHeight
        val hv = h.value
        Row(
            modifier = Modifier.fillMaxSize().padding(start = h * 0.2f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(h * 0.16f)
        ) {
            Box(Modifier.size(h * 0.62f)) {
                Icon(vertical.icon, null, tint = vertical.accent, modifier = Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = h * 0.04f, y = h * 0.02f)
                        .size(h * 0.24f)
                        .clip(CircleShape)
                        .background(Color(0xFF0C1015))
                        .padding(h * 0.025f)
                        .clip(CircleShape)
                        .background(Color(0xFF5BE3A6)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Check, null, tint = Color(0xFF0C1015), modifier = Modifier.fillMaxSize(0.7f))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(h * 0.01f)) {
                Text("STITCH PICKS", color = Color.White, fontSize = (hv * 0.15f).sp, fontWeight = FontWeight.Black, maxLines = 1)
                Text(vertical.label.uppercase(), color = vertical.accent, fontSize = (hv * 0.25f).sp, fontWeight = FontWeight.Black, maxLines = 1)
                Text("BY STITCH SOCIAL", color = Color(0xFF9AA3B5), fontSize = (hv * 0.075f).sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp, maxLines = 1)
            }
        }
    }
}

/**
 * The hub (redesign 2026-11-28, canvas "Stitch Picks Hub"): the title once,
 * category chips, tonight's Sports slate as the one big card (it's the
 * time-bound one), then a row of REAL thumbnails per category, each with
 * See all — Games first, since a live game is time-bound too. A category
 * with nothing in it collapses to one "coming soon" line. [movies] and
 * [shows] are null until they've been split. Sports is hidden for teens.
 */
@Composable
fun StitchPicksHubView(
    movies: List<VideoCollection>?,
    shows: List<VideoCollection>?,
    onOpen: (StitchPicksVertical) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLive: (GamingLive) -> Unit = {},
    onOpenVideo: (String) -> Unit = {},
) {
    val showsSports = !com.stitchsocial.club.services.TeenSafety.viewerIsTeen
    var picksPage by remember { mutableStateOf(PicksDash.last) }
    var picksFailed by remember { mutableStateOf(false) }
    var artists by remember { mutableStateOf<List<Landing>?>(null) }
    var games by remember { mutableStateOf<GamesShelf?>(null) }
    LaunchedEffect(Unit) {
        if (showsSports) {
            val loaded = PicksDash.load()
            picksFailed = loaded == null && picksPage == null
            if (loaded != null) picksPage = loaded
        }
    }
    LaunchedEffect(Unit) { artists = LandingService.artistPages() }
    LaunchedEffect(Unit) { games = GamesShelfService.load() }
    // Tiles are shows, so they carry the SHOW's name (an episode's own title can be blank).
    val showTitles = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(shows, movies) {
        (shows.orEmpty() + movies.orEmpty()).mapNotNull { it.showId?.takeIf { id -> id.isNotBlank() } }.distinct()
            .filter { it !in showTitles }
            .forEach { id -> runCatching { ShowService.shared.getShow(id)?.title }.getOrNull()?.takeIf { it.isNotBlank() }?.let { showTitles[id] = it } }
    }
    fun tileTitle(ep: VideoCollection) = ep.showId?.let { showTitles[it] } ?: ep.title.ifBlank { "Untitled" }
    BackHandler(onBack = onClose)

    // House Picks opens over the hub; the hub keeps its scroll for when it closes.
    var showHouse by remember { mutableStateOf(false) }
    val hubScroll = rememberScrollState()
    if (showHouse) {
        HousePicksScreen(onClose = { showHouse = false })
        return
    }

    // One tile per show (its newest episode), newest first.
    fun perShow(eps: List<VideoCollection>?) = eps.orEmpty().distinctBy { it.showId ?: it.id }.take(12)

    Column(
        modifier = modifier.fillMaxSize().background(Color.Black).displayCutoutPadding().padding(top = 8.dp)
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(hubScroll).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Stitch Picks", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text("Tonight's slate, games, shows and music, picked on Stitch.", fontSize = 14.sp, color = HubColors.soft)
            }

            // Chips: shortcuts straight into each category.
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val order = buildList {
                    if (showsSports) add(StitchPicksVertical.SPORTS)
                    addAll(listOf(StitchPicksVertical.GAMES, StitchPicksVertical.SHOWS, StitchPicksVertical.MUSIC, StitchPicksVertical.MOVIES))
                }
                order.forEach { v ->
                    HubChip(v, live = v == StitchPicksVertical.GAMES && games?.live?.isNotEmpty() == true) { onOpen(v) }
                }
            }

            if (showsSports) {
                val night = picksPage?.night
                SlateCard(
                    title = when {
                        picksFailed || picksPage == null -> "Open tonight's slate"
                        night == null -> "Tonight's slate"
                        else -> night.title.ifBlank { "Tonight's slate" }
                    },
                    detail = if (picksFailed || picksPage == null) null else picksStatusLine(night),
                    record = picksPage?.takeIf { it.recordTotal > 0 }?.let { "${it.recordRight} of ${it.recordTotal} right" },
                    onOpen = { onOpen(StitchPicksVertical.SPORTS) },
                )
                // Stitch's own bets on Kalshi, free public record. Adults only, like Sports.
                HousePicksHubCard(onOpen = { showHouse = true }, modifier = Modifier.padding(horizontal = 16.dp))
            }

            // Games: lives first, then clips.
            val g = games
            HubRow(StitchPicksVertical.GAMES, "Games", empty = g != null && g.live.isEmpty() && g.videos.isEmpty(), loading = g == null,
                onSeeAll = { onOpen(StitchPicksVertical.GAMES) }) {
                g?.live?.forEach { l -> LiveGameTile(l) { onOpenLive(l) } }
                g?.videos?.take(12)?.forEach { v -> ClipTile(v.thumbnailURL, v.title, if (v.username.isBlank()) "" else "@${v.username}") { onOpenVideo(v.videoID) } }
            }

            val showTiles = perShow(shows)
            HubRow(StitchPicksVertical.SHOWS, "Shows", empty = shows != null && showTiles.isEmpty(), loading = shows == null,
                onSeeAll = { onOpen(StitchPicksVertical.SHOWS) }) {
                showTiles.forEach { ep -> WideTile(ep.coverImageURL, tileTitle(ep), ep.creatorName, StitchPicksVertical.SHOWS.accent) { onOpen(StitchPicksVertical.SHOWS) } }
            }

            val a = artists
            HubRow(StitchPicksVertical.MUSIC, "Music", empty = a != null && a.isEmpty(), loading = a == null,
                onSeeAll = { onOpen(StitchPicksVertical.MUSIC) }) {
                a?.take(12)?.forEach { artist ->
                    ArtistTile(artist.logoURL ?: artist.coverURL, artist.name, artist.release?.title ?: artist.songThread?.title ?: "") {
                        onOpen(StitchPicksVertical.MUSIC)
                    }
                }
            }

            val movieTiles = perShow(movies)
            HubRow(StitchPicksVertical.MOVIES, "Movies", empty = movies != null && movieTiles.isEmpty(), loading = movies == null,
                onSeeAll = { onOpen(StitchPicksVertical.MOVIES) }) {
                movieTiles.forEach { ep -> PosterTile(ep.coverImageURL, tileTitle(ep), StitchPicksVertical.MOVIES.accent) { onOpen(StitchPicksVertical.MOVIES) } }
            }
        }
    }
}

private object HubColors {
    val card = Color(0xFF12161D)
    val line = Color(0xFF262C38)
    val soft = Color(0xFFA9B0BE)
    val softer = Color(0xFFC9CED8)
    val live = Color(0xFFFF3B30)
}

@Composable
private fun HubChip(v: StitchPicksVertical, live: Boolean, onTap: () -> Unit) {
    Row(
        modifier = Modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(HubColors.card)
            .border(1.dp, HubColors.line, CircleShape)
            .clickable(onClickLabel = v.label, onClick = onTap)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(v.accent))
        Text(v.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        if (live) LiveTag()
    }
}

@Composable
private fun LiveTag() {
    Text(
        "LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black,
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(HubColors.live).padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

@Composable
private fun SlateCard(title: String, detail: String?, record: String?, onOpen: () -> Unit) {
    val gold = StitchPicksVertical.SPORTS.accent
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(HubColors.card)
            .border(1.dp, gold.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable(onClickLabel = "Open tonight's slate", onClick = onOpen)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SPORTS · TONIGHT", color = gold, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp, modifier = Modifier.weight(1f))
            record?.let {
                Text(it, color = gold, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clip(CircleShape).background(gold.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 5.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, color = HubColors.softer, fontSize = 14.sp) }
        }
        Text("Make your picks", color = Color(0xFF0E1117), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(CircleShape).background(gold).padding(horizontal = 18.dp, vertical = 11.dp))
    }
}

/** A category: heading + See all, then a sideways row; nothing in it → one "coming soon" line. */
@Composable
private fun HubRow(
    v: StitchPicksVertical, title: String, empty: Boolean, loading: Boolean,
    onSeeAll: () -> Unit, tiles: @Composable RowScope.() -> Unit,
) {
    if (empty) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF10151C)).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(v.accent))
            Spacer(Modifier.width(8.dp))
            Text(title, color = HubColors.softer, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("Coming soon", color = Color(0xFF8A92A3), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(v.accent))
            Spacer(Modifier.width(8.dp))
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            Text("See all", color = v.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "See all $title", onClick = onSeeAll).padding(horizontal = 6.dp, vertical = 8.dp))
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = v.accent, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        } else {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                content = tiles
            )
        }
    }
}

@Composable
private fun TileImage(url: String?, modifier: Modifier, fallback: Color) {
    Box(modifier.background(Brush.verticalGradient(listOf(fallback.copy(alpha = 0.35f), Color(0xFF10151C))))) {
        if (!url.isNullOrBlank()) {
            coil.compose.AsyncImage(model = url, contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun LiveGameTile(l: GamingLive, onTap: () -> Unit) {
    Box(
        modifier = Modifier.width(150.dp).height(220.dp).clip(RoundedCornerShape(14.dp))
            .border(1.dp, HubColors.live.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF3A1D2A), Color(0xFF120B12))))
            .clickable(onClickLabel = "Watch @${l.username} live", onClick = onTap)
    ) {
        TileImage(l.profileImageURL, Modifier.fillMaxSize(), HubColors.live)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
        Box(Modifier.padding(10.dp)) { LiveTag() }
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(l.game, color = StitchPicksVertical.GAMES.accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (l.title.isNotBlank()) Text(l.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("@${l.username}", color = HubColors.softer, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ClipTile(image: String?, title: String, by: String, onTap: () -> Unit) {
    Box(
        modifier = Modifier.width(120.dp).height(220.dp).clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = title.ifBlank { "Play" }, onClick = onTap)
    ) {
        TileImage(image, Modifier.fillMaxSize(), StitchPicksVertical.GAMES.accent)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (title.isNotBlank()) Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (by.isNotBlank()) Text(by, color = HubColors.softer, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun WideTile(image: String?, title: String, by: String, accent: Color, onTap: () -> Unit) {
    Column(
        modifier = Modifier.width(200.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = title, onClick = onTap),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TileImage(image, Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)), accent)
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (by.isNotBlank()) Text(by, color = HubColors.soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PosterTile(image: String?, title: String, accent: Color, onTap: () -> Unit) {
    Column(
        modifier = Modifier.width(120.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = title, onClick = onTap),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TileImage(image, Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(12.dp)), accent)
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtistTile(image: String?, name: String, sub: String, onTap: () -> Unit) {
    val cyan = StitchPicksVertical.MUSIC.accent
    Column(
        modifier = Modifier.width(96.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = name, onClick = onTap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TileImage(image, Modifier.size(88.dp).clip(CircleShape).border(2.dp, cyan, CircleShape), cyan)
        Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotBlank()) Text(sub, color = HubColors.soft, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The Sports card's status line — the same words as Dash's Stitch Picks cover. */
fun picksStatusLine(night: PicksNight?): String {
    night ?: return "No games today"
    val host = night.hostTotal("main")
    return when (night.status) {
        "live" -> host?.let { "LIVE · ${it.right} of ${it.total} right" } ?: "LIVE"
        "final" -> host?.let { "Final · ${it.right} of ${it.total} right" } ?: "Final"
        else -> {
            val count = night.games.size
            val tip = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(night.firstTipAt)
            "$count ${if (count == 1) "game" else "games"} · first tip $tip"
        }
    }
}

/** Opens the Stitch Picks page the way Dash's cover does. */
fun openStitchPicksSports() {
    LandingPresenter.open(
        LandingPresenter.Screen.Guest(
            slug = PicksDash.SLUG,
            spot = null,
            source = LandingSource.PROFILE,
            asProfile = true
        )
    )
}
