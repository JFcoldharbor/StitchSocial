/*
 * ShowReviews.kt
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * Stitch Picks reviews (iOS ShowReviews.swift): a fan's video review of a
 * WHOLE show or movie, with 1–5 stars. It replaced "Fan calls" / "Fan takes",
 * which were stitches onto one random highlight clip — not a review.
 *
 * A review is an ordinary new post carrying four create-only fields:
 *   reviewOfID     show id, or a movie's collection id (Picks groups episodes
 *                  by `showId ?: collection id`)
 *   reviewOfTitle  the title's name, for the "Review of …" chip
 *   reviewOfKind   "show" | "movie"
 *   reviewStars    1–5
 * firestore.rules checks the stars and refuses changes after create. It goes
 * to followers like any post. The average counts one review per person per
 * title: their newest.
 *
 * Flow: "Review this show" arms [ReviewPostRouter] and opens the recorder; the
 * composer shows the star step and commits the stars on Post; the uploader
 * takes the fields when it writes the new video (VideoCoordinator).
 *
 * Layer 5: Views (plus its small service)
 */

package com.stitchsocial.club.landing

import android.text.format.DateUtils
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.google.firebase.firestore.FirebaseFirestore
import com.stitchsocial.club.foundation.CoreVideoMetadata
import com.stitchsocial.club.foundation.isVideoPubliclyVisible
import com.stitchsocial.club.services.CollectionService
import com.stitchsocial.club.services.ShowService
import com.stitchsocial.club.services.VideoServiceImpl
import kotlinx.coroutines.tasks.await
import java.util.Locale

enum class ReviewKind(val raw: String) {
    SHOW("show"), MOVIE("movie");
    val noun: String get() = if (this == MOVIE) "movie" else "show"
    companion object { fun from(s: String?) = values().firstOrNull { it.raw == s } ?: SHOW }
}

data class ReviewTarget(
    val titleID: String,
    val titleName: String,
    val kind: ReviewKind,
    /** How to watch it, when the opener knows (the Picks page). Null hides Watch. */
    val onWatch: (() -> Unit)? = null,
)

/**
 * The review being recorded. Armed by "Review this show"; the composer reads
 * [armed] for the star step and [commit]s the stars on Post; the uploader
 * [takeFields] once when it writes the new thread.
 */
object ReviewPostRouter {
    var armed by mutableStateOf<ReviewTarget?>(null)
        private set
    private var committed: Pair<ReviewTarget, Int>? = null

    fun arm(target: ReviewTarget) { armed = target }

    /** Post tapped with these stars. */
    fun commit(stars: Int) {
        val t = armed ?: return
        if (stars in 1..5) committed = t to stars
        armed = null
    }

    /** Recorder closed or interrupted without posting. A committed review still uploads. */
    fun cancel() { armed = null }

    /** For VideoCoordinator.createVideoDocument on a NEW thread only. */
    fun takeFields(): Map<String, Any>? {
        val (t, stars) = committed ?: return null
        committed = null
        return mapOf(
            "reviewOfID" to t.titleID,
            "reviewOfTitle" to t.titleName.take(120),
            "reviewOfKind" to t.kind.raw,
            "reviewStars" to stars,
        )
    }
}

/** The review page currently shown over the app (MainActivity hosts it). */
object ReviewsPresenter {
    val target: MutableState<ReviewTarget?> = mutableStateOf(null)
    fun open(t: ReviewTarget) { target.value = t }
    fun close() { target.value = null }
}

data class ShowReview(val video: CoreVideoMetadata, val stars: Int) {
    val id: String get() = video.id
}

class ReviewSummary(reviews: List<ShowReview>) {
    /** Index 0 = 1 star … 4 = 5 stars. */
    val distribution: List<Int> = (1..5).map { s -> reviews.count { it.stars == s } }
    val count: Int = distribution.sum()
    val average: Double = if (count == 0) 0.0 else distribution.mapIndexed { i, n -> (i + 1) * n }.sum().toDouble() / count
    val averageText: String get() = if (count == 0) "–" else String.format(Locale.US, "%.1f", average)
    val countText: String get() = if (count == 1) "1 review" else "$count reviews"
}

