/*
 * CommunityLeaderboardView.kt
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * The community leaderboard: Level, Supporters, Hype, Posts, Live. Top 3 on a
 * podium, everyone else in rows, and your own rank pinned at the bottom with
 * what it takes to pass the person above you. Mirrors iOS
 * CommunityLeaderboardView.swift.
 *
 * Each tab asks Firestore for ITS top 50 (ordered by that field). Your rank,
 * when you're not in the top 50, is a server count of who's ahead.
 */

package com.stitchsocial.club.views

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.stitchsocial.club.R
import com.stitchsocial.club.community.CommunityBadgeDefinition
import com.stitchsocial.club.community.CommunityHomeService
import com.stitchsocial.club.live.CrownGlyph
import com.stitchsocial.club.live.SupporterBadge
import com.stitchsocial.club.live.SupporterService
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// Community home "CB" palette.
private object LB {
    val bg = Color(0xFF0D0D14)
    val card = Color(0xFF1A1A26)
    val magenta = Color(0xFFE91E63)
    val blue = Color(0xFF3399FF)
    val blueText = Color(0xFF66B3FF)
    val gold = Color(0xFFFFD24A)
    val hype = Color(0xFFFF6B6B)
    val green = Color(0xFF4ADE80)
    val streak = Color(0xFFFF9F43)
    val txt2 = Color(0xFFB3B3BF)
    val txt3 = Color(0xFF80808C)
    val gradient = Brush.horizontalGradient(listOf(blue, magenta))
}

enum class LeaderboardTab(val label: String, val field: String, val unit: String) {
    LEVEL("Level", "level", "levels"),
    SUPPORTERS("Supporters", "lifetimeCoins", "coins"),
    HYPE("Hype", "totalHypesGiven", "hype"),
    POSTS("Posts", "totalPosts", "posts"),
    LIVE("Live", "streamsAttended", "lives");

    /** members/{uid} except Supporters (supporters/{uid}). */
    val collection: String get() = if (this == SUPPORTERS) "supporters" else "members"

    fun blurb(creatorName: String): String = when (this) {
        LEVEL -> "Community level, from everything you do here."
        SUPPORTERS -> "Lifetime gifts and tips to $creatorName. Never resets."
        HYPE -> "Hype given on posts in this community."
        POSTS -> "Posts shared in the community."
        LIVE -> "Lives attended to the end."
    }

    val color: Color get() = when (this) {
        LEVEL -> LB.blueText
        SUPPORTERS -> LB.gold
        HYPE -> LB.hype
        POSTS -> LB.green
        LIVE -> LB.streak
    }

    fun format(v: Int): String = when (this) {
        LEVEL -> "Lv $v"
        SUPPORTERS, HYPE -> when {
            v >= 10_000 -> "${v / 1000}K"
            v >= 1_000 -> "%.1fK".format(v / 1000.0).replace(".0K", "K")
            else -> "$v"
        }
        POSTS, LIVE -> "$v"
    }
}

data class LeaderboardEntry(
    val userID: String,
    val username: String,
    val value: Int,
    val level: Int? = null,
    val badgeName: String? = null,
)

data class LeaderboardMe(
    /** null = not on this board. */
    val rank: Int?,
    val value: Int,
    val gap: String,
)

class LeaderboardService private constructor() {
    companion object {
        val shared = LeaderboardService()
    }

    private val db = FirebaseFirestore.getInstance("stitchfin")

    private fun col(creatorID: String, tab: LeaderboardTab): CollectionReference =
        db.collection("communities").document(creatorID).collection(tab.collection)

    private fun badgeName(m: Map<String, Any?>): String? {
        val ids = (m["earnedBadgeIDs"] as? List<*>).orEmpty().filterIsInstance<String>().toSet()
        return CommunityBadgeDefinition.allBadges.lastOrNull { it.id in ids }?.name
    }

