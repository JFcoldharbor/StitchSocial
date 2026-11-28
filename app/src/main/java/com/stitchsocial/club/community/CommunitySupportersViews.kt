package com.stitchsocial.club.community

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.stitchsocial.club.live.GiftArt
import com.stitchsocial.club.live.HallOfFameEntry
import com.stitchsocial.club.live.LegendBadge
import com.stitchsocial.club.live.LiveGift
import com.stitchsocial.club.live.SupporterBadge
import com.stitchsocial.club.live.SupporterLevel
import com.stitchsocial.club.live.SupporterRow
import com.stitchsocial.club.live.SupporterService
import com.stitchsocial.club.live.SupportingRow
import com.stitchsocial.club.live.StreamHonor
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Icon
import java.text.SimpleDateFormat
import java.util.Locale

// ─────────────────────────────────────────────────────────────────────────────
// Gift status outside the stream: supporter badges next to names in a
// creator's community, the community's Hall of Fame and Top Supporters, and
// the Legend badges + "Supporter of" list on a profile. All server-written
// (gifts.js); see SupporterService in live/LiveGifts.kt. Mirrors iOS
// CommunitySupportersViews.swift.
// ─────────────────────────────────────────────────────────────────────────────

private val Gold = Color(0xFFFFC83D)
private val GoldPale = Color(0xFFFFE8A8)
private val Card = Color(0xFF1C1C26)

/** Bronze/Silver/Gold/Platinum next to a name, inside [creatorID]'s community. */
@Composable
fun CommunitySupporterBadge(userID: String, creatorID: String) {
    val levels by SupporterService.shared.levels.collectAsState()
    LaunchedEffect(creatorID) { SupporterService.shared.loadLevels(creatorID) }
    levels[creatorID]?.get(userID)?.let { SupporterBadge(it) }
}

/** Community home: the Legends wall, then Top Supporters. Hidden until there's something to show. */
@Composable
fun CommunitySupportersSection(creatorID: String, onOpenSupporters: (() -> Unit)? = null) {
    var legends by remember(creatorID) { mutableStateOf<List<HallOfFameEntry>>(emptyList()) }
    var top by remember(creatorID) { mutableStateOf<List<SupporterRow>>(emptyList()) }
    LaunchedEffect(creatorID) {
        legends = SupporterService.shared.hallOfFame(creatorID)
        top = SupporterService.shared.topSupporters(creatorID).filter { it.lifetimeCoins > 0 }
        SupporterService.shared.loadLevels(creatorID)
    }
    if (legends.isEmpty() && top.isEmpty()) return
    val dateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }
    var profileID by remember { mutableStateOf<String?>(null) }
    com.stitchsocial.club.live.ProfileOverlay(profileID) { profileID = null }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (legends.isNotEmpty()) {
            SectionHeading("Hall of Fame")
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                legends.forEach { e ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.2f), Gold.copy(alpha = 0.04f))))
                            .border(1.dp, Gold.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                            .clickable { profileID = e.userID }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val isStream = e.kind == "stream"
                        if (isStream) {
                            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Sensors, contentDescription = null, tint = Gold, modifier = Modifier.size(26.dp))
                            }
                        } else {
                            GiftArt(LiveGift.find(e.giftID), size = 44.dp)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                if (isStream) "Legendary live" else "@${e.username}",
                                fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color.White, maxLines = 1,
                            )
                            Text(
                                "${if (isStream) "%,d coins".format(e.coins) else e.name} · ${dateFmt.format(e.at)}",
                                fontSize = 12.sp, color = GoldPale, maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (top.isNotEmpty()) {
            SectionHeading("Top supporters", onSeeAll = onOpenSupporters)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                top.forEach { s ->
                    Column(
                        modifier = Modifier
                            .width(88.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.04f))
                            .clickable { profileID = s.userID }
                            .padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .border(2.5.dp, ringColor(s.level), CircleShape)
                                .padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Avatar(s.profileImageURL, s.username, 46.dp)
                        }
                        Text(
                            "@${s.username}",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        s.level?.let { SupporterBadge(it) }
                    }
                }
            }
        }
    }
}

/** Profile: permanent Legend badges, then each creator they support at Bronze or above. */
@Composable
fun ProfileGiftStatusSection(userID: String, modifier: Modifier = Modifier) {
    var badges by remember(userID) { mutableStateOf<List<LegendBadge>>(emptyList()) }
    var supporting by remember(userID) { mutableStateOf<List<SupportingRow>>(emptyList()) }
    var honors by remember(userID) { mutableStateOf<List<StreamHonor>>(emptyList()) }
    LaunchedEffect(userID) {
        badges = SupporterService.shared.legendBadges(userID)
        honors = SupporterService.shared.streamHonors(userID)
        supporting = SupporterService.shared.supporting(userID)
    }
    if (badges.isEmpty() && honors.isEmpty() && supporting.isEmpty()) return
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    var profileID by remember { mutableStateOf<String?>(null) }
    com.stitchsocial.club.live.ProfileOverlay(profileID) { profileID = null }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        badges.forEach { b ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.2f), Gold.copy(alpha = 0.04f))))
                    .border(1.dp, Gold.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .clickable { profileID = b.creatorID }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GiftArt(LiveGift.find(b.giftID), size = 44.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Legend of @${b.creatorUsername}" + if (b.count > 1) " ×${b.count}" else "",
                        fontSize = 14.sp, fontWeight = FontWeight.Black, color = GoldPale,
                    )
                    Text("Sent ${b.name} · ${dateFmt.format(b.lastAt)}", fontSize = 12.sp, color = Color(0xFFC7C7C7))
                }
            }
        }
        honors.forEach { h ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .clickable { profileID = h.creatorID }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(44.dp).clip(CircleShape).background(Gold.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = Gold, modifier = Modifier.size(22.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Legendary Stream", fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Text(
                        "Was there with @${h.creatorUsername} · ${dateFmt.format(h.at)}",
                        fontSize = 12.sp, color = Color(0xFFC7C7C7),
                    )
                }
            }
        }
        if (supporting.isNotEmpty()) {
            Text(
                "SUPPORTER OF",
                fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp,
                color = Color(0xFFA8A8A8),
                modifier = Modifier.padding(top = if (badges.isEmpty() && honors.isEmpty()) 0.dp else 6.dp),
            )
            supporting.forEach { s ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .clickable { profileID = s.creatorID }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Avatar(s.creatorImageURL, s.creatorUsername, 32.dp)
                    Text(
                        "@${s.creatorUsername}",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    s.level?.let { SupporterBadge(it, small = false) }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String, onSeeAll: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Black, color = Color.White, modifier = Modifier.weight(1f))
        if (onSeeAll != null) {
            Text(
                "See all",
                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF66B3FF),
                modifier = Modifier.clickable { onSeeAll() },
            )
        }
    }
}

@Composable
private fun Avatar(url: String, name: String, size: Dp) {
    if (url.isNotBlank()) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape).background(Card),
        )
    } else {
        Box(
            modifier = Modifier.size(size).clip(CircleShape).background(Card),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trim().removePrefix("@").take(1).uppercase().ifEmpty { "?" },
                fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Black, color = Color.White,
            )
        }
    }
}

private fun ringColor(level: SupporterLevel?): Color = when (level) {
    SupporterLevel.PLATINUM -> Color.Cyan
    SupporterLevel.GOLD -> Gold
    SupporterLevel.SILVER -> Color(0xFFCCCCCC)
    SupporterLevel.BRONZE -> Color(0xFFCD8B4E)
    null -> Color.Transparent
}