object ShowReviewService {
    private val db by lazy { FirebaseFirestore.getInstance("stitchfin") }

    /** Every visible review of these titles, one per person per title (their newest), newest first. */
    suspend fun load(titleIDs: List<String>): Map<String, List<ShowReview>> {
        val ids = titleIDs.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val converter = VideoServiceImpl()
        val out = mutableMapOf<String, MutableList<ShowReview>>()
        for (chunk in ids.chunked(30)) {
            val snap = runCatching {
                db.collection("videos").whereIn("reviewOfID", chunk).limit(500).get().await()
            }.getOrNull() ?: continue
            val docs = snap.documents.filter { d ->
                val data = d.data ?: return@filter false
                isVideoPubliclyVisible(data) && data["isDeleted"] != true &&
                    ((data["reviewStars"] as? Number)?.toInt() ?: 0) in 1..5
            }
            for (v in converter.convertFirebaseToVideoMetadata(docs)) {
                val id = v.reviewOfID ?: continue
                val stars = v.reviewStars ?: continue
                out.getOrPut(id) { mutableListOf() } += ShowReview(v, stars)
            }
        }
        return out.mapValues { (_, list) ->
            val seen = mutableSetOf<String>()
            list.sortedByDescending { it.video.createdAt }.filter { seen.add(it.video.creatorID) }
        }
    }
}

object ReviewColors {
    val star = Color(0xFFF5B84A)
    val bg = Color(0xFF0D0D14)
    val card = Color(0xFF1A1A26)
    val line = Color(0xFF3A3654)
    val dim = Color(0xFFB3AFC2)
    val placeholder = Color(0xFF2A2140)
    fun stars(n: Int): String { val k = n.coerceIn(0, 5); return "★".repeat(k) + "☆".repeat(5 - k) }
}

// MARK: - Composer star step

private val starWords = listOf("Tap to rate", "Not for me", "It was okay", "Pretty good", "Really liked it", "Loved it")