    suspend fun top(tab: LeaderboardTab, creatorID: String, limit: Int = 50): List<LeaderboardEntry> {
        if (creatorID.isEmpty()) return emptyList()
        val snap = runCatching {
            col(creatorID, tab)
                .orderBy(tab.field, Query.Direction.DESCENDING)
                .limit((limit + 10).toLong())   // room for the owner / banned, filtered below
                .get().await()
        }.getOrNull() ?: return emptyList()
        var out = mutableListOf<LeaderboardEntry>()
        for (d in snap.documents) {
            val m = d.data ?: continue
            val uid = m["userID"] as? String ?: d.id
            if (uid == creatorID || m["isOwner"] == true || m["isBanned"] == true) continue
            val value = (m[tab.field] as? Number)?.toInt() ?: 0
            if (value <= 0 && tab != LeaderboardTab.LEVEL) continue
            out += LeaderboardEntry(
                userID = uid,
                username = (m["username"] as? String)?.takeIf { it.isNotEmpty() }
                    ?: (m["displayName"] as? String ?: "member"),
                value = value,
                level = (m["level"] as? Number)?.toInt(),
                badgeName = badgeName(m),
            )
            if (out.size == limit) break
        }
        // Supporters rows have no level/badge — fill them from the members docs.
        if (tab == LeaderboardTab.SUPPORTERS && out.isNotEmpty()) {
            val members = mutableMapOf<String, Map<String, Any?>>()
            out.map { it.userID }.chunked(30).forEach { chunk ->
                runCatching {
                    col(creatorID, LeaderboardTab.LEVEL).whereIn(FieldPath.documentId(), chunk).get().await()
                }.getOrNull()?.documents?.forEach { d -> d.data?.let { members[d.id] = it } }
            }
            out = out.map { e ->
                val m = members[e.userID] ?: return@map e
                e.copy(level = (m["level"] as? Number)?.toInt(), badgeName = badgeName(m))
            }.toMutableList()
        }
        return out
    }

    /** Your rank and the gap to the person above, from the server when you're past the top list. */
    suspend fun me(tab: LeaderboardTab, creatorID: String, userID: String, top: List<LeaderboardEntry>): LeaderboardMe {
        val i = top.indexOfFirst { it.userID == userID }
        if (i >= 0) {
            val gap = if (i == 0) "You’re #1. Hold it." else gapText(tab, top[i].value, top[i - 1])
            return LeaderboardMe(rank = i + 1, value = top[i].value, gap = gap)
        }
        val notOn = LeaderboardMe(
            rank = null, value = 0,
            gap = if (tab == LeaderboardTab.SUPPORTERS) "Send a gift to get on this board" else "Not on this board yet",
        )
        if (userID.isEmpty() || creatorID.isEmpty() || userID == creatorID) return notOn
        val mineDoc = runCatching { col(creatorID, tab).document(userID).get().await() }.getOrNull()
        val mine = (mineDoc?.get(tab.field) as? Number)?.toInt() ?: 0
        if (mineDoc?.exists() != true || (mine <= 0 && tab != LeaderboardTab.LEVEL)) return notOn

        val ahead = col(creatorID, tab).whereGreaterThan(tab.field, mine)
        val count = runCatching { ahead.count().get(AggregateSource.SERVER).await().count.toInt() }
            .getOrDefault(top.size)
        var gap = "Keep going"
        runCatching {
            ahead.orderBy(tab.field, Query.Direction.ASCENDING).limit(1).get().await().documents.firstOrNull()
        }.getOrNull()?.let { next ->
            val e = LeaderboardEntry(
                userID = next.id,
                username = next.getString("username") ?: "member",
                value = (next.get(tab.field) as? Number)?.toInt() ?: mine,
            )
            gap = gapText(tab, mine, e)
        }
        return LeaderboardMe(rank = count + 1, value = mine, gap = gap)
    }

    private fun gapText(tab: LeaderboardTab, mine: Int, ahead: LeaderboardEntry): String {
        val diff = maxOf(1, ahead.value - mine + 1)
        val unit = when {
            tab == LeaderboardTab.HYPE -> "hype"
            diff == 1 && tab.unit.endsWith("s") -> tab.unit.dropLast(1)
            else -> tab.unit
        }
        return "${"%,d".format(diff)} $unit to pass @${ahead.username}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityLeaderboardView(
    communityID: String,
    creatorName: String,
    memberCount: Int?,
    userID: String,
    initialTab: LeaderboardTab = LeaderboardTab.LEVEL,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }
    val scope = rememberCoroutineScope()
    val levels by SupporterService.shared.levels.collectAsState()
    var tab by remember { mutableStateOf(initialTab) }
    val entries = remember { mutableStateMapOf<LeaderboardTab, List<LeaderboardEntry>>() }
    val me = remember { mutableStateMapOf<LeaderboardTab, LeaderboardMe>() }
    val avatars = remember { mutableStateMapOf<String, String>() }
    var refreshing by remember { mutableStateOf(false) }
    var profileID by remember { mutableStateOf<String?>(null) }
    val openProfile: (String) -> Unit = { profileID = it }

    suspend fun load(t: LeaderboardTab, force: Boolean = false) {
        if (entries[t] != null && !force) return
        val list = LeaderboardService.shared.top(t, communityID)
        entries[t] = list
        me[t] = LeaderboardService.shared.me(t, communityID, userID, list)
        val ids = (list.map { it.userID } + userID).filter { it.isNotEmpty() && it !in avatars }
        if (ids.isNotEmpty()) {
            CommunityHomeService.shared.fetchProfiles(ids).forEach { (id, p) ->
                p.profileImageURL?.let { avatars[id] = it }
            }
        }
    }

    LaunchedEffect(Unit) { SupporterService.shared.loadLevels(communityID) }
    LaunchedEffect(tab) { load(tab) }

    val rings = listOf(LB.gold, LB.magenta, LB.blue)
    val levelOf = { uid: String -> levels[communityID]?.get(uid) }

    Box(Modifier.fillMaxSize().background(LB.bg)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            // Header
            Row(
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(LB.card).clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Leaderboard", fontSize = 20.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Text(
                        memberCount?.let { "$creatorName · ${compact(it)} members" } ?: creatorName,
                        fontSize = 12.sp, color = LB.txt2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Tabs
            Row(
                modifier = Modifier.padding(top = 16.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LeaderboardTab.entries.forEach { t ->
                    val on = t == tab
                    Box(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .then(if (on) Modifier.background(LB.gradient) else Modifier.background(LB.card))
                            .clickable { tab = t }
                            .semantics { if (on) contentDescription = "${t.label}, selected" }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            t.label,
                            fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.Black else FontWeight.SemiBold,
                            color = if (on) Color.White else LB.txt2,
                        )
                    }
                }
            }
            Text(
                tab.blurb(creatorName),
                fontSize = 12.sp, color = LB.txt2,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
            )

            val list = entries[tab]
            when {
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LB.blueText)
                }
                list.isEmpty() -> EmptyBoard(tab)
                else -> PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = {
                        scope.launch {
                            refreshing = true
                            load(tab, force = true)
                            refreshing = false
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 110.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item(key = "podium") { Podium(list.take(3), tab, rings, avatars, levelOf, openProfile) }
                        itemsIndexed(list.drop(3), key = { _, e -> e.userID }) { i, e ->
                            BoardRow(i + 4, e, mine = e.userID == userID, tab, avatars[e.userID], levelOf(e.userID), openProfile)
                        }
                    }
                }
            }
        }
        me[tab]?.let { m ->
            MeBar(m, tab, avatars[userID], modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        com.stitchsocial.club.live.ProfileOverlay(profileID) { profileID = null }
    }
}