@Composable
fun ReviewStarsPicker(target: ReviewTarget, stars: Int, onStars: (Int) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f)).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Your review of ${target.titleName}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Row {
            for (i in 1..5) {
                IconButton(onClick = { onStars(i) }, modifier = Modifier.size(52.dp)) {
                    Icon(
                        if (i <= stars) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (i == 1) "1 star" else "$i stars",
                        tint = if (i <= stars) ReviewColors.star else Color.Gray,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
        }
        Text(starWords[stars], color = if (stars == 0) Color.Gray else ReviewColors.star, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(
            "Rate the whole ${target.kind.noun}. Goes to its Reviews and your followers' feed.",
            color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center
        )
    }
}

// MARK: - Feed chip

/** "★★★★☆ Review of {title}" on any video that is a review. Opens its Reviews page. */
@Composable
fun ReviewOfChip(video: CoreVideoMetadata, fontSize: TextUnit = 10.5.sp, beforeOpen: () -> Unit = {}) {
    val id = video.reviewOfID ?: return
    val stars = video.reviewStars ?: return
    val kind = ReviewKind.from(video.reviewOfKind)
    val name = video.reviewOfTitle?.takeIf { it.isNotBlank() } ?: "this ${kind.noun}"
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(onClickLabel = "Open its reviews") {
                beforeOpen()
                ReviewsPresenter.open(ReviewTarget(id, name, kind))
            }
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .semantics { contentDescription = "$stars star review of $name" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(ReviewColors.stars(stars), color = ReviewColors.star, fontSize = fontSize, fontWeight = FontWeight.Bold)
        Text("Review of $name", color = Color.White, fontSize = fontSize, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// MARK: - The review page

private enum class ReviewSort(val label: String) { HYPED("Most hyped"), NEWEST("Newest"), LOVED("Loved it"), CRITICAL("Critical") }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ShowReviewsScreen(
    target: ReviewTarget,
    /** Something full-screen is over this page (recorder, a review playing): the top review stops. */
    covered: Boolean,
    accent: Color = Color(0xFF8B5CF6),
    onRecord: () -> Unit,
    onOpenVideo: (CoreVideoMetadata) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    var reviews by remember(target.titleID) { mutableStateOf<List<ShowReview>>(emptyList()) }
    var loaded by remember(target.titleID) { mutableStateOf(false) }
    var coverURL by remember(target.titleID) { mutableStateOf<String?>(null) }
    var creatorName by remember(target.titleID) { mutableStateOf("") }
    var subtitle by remember(target.titleID) { mutableStateOf("") }
    var sort by remember { mutableStateOf(ReviewSort.HYPED) }

    suspend fun loadReviews() {
        reviews = ShowReviewService.load(listOf(target.titleID))[target.titleID].orEmpty()
        loaded = true
    }
    LaunchedEffect(target.titleID) {
        if (target.kind == ReviewKind.SHOW) {
            runCatching { ShowService.shared.getShow(target.titleID) }.getOrNull()?.let { s ->
                coverURL = s.coverImageURL ?: s.thumbnailURL
                creatorName = s.creatorName
                subtitle = "Show · ${s.genre.displayName}"
            }
        }
        if (coverURL == null) {
            runCatching { CollectionService().getCollection(target.titleID) }.getOrNull()?.let { c ->
                coverURL = c.coverImageURL
                creatorName = c.creatorName
                subtitle = if (target.kind == ReviewKind.MOVIE) "Movie" else "Show"
            }
        }
        loadReviews()
    }
    // Back from the recorder or a review: a new review may have landed.
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (wasCovered && !covered) loadReviews()
        wasCovered = covered
    }

    val summary = remember(reviews) { ReviewSummary(reviews) }
    val top = remember(reviews) { reviews.maxByOrNull { it.video.hypeCount } }
    val sorted = remember(reviews, sort) {
        when (sort) {
            ReviewSort.HYPED -> reviews.sortedByDescending { it.video.hypeCount }
            ReviewSort.NEWEST -> reviews.sortedByDescending { it.video.createdAt }
            ReviewSort.LOVED -> reviews.filter { it.stars >= 4 }.sortedByDescending { it.video.hypeCount }
            ReviewSort.CRITICAL -> reviews.filter { it.stars <= 2 }.sortedByDescending { it.video.hypeCount }
        }
    }

    Column(Modifier.fillMaxSize().background(ReviewColors.bg).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Text("Reviews", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            // Top: the most-hyped review, muted; else the cover.
            Box(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(300.dp)
                    .clip(RoundedCornerShape(18.dp)).background(ReviewColors.placeholder)
            ) {
                val t = top
                val url = t?.video?.playbackURL?.takeIf { it.isNotBlank() }
                if (t != null && url != null && !covered) {
                    MutedLoop(url)
                    Box(Modifier.matchParentSize().clickable(onClickLabel = "Play ${t.video.creatorName}'s review") { onOpenVideo(t.video) })
                    Row(
                        Modifier.padding(12.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Star, contentDescription = null, tint = ReviewColors.star, modifier = Modifier.size(13.dp))
                        Text("Top review · ${t.video.creatorName}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                } else {
                    coverURL?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    if (t == null) {
                        Text(
                            if (loaded) "No reviews yet. Be the first." else "Loading reviews…",
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.Center).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(84.dp, 120.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.2f))) {
                    coverURL?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (subtitle.isNotBlank()) Text(subtitle.uppercase(), color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                    Text(target.titleName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 3)
                    if (creatorName.isNotBlank()) Text("by $creatorName", color = ReviewColors.dim, fontSize = 13.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(summary.averageText, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                        Text(
                            ReviewColors.stars(Math.round(summary.average).toInt()), color = ReviewColors.star, fontSize = 16.sp,
                            modifier = Modifier.semantics { contentDescription = "${summary.averageText} out of 5 stars" }
                        )
                    }
                    if (loaded) Text("from ${summary.countText}", color = ReviewColors.dim, fontSize = 12.sp)
                }
            }

            // 5 → 1 star bars
            val maxN = (summary.distribution.maxOrNull() ?: 0).coerceAtLeast(1)
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in 5 downTo 1) {
                    val n = summary.distribution[s - 1]
                    Row(
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.semantics { contentDescription = "$s stars: $n" }
                    ) {
                        Text("$s★", color = ReviewColors.dim, fontSize = 12.sp, modifier = Modifier.width(26.dp))
                        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Color(0xFF24223A))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(n.toFloat() / maxN).clip(CircleShape).background(ReviewColors.star))
                        }
                        Text("$n", color = ReviewColors.dim, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.width(26.dp))
                    }
                }
            }

            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(accent)
                        .clickable(onClickLabel = "Review this ${target.kind.noun}") { onRecord() },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Review this ${target.kind.noun}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                }
                target.onWatch?.let { watch ->
                    Box(
                        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, ReviewColors.line, RoundedCornerShape(14.dp)).clickable { watch() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (target.kind == ReviewKind.MOVIE) "Watch the movie" else "Watch episodes", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReviewSort.values().forEach { s ->
                    val on = s == sort
                    Text(
                        s.label, color = if (on) ReviewColors.bg else Color.White, fontSize = 13.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Bold,
                        modifier = Modifier.clip(CircleShape).background(if (on) Color.White else Color.Transparent)
                            .border(1.dp, if (on) Color.Transparent else ReviewColors.line, CircleShape)
                            .clickable { sort = s }.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }

            if (sorted.isEmpty()) {
                Text(
                    when { !loaded -> "Loading…"; reviews.isEmpty() -> "No reviews yet. Tap Review this ${target.kind.noun} to post the first one."; else -> "None here yet." },
                    color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)
                )
            } else {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    sorted.forEach { r -> ReviewRow(r, onClick = { onOpenVideo(r.video) }) }
                }
            }
            Text(
                "Reviews are fans' opinions of the whole ${target.kind.noun}. Episodes play from the creator's own page.",
                color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp)
            )
        }
    }
}

/** One review in a list: thumbnail, who, stars, when, hypes. */
@Composable
fun ReviewRow(review: ShowReview, showTitle: Boolean = false, onClick: () -> Unit) {
    val v = review.video
    val meta = buildList {
        if (showTitle) v.reviewOfTitle?.takeIf { it.isNotBlank() }?.let { add("Review of $it") }
        add(DateUtils.getRelativeTimeSpanString(v.createdAt.time).toString())
        if (v.hypeCount > 0) add(if (v.hypeCount == 1) "1 hype" else "${v.hypeCount} hypes")
    }.joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ReviewColors.card)
            .clickable(onClickLabel = "Play ${v.creatorName}'s review", onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(64.dp, 86.dp).clip(RoundedCornerShape(10.dp)).background(ReviewColors.placeholder)) {
            AsyncImage(model = v.thumbnailURL, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            val s = v.duration.toInt().coerceAtLeast(0)
            Text(
                "%d:%02d".format(s / 60, s % 60), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(v.creatorName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                ReviewColors.stars(review.stars), color = ReviewColors.star, fontSize = 14.sp,
                modifier = Modifier.semantics { contentDescription = "${review.stars} out of 5 stars" }
            )
            Text(meta, color = ReviewColors.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
    }
}

/** Muted, looping, no controls. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun MutedLoop(url: String) {
    val context = LocalContext.current
    val player = remember(url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.stop(); player.release() } }
    AndroidView(
        factory = { ctx ->
            androidx.media3.ui.PlayerView(ctx).apply {
                this.player = player
                useController = false
                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}