@Composable
private fun Podium(
    top: List<LeaderboardEntry>,
    tab: LeaderboardTab,
    rings: List<Color>,
    avatars: Map<String, String>,
    levelOf: (String) -> com.stitchsocial.club.live.SupporterLevel?,
    onUser: (String) -> Unit,
) {
    val order = listOf(1, 0, 2).filter { it < top.size }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        order.forEach { i ->
            val e = top[i]
            val size = if (i == 0) 84.dp else 66.dp
            Column(
                modifier = Modifier.weight(1f).clickable { onUser(e.userID) }.semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (i == 0) CrownGlyph(22.dp)
                Box(contentAlignment = Alignment.BottomCenter) {
                    Box(
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .then(if (i == 0) Modifier.shadow(14.dp, CircleShape, ambientColor = LB.gold, spotColor = LB.gold) else Modifier)
                            .size(size + 12.dp)
                            .clip(CircleShape)
                            .background(rings[i])
                            .padding(3.dp)
                            .clip(CircleShape)
                            .background(LB.bg)
                            .padding(3.dp),
                    ) {
                        BoardAvatar(avatars[e.userID], e.username, size, LB.card)
                    }
                    Text(
                        "${i + 1}",
                        fontSize = 11.sp, fontWeight = FontWeight.Black, color = LB.bg,
                        modifier = Modifier
                            .border(2.dp, LB.bg, CircleShape)
                            .clip(CircleShape)
                            .background(rings[i])
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    "@${e.username}",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                levelOf(e.userID)?.let { SupporterBadge(it) }
                Stat(e.value, tab, 14.sp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(if (i == 0) 34.dp else if (i == 1) 22.dp else 14.dp)
                        .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                        .background(Brush.verticalGradient(listOf(rings[i].copy(alpha = 0.2f), Color.Transparent)))
                )
            }
        }
    }
}

@Composable
private fun BoardRow(
    rank: Int,
    e: LeaderboardEntry,
    mine: Boolean,
    tab: LeaderboardTab,
    avatar: String?,
    supporter: com.stitchsocial.club.live.SupporterLevel?,
    onUser: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onUser(e.userID) }
            .background(if (mine) LB.blue.copy(alpha = 0.12f) else LB.card)
            .border(1.dp, if (mine) LB.blue.copy(alpha = 0.45f) else Color.Transparent, RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) {}
            .padding(top = 10.dp, bottom = 10.dp, start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
            Text("$rank", fontSize = 14.sp, fontWeight = FontWeight.Black, color = LB.txt3)
        }
        BoardAvatar(avatar, e.username, 42.dp, LB.card)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (mine) "@you" else "@${e.username}",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                supporter?.let { SupporterBadge(it) }
            }
            val sub = listOfNotNull(e.level?.let { "Lv $it" }, e.badgeName).joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(sub, fontSize = 12.sp, color = LB.txt2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Stat(e.value, tab, 15.sp)
    }
}

@Composable
private fun Stat(v: Int, tab: LeaderboardTab, size: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (tab == LeaderboardTab.SUPPORTERS) {
            Image(painterResource(R.drawable.ic_notif_hype_coin), contentDescription = null, modifier = Modifier.size(13.dp))
        }
        Text(tab.format(v), fontSize = size, fontWeight = FontWeight.Black, color = tab.color)
    }
}

@Composable
private fun MeBar(m: LeaderboardMe, tab: LeaderboardTab, avatar: String?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
            .fillMaxWidth()
            .shadow(15.dp, RoundedCornerShape(20.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(20.dp))
            .background(LB.card)
            .border(1.dp, LB.blue.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(m.rank?.let { "#$it" } ?: "–", fontSize = 15.sp, fontWeight = FontWeight.Black, color = LB.blueText)
        BoardAvatar(avatar, "You", 40.dp, LB.magenta)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("You", fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text(m.gap, fontSize = 12.sp, color = LB.txt2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (m.rank != null) Stat(m.value, tab, 15.sp)
    }
}

@Composable
private fun EmptyBoard(tab: LeaderboardTab) {
    Column(
        modifier = Modifier.fillMaxSize().padding(bottom = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Icon(
            if (tab == LeaderboardTab.SUPPORTERS) Icons.Default.CardGiftcard else Icons.Default.EmojiEvents,
            contentDescription = null, tint = LB.txt2, modifier = Modifier.size(32.dp),
        )
        Text("No one here yet", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(
            if (tab == LeaderboardTab.SUPPORTERS) "Gifts and tips put people on this board." else "Be the first.",
            fontSize = 13.sp, color = LB.txt2,
        )
    }
}

@Composable
private fun BoardAvatar(url: String?, name: String, size: Dp, fill: Color) {
    if (!url.isNullOrBlank()) {
        AsyncImage(
            model = url, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape).background(fill),
        )
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            Text(
                name.trim().removePrefix("@").take(1).uppercase().ifEmpty { "?" },
                fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Black, color = Color.White,
            )
        }
    }
}

private fun compact(n: Int): String =
    if (n >= 1000) "%.1fK".format(n / 1000.0).replace(".0K", "K") else "$n"
