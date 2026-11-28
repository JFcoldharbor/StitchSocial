/*
 * DashView.kt - HOME'S SECOND SURFACE
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * Layer 8: Views — the other half of the FRIENDS / DASH toggle.
 *
 * Everything here already existed as a service with nowhere to be seen: the
 * streak, the next event you said you'd go to, the communities you're in, who's
 * live. Dash is a reading of state the app already keeps, not a new system — no
 * section invents data, and a section whose data isn't there does not render at
 * all rather than showing an empty frame.
 *
 * FRIENDS is untouched. The feed, its overlay and the action row are exactly as
 * they ship.
 *
 * Full parity with the iOS surface, badge strip included. Both of its
 * destinations exist here — BadgePageView and RankSheetView — and are the same
 * ones ProfileView opens, so a badge page reached from Dash and one reached from
 * a profile are the same screen.
 */

package com.stitchsocial.club.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import coil.compose.AsyncImage
import com.stitchsocial.club.R
import com.stitchsocial.club.community.CommunityListItem
import com.stitchsocial.club.community.CommunityService
import com.stitchsocial.club.events.EventsViewModel
import com.stitchsocial.club.events.StitchEventEntity
import com.stitchsocial.club.foundation.BasicUserInfo
import com.stitchsocial.club.foundation.UserTier
import com.stitchsocial.club.foundation.BadgeCatalog
import com.stitchsocial.club.foundation.EarnedBadge
import com.stitchsocial.club.services.BadgeService
import com.stitchsocial.club.services.SubscriptionService
import com.stitchsocial.club.services.StreakService
import com.stitchsocial.club.services.UserService
import com.stitchsocial.club.ui.theme.StitchColors
import com.stitchsocial.club.ui.theme.color
import com.stitchsocial.club.services.HypeCoinCoordinator
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext

/**
 * The two accents this surface borrows from Discovery. They're private there, so
 * they're named once here rather than reached for across files — and named, so a
 * third copy is obvious the next time someone needs them.
 */
object DashPalette {
    /** Discovery's section-action cyan. */
    val cyan = Color(0xFF22D3EE)
    /** The selected-tab underline; the same value as the category rail's accent. */
    val railAccent = Color(0xFFC9B6E8)
    /** Read out of the hype coin artwork itself, so the chip behind the coin is
     *  the coin's own gold rather than a guess. */
    val coinGold = Color(0xFFCC8800)
}

@Composable
fun DashView(
    userID: String,
    /** Opens the recorder. Passed down rather than broadcast — posting is what
     *  keeps a streak alive, so the streak tile is the one thing here that leads
     *  straight to it. */
    onCreate: () -> Unit = {},
    /**
     * "All events" and "See all". Null means the caller has nowhere to send
     * them, and the section header then renders no action at all rather than a
     * link that does nothing.
     */
    onOpenEvents: (() -> Unit)? = null,
    onOpenCommunities: (() -> Unit)? = null,
    onOpenEvent: ((StitchEventEntity) -> Unit)? = null,
    /** Opens the recorder stitching onto a holiday card (the top button). */
    navigationCoordinator: com.stitchsocial.club.coordination.NavigationCoordinator? = null,
    /**
     * Opens a community on the app's main route. That route is wired to the
     * recorder (record + Stitch) and survives it: the recorder unmounts the
     * tab, which would take a community opened inside Dash with it. Dash's own
     * copy (below) had no recorder at all, so Stitch on a post did nothing.
     */
    onShowCommunity: ((CommunityListItem) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val occasionScope = rememberCoroutineScope()
    LaunchedEffect(userID) { com.stitchsocial.club.occasion.OccasionCenter.refresh(userID) }
    val context = LocalContext.current
    val eventsVM: EventsViewModel = viewModel()
    val streak = StreakService.shared

    val streakDays by streak.current.collectAsState()
    val streakLongest by streak.longest.collectAsState()
    val liveEvents by eventsVM.liveEvents.collectAsState()
    val upcomingEvents by eventsVM.upcomingEvents.collectAsState()

    var communities by remember { mutableStateOf<List<CommunityListItem>>(emptyList()) }
    var suggested by remember { mutableStateOf<List<CommunityListItem>>(emptyList()) }
    // Artist pages you follow; when there are none, the ones you could.
    var artists by remember { mutableStateOf<List<com.stitchsocial.club.landing.Landing>>(emptyList()) }
    var followsArtists by remember { mutableStateOf(false) }
    var showingMusic by remember { mutableStateOf(false) }
    // Following from an artist's page should show up here on the way back.
    val pageUp = com.stitchsocial.club.landing.LandingPresenter.screen.value != null
    // Following or unfollowing Stitch Picks reads the list again.
    val picksFollowChanges by com.stitchsocial.club.landing.PicksDash.followChanges.collectAsState()
    // Whether this user follows the Stitch Picks account, from the same list as the artists.
    var followsPicks by remember(userID) { mutableStateOf(false) }
    LaunchedEffect(userID, pageUp, picksFollowChanges) {
        if (pageUp) return@LaunchedEffect
        val following = UserService(context).getFollowingIDs(userID).toSet()
        followsPicks = com.stitchsocial.club.landing.PicksDash.accountID in following
        val pages = com.stitchsocial.club.landing.LandingService.artistPages()
        val followed = pages.filter { it.businessID in following }
        followsArtists = followed.isNotEmpty()
        artists = followed.ifEmpty { pages.take(10) }
    }
    // Tonight on Stitch Picks, for the cover: everyone but teens. Anyone who doesn't
    // follow the show yet sees it as an invite. Read again each time Dash comes back.
    val isPicksAccount = !com.stitchsocial.club.services.TeenSafety.viewerIsTeen
    val picksInvite = !followsPicks && userID != com.stitchsocial.club.foundation.SpecialUsersConfig.FOUNDER_UID
    var picksPage by remember { mutableStateOf(com.stitchsocial.club.landing.PicksDash.last) }
    var picksFailed by remember { mutableStateOf(false) }
    LaunchedEffect(userID, pageUp, isPicksAccount) {
        if (!isPicksAccount || pageUp) return@LaunchedEffect
        val loaded = com.stitchsocial.club.landing.PicksDash.load()
        ensureActive()
        if (loaded != null) picksPage = loaded
        picksFailed = loaded == null && picksPage == null
    }
    var user by remember { mutableStateOf<BasicUserInfo?>(null) }
    var subscriberCount by remember { mutableStateOf(0) }

    var showingRank by remember { mutableStateOf(false) }
    var showingBadges by remember { mutableStateOf(false) }

    // "See all" communities. Community left Discover's rail (iOS parity), so
    // Dash is where the full list lives — presented here, as iOS DashView does,
    // unless the caller routes it somewhere else.
    var showingCommunities by remember { mutableStateOf(false) }
    val openCommunities: () -> Unit = onOpenCommunities ?: { showingCommunities = true }

    // The service keeps a live listener, so a badge awarded while Dash is open
    // appears without a refresh.
    val badgeService = remember { BadgeService.shared }
    val earnedByUser by badgeService.earnedByUser.collectAsState()

    /**
     * Pinned first, then newest. Pinned is the creator saying "this is the one I
     * want seen", and on a strip that only shows a handful that intent has to win
     * over recency.
     */
    val badges = remember(earnedByUser, userID) {
        earnedByUser[userID].orEmpty().sortedWith(
            compareByDescending<EarnedBadge> { it.isPinned }.thenByDescending { it.earnedAt }
        )
    }

    /**
     * The community a card opened, and whether it was opened to watch. Intent
     * rides IN the item rather than beside it in a second flag — a flag plus a
     * stashed id that must agree is how you end up opening whatever you opened
     * last.
     */
    data class CommunityRoute(val item: CommunityListItem, val joinLive: Boolean)
    var openCommunityLocal by remember { mutableStateOf<CommunityRoute?>(null) }
    // Browsing goes to the main route; joining a live (and any caller without
    // the main route) stays on Dash's own copy, which handles auto-join.
    fun openCommunityRoute(route: CommunityRoute) {
        val main = onShowCommunity
        if (!route.joinLive && main != null) main(route.item) else openCommunityLocal = route
    }

    /** The next thing on the calendar: live first, then the soonest upcoming. */
    val nextEvent: StitchEventEntity? = liveEvents.firstOrNull()
        ?: upcomingEvents.minByOrNull { it.doorsAt }

    // Who is live RIGHT NOW, from a listener — null until it first answers.
    // `communities` is a one-time load, so its live flags froze at whatever
    // they were when Dash opened. A creator who restarted (Aria starts a new
    // stream each time) or went live afterwards never appeared in LIVE NOW,
    // so a viewer who left the stream came back to Dash with no way in.
    var liveIDs by remember { mutableStateOf<Set<String>?>(null) }
    DisposableEffect(Unit) {
        val reg = com.google.firebase.firestore.FirebaseFirestore.getInstance("stitchfin")
            .collection("communities")
            .whereEqualTo("isCreatorLive", true)
            .limit(200)
            .addSnapshotListener { snap, _ ->
                if (snap != null) liveIDs = snap.documents.map { it.id }.toSet()
            }
        onDispose { reg.remove() }
    }
    LaunchedEffect(liveIDs) {
        val ids = liveIDs ?: return@LaunchedEffect
        if (communities.any { it.isCreatorLive != (it.id in ids) }) {
            communities = communities.map { it.copy(isCreatorLive = it.id in ids) }
        }
    }

    val liveCommunities = communities.filter { it.isCreatorLive }

    LaunchedEffect(userID) {
        streak.load()
        eventsVM.load()

        runCatching { CommunityService.shared.fetchMyCommunities(userID) }
            .getOrNull()
            ?.let { list ->
                val ids = liveIDs
                communities = list.sortedByDescending { it.lastActivityAt }
                    .map { if (ids == null) it else it.copy(isCreatorLive = it.id in ids) }
            }

        // Only when there's nothing of your own to show. fetchAllCommunities is
        // already ordered by memberCount and cached, so the busiest rooms come
        // first and this costs one read.
        if (communities.isEmpty()) {
            runCatching { CommunityService.shared.fetchAllCommunities() }
                .getOrNull()
                ?.let { all -> suggested = all.take(10) }
        }

        runCatching { UserService(context).getUserProfile(userID) }
            .getOrNull()
            ?.let { user = it }

        badgeService.listenForBadges(userID)

        // Only shown once it means something — see the header.
        runCatching { SubscriptionService.shared.fetchCreatorPlan(userID) }
            .getOrNull()
            ?.let { subscriberCount = it.subscriberCount }
    }

    val tier = user?.tier ?: UserTier.ROOKIE

    Box(
        modifier = modifier
            .fillMaxSize()
            // Flat black is what made this read as unfinished — every card on the
            // same dead ground. A single wash of brand colour at the top, falling
            // to black well before the fold, gives the surface a direction to
            // start from. Anchored to the top because that's where the greeting
            // is: the light is behind the person.
            .background(
                Brush.verticalGradient(
                    0.0f to StitchColors.primary.copy(alpha = 0.16f),
                    0.25f to DashPalette.railAccent.copy(alpha = 0.05f),
                    0.5f to Color.Black,
                    1.0f to Color.Black
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // Clears the FRIENDS / DASH tabs layered above this. Dash scrolls
                // under them, so the first card starts below where they sit:
                // 22dp offset + the label and its underline, plus breathing room.
                .padding(top = 74.dp + com.stitchsocial.club.landing.MusicSession.homeTabsShift()),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            DashHeader(
                displayName = user?.let { it.displayName.ifBlank { it.username } } ?: "",
                avatarURL = user?.profileImageURL,
                tier = tier,
                subscriberCount = subscriberCount
            )

            // Your birthday week's card, else the running holiday's prompt,
            // else a holiday coming up in the next two weeks; nothing on
            // ordinary days.
            com.stitchsocial.club.occasion.OccasionCenter.state?.button?.let { button ->
                com.stitchsocial.club.occasion.OccasionDashButton(
                    button = button,
                    onTap = {
                        occasionScope.launch {
                            com.stitchsocial.club.occasion.tapOccasionButton(button, navigationCoordinator)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            // Streak and tier as a pair, and both always render — including at
            // zero. Hiding the streak card at zero left the tier tile alone at
            // half width looking like a layout bug, and hid the one card that
            // tells a new user a streak is a thing they could have.
            DashStatRow(
                streakDays = streakDays,
                longest = streakLongest,
                isAtRisk = streak.isAtRisk,
                hoursUntilBreak = streak.hoursUntilBreak,
                requirement = streak.todayRequirementLabel,
                daysToNextWeek = streak.daysToNextTier,
                tier = tier,
                clout = user?.clout ?: 0,
                onCreate = onCreate,
                onTierTap = { if (user != null) showingRank = true }
            )

            // Under the stats, because a badge is the RESULT of the things those
            // two measure. Hidden when there are none rather than showing an empty
            // rack: unlike tier and streak, a badge has no meaningful zero state —
            // "no badges" teaches nothing, where "0 day streak, post to start" does.
            if (badges.isNotEmpty()) {
                DashBadges(
                    badges = badges,
                    onSeeAll = if (badges.size > 6) ({ showingBadges = true }) else null
                )
            }

            nextEvent?.let { event ->
                DashNextUp(
                    event = event,
                    isGoing = eventsVM.rsvpStatus(event.id) != null,
                    onOpenEvents = onOpenEvents,
                    onOpenEvent = onOpenEvent
                )
            }

            // Stitch Picks, for James Fortune's account and the show's followers. For
            // James it works while the page is paused, the only way in besides its link.
            if (isPicksAccount) {
                DashPicksCover(
                    page = picksPage,
                    failed = picksFailed,
                    invited = picksInvite,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            if (artists.isNotEmpty()) {
                DashMusic(
                    artists = artists,
                    title = if (followsArtists) "MUSIC" else "ARTISTS TO FOLLOW",
                    onSeeAll = { showingMusic = true }
                )
            }

            // A new account is in no communities, has no streak and has no next
            // event, so every other section is hidden and Dash renders as a
            // greeting over empty space. Suggestions aren't a nicety here — on
            // day one they're the only content the surface has.
            if (communities.isNotEmpty()) {
                DashCommunities(
                    communities = communities,
                    onOpenCommunities = openCommunities,
                    onTap = { openCommunityRoute(CommunityRoute(it, joinLive = false)) }
                )
            } else if (suggested.isNotEmpty()) {
                DashSuggested(
                    suggested = suggested,
                    onOpenCommunities = openCommunities,
                    onTap = { openCommunityRoute(CommunityRoute(it, joinLive = false)) }
                )
            }

            if (liveCommunities.isNotEmpty()) {
                DashLiveNow(
                    live = liveCommunities,
                    // This row says LIVE, so it joins the stream. Opening the
                    // community page from here answers a different question than
                    // the one the avatar asks.
                    onTap = { openCommunityRoute(CommunityRoute(it, joinLive = true)) }
                )
            }

            // Deliberately no "Friends are going". It needs event attendance
            // crossed with the follow graph, and that index doesn't exist — a
            // section that can only ever be empty is worse than no section.

            Spacer(Modifier.height(90.dp))   // clear the dipped tab bar
        }
    }

    if (showingMusic) {
        Box(Modifier.fillMaxSize()) {
            com.stitchsocial.club.landing.MusicBrowseView(onClose = { showingMusic = false })
        }
    }

    if (showingCommunities) {
        // Full screen: the tab bar steps aside while the list is up.
        DisposableEffect(Unit) {
            com.stitchsocial.club.foundation.FullScreenSurfaceState.set(true)
            onDispose { com.stitchsocial.club.foundation.FullScreenSurfaceState.clear() }
        }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            CommunityListView(
                userID = userID,
                onShowCommunity = { openCommunityRoute(CommunityRoute(it, joinLive = false)) },
                onClose = { showingCommunities = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // The same screen CommunityListView opens for a tapped row, so a community
    // reached from Dash and one reached from the list are the same view with the
    // same state. By item, not a flag plus a stashed id.
    openCommunityLocal?.let { route ->
        // A community is a full-screen takeover: the bottom tab bar and Home's
        // FRIENDS/DASH tabs step aside (they drew over it and over its
        // leaderboard). On close, the list underneath may still want it hidden.
        DisposableEffect(Unit) {
            com.stitchsocial.club.foundation.FullScreenSurfaceState.set(true)
            onDispose { com.stitchsocial.club.foundation.FullScreenSurfaceState.set(showingCommunities) }
        }
        CommunityDetailV2View(
            userID = userID,
            communityID = route.item.id,
            communityItem = route.item,
            autoJoinLive = route.joinLive,
            onDismiss = { openCommunityLocal = null }
        )
    }

    // The rank sheet already explains the perks and the ladder — the tier tile is
    // a summary of it, not a second copy.
    if (showingRank) {
        user?.let { u ->
            RankSheetView(
                user = u,
                followerCount = u.followerCount ?: 0,
                isOwnProfile = true,
                onDismiss = { showingRank = false }
            )
        }
    }

    if (showingBadges) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            // The same partial stats ProfileView passes — hypes, threads and
            // engagementRate go in as zero there too, so progress toward UNEARNED
            // badges is understated on both surfaces. Earned badges, which is what
            // the strip is about, render correctly.
            BadgePageView(
                userID = userID,
                isOwner = true,
                stats = com.stitchsocial.club.services.RealUserStats(
                    clout = user?.clout ?: 0,
                    followers = user?.followerCount ?: 0,
                    posts = 0
                ),
                xp = user?.clout ?: 0,
                tierRaw = tier.rawValue,
                onDismiss = { showingBadges = false }
            )
        }
    }
}

// ─────────────────────────────────────────────
// MARK: - Badges
// ─────────────────────────────────────────────

/**
 * A strip of what has actually been earned.
 *
 * Reuses BadgeService's cache and BadgeArtwork's own rendering — no second source
 * of truth for what a badge looks like, and no extra read: the service already
 * listens, so this updates the moment one is awarded.
 */
@Composable
private fun DashBadges(
    badges: List<EarnedBadge>,
    onSeeAll: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DashSectionHeader("BADGES", action = onSeeAll?.let { "See all" }, onAction = onSeeAll)

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            badges.take(12).forEach { badge ->
                val def = BadgeCatalog.find(badge.id) ?: return@forEach
                Column(
                    modifier = Modifier.width(58.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box {
                        BadgeArtwork(definition = def, size = 52)
                        // A NEW badge is the one thing here worth interrupting
                        // for, so it gets the only accent on the strip.
                        if (badge.isNew) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(StitchColors.primary)
                                    .border(1.5.dp, Color.Black, CircleShape)
                            )
                        }
                    }
                    Text(
                        def.name,
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────
// MARK: - Header
// ─────────────────────────────────────────────

@Composable
private fun DashHeader(
    displayName: String,
    avatarURL: String?,
    tier: UserTier,
    subscriberCount: Int
) {
    val coinBalance by HypeCoinCoordinator.getInstance(LocalContext.current).balance.collectAsState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The real avatar, with the initial as the fallback rather than the
        // default. A greeting carrying a grey circle with a letter in it reads
        // as a placeholder even when everything behind it loaded fine.
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f))
                // A ring in the tier's own colour, which ties the person at the
                // top to the tier tile below without repeating a label.
                .border(2.dp, tier.color.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                displayName.take(1).uppercase(),
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            if (!avatarURL.isNullOrBlank()) {
                AsyncImage(
                    model = avatarURL,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                if (displayName.isBlank()) "Hi" else "Hi, $displayName",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Only once it means something — "0 subscribers" on your own home
            // screen is a worse greeting than none.
            if (subscriberCount > 0) {
                Text(
                    "$subscriberCount subscriber${if (subscriberCount == 1) "" else "s"}",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
        }

        coinBalance?.let { balance ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(DashPalette.coinGold.copy(alpha = 0.15f))
                    .border(1.dp, DashPalette.coinGold.copy(alpha = 0.38f), RoundedCornerShape(50))
                    .padding(start = 7.dp, end = 11.dp, top = 5.dp, bottom = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The real coin, not a stand-in glyph — it keeps its own gold and
                // flame rather than being flattened to a tint.
                Image(
                    painter = painterResource(id = R.drawable.ic_notif_hype_coin),
                    contentDescription = "Hype coins",
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    "${balance.availableCoins}",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}

// ─────────────────────────────────────────────
// MARK: - Stat row
// ─────────────────────────────────────────────

/**
 * Streak and tier, side by side.
 *
 * Stacked full-width they read as a list of alerts — two rows of the same shape,
 * one after the other. Side by side they read as a dashboard, which is what this
 * surface is. The layout inside each had to change for it: at half the screen
 * there's no room for a circle beside "1,240 to Rising" and a bar, so the tiles
 * are vertical — mark on top, the number that matters, then the line explaining it.
 */
@Composable
private fun DashStatRow(
    streakDays: Int,
    longest: Int,
    isAtRisk: Boolean,
    hoursUntilBreak: Int,
    requirement: String,
    daysToNextWeek: Int?,
    tier: UserTier,
    clout: Int,
    onCreate: () -> Unit,
    onTierTap: () -> Unit
) {
    val live = streakDays > 0
    val streakTint = if (live) DashStreakOrange else Color.White.copy(alpha = 0.35f)
    // Streak weeks: the daily bar rises every 7 days (StreakService), so the
    // tile shows where you are in this one. Today's segment is open until it's
    // secured.
    val week = if (live) (streakDays - 1) / 7 + 1 else 1
    val doneThisWeek = if (live) (streakDays - 1) % 7 + 1 else 0

    val nextTier = tier.nextTier
    val cloutNeeded = nextTier?.cloutRange?.first?.minus(clout)?.coerceAtLeast(0) ?: 0
    val progress = if (nextTier != null) {
        val start = tier.cloutRange.first
        val end = nextTier.cloutRange.first
        if (end > start) ((clout - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f) else 1f
    } else 1f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Tapping opens the recorder, because posting is the thing that keeps a
        // streak alive.
        DashStatTile(
            tint = streakTint,
            value = "$streakDays",
            valueSuffix = if (streakDays == 1) "day" else "days",
            caption = when {
                !live -> "Hype or post to start"
                isAtRisk -> "${hoursUntilBreak}h left · $requirement"
                daysToNextWeek != null -> "Secured · week ${week + 1} in ${daysToNextWeek}d"
                else -> "Secured · best ${maxOf(longest, streakDays)}"
            },
            emphasised = live && isAtRisk,
            modifier = Modifier.weight(1f).clickable { onCreate() },
            mark = { DashStreakFlame(live, week) }
        ) {
            Row(
                modifier = Modifier.padding(top = 7.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                for (i in 0 until 7) {
                    val today = live && isAtRisk && i == doneThisWeek
                    Box(
                        Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (i < doneThisWeek) streakTint else Color.White.copy(alpha = 0.10f))
                            .border(1.dp, if (today) streakTint else Color.Transparent, RoundedCornerShape(50))
                    )
                }
            }
        }

        DashStatTile(
            tint = tier.color,
            value = tier.displayName,
            valueSuffix = null,
            // Leads with the GAP, not the percentage. Clout bands are wide, so a
            // fill that hasn't visibly moved in a week reads as a verdict.
            // "1,240 to Rising" is a target; "12%" is a score.
            caption = nextTier?.let { "$cloutNeeded to ${it.displayName}" } ?: "Top tier",
            emphasised = false,
            modifier = Modifier.weight(1f).clickable { onTierTap() },
            // The tier's crest — the one the rank sheet opens on. Founder's
            // is the crest above the ladder.
            mark = { DashTierCrest(tier) }
        ) {
            // The bar supports the number rather than replacing it.
            if (nextTier != null) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.10f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(tier.color)
                    )
                }
            }
        }
    }
}

/**
 * One tile. Shared so the pair can't drift apart in height or treatment — two
 * dashboard tiles that don't match are worse than one wide card.
 */
@Composable
private fun DashStatTile(
    tint: Color,
    value: String,
    valueSuffix: String?,
    caption: String,
    emphasised: Boolean,
    modifier: Modifier = Modifier,
    mark: @Composable () -> Unit,
    footer: @Composable () -> Unit = {}
) {
    Column(
        modifier = modifier
            .heightIn(min = 200.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = if (emphasised) 0.18f else 0.10f),
                        tint.copy(alpha = 0.03f)
                    )
                )
            )
            .border(
                1.dp,
                tint.copy(alpha = if (emphasised) 0.32f else 0.16f),
                RoundedCornerShape(16.dp)
            )
            .padding(13.dp)
    ) {
        // The mark is the tile's picture: big, and centred over the text.
        Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) { mark() }

        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            valueSuffix?.let {
                Text(
                    " $it",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Text(
            caption,
            color = Color.White.copy(alpha = 0.58f),
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp)
        )

        footer()
    }
}

/** The flame's own orange — a streak is fire, not the brand pink. */
private val DashStreakOrange = Color(0xFFFF8C29)

/**
 * A flame that grows with the streak week, with the week on a chip once there
 * is one — a lit fire you're keeping rather than an empty circle.
 */
@Composable
private fun DashStreakFlame(live: Boolean, week: Int) {
    Box(Modifier.size(100.dp)) {
        Text(
            "🔥",
            fontSize = if (live) (62 + (minOf(week, 4) - 1) * 5).sp else 60.sp,
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer { alpha = if (live) 1f else 0.35f }
        )
        if (live) {
            Text(
                "W$week",
                color = Color.Black,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(DashStreakOrange)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

private val dashCrests = listOf(
    R.drawable.rank_1, R.drawable.rank_2, R.drawable.rank_3, R.drawable.rank_4,
    R.drawable.rank_5, R.drawable.rank_6, R.drawable.rank_7, R.drawable.rank_8,
    R.drawable.rank_9, R.drawable.rank_10
)
private val dashLadder = listOf(
    UserTier.ROOKIE, UserTier.RISING, UserTier.VETERAN, UserTier.INFLUENCER,
    UserTier.AMBASSADOR, UserTier.ELITE, UserTier.PARTNER, UserTier.LEGENDARY,
    UserTier.TOP_CREATOR, UserTier.FOUNDER
)

/** The rank crest (RankSheetView's art); co-founder wears Founder's. */
@Composable
private fun DashTierCrest(tier: UserTier) {
    val shown = if (tier == UserTier.CO_FOUNDER) UserTier.FOUNDER else tier
    val index = dashLadder.indexOf(shown)
    if (index >= 0) {
        Image(
            painter = painterResource(dashCrests[index]),
            contentDescription = "${tier.displayName} crest",
            modifier = Modifier.requiredSize(130.dp)
        )
    } else {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(tier.color.copy(alpha = 0.18f))
        )
    }
}

// ─────────────────────────────────────────────
// MARK: - Next up
// ─────────────────────────────────────────────

@Composable
private fun DashNextUp(
    event: StitchEventEntity,
    isGoing: Boolean,
    onOpenEvents: (() -> Unit)?,
    onOpenEvent: ((StitchEventEntity) -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DashSectionHeader("NEXT UP", action = onOpenEvents?.let { "All events" }, onAction = onOpenEvents)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(148.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp))
                .then(
                    if (onOpenEvent != null) Modifier.clickable { onOpenEvent(event) } else Modifier
                )
        ) {
            DashCoverArt(
                url = event.coverImageURL ?: event.promoThumbnailURL,
                fallbackName = event.name,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.88f)
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    event.whenLine.uppercase(),
                    color = DashPalette.cyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    event.name,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${event.goingCount} going · ${event.whereLine}",
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    DashRsvpChip(if (isGoing) "Going" else "I'm going", filled = !isGoing)
                }
            }
        }
    }
}

@Composable
private fun DashRsvpChip(text: String, filled: Boolean) {
    Text(
        text,
        color = if (filled) Color.Black else Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.20f))
            .padding(horizontal = 15.dp, vertical = 7.dp)
    )
}

// ─────────────────────────────────────────────
// MARK: - Communities
// ─────────────────────────────────────────────

@Composable
private fun DashCommunities(
    communities: List<CommunityListItem>,
    onOpenCommunities: (() -> Unit)?,
    onTap: (CommunityListItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DashSectionHeader(
            "MY COMMUNITIES",
            action = onOpenCommunities?.let { "See all" },
            onAction = onOpenCommunities
        )

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            communities.forEach { c ->
                val name = c.creatorDisplayName.ifBlank { c.creatorUsername }
                Column(
                    modifier = Modifier
                        .width(86.dp)
                        .clickable { onTap(c) },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(86.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(14.dp))
                    ) {
                        DashCoverArt(c.profileImageURL, name, Modifier.fillMaxSize())

                        if (c.isCreatorLive) {
                            Text(
                                "LIVE",
                                color = Color.White,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(StitchColors.primary)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        Text(
                            "LV${c.userLevel}",
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.6f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        name,
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * The same card as MY COMMUNITIES, minus the two things a non-member has no use
 * for: their level, and the live badge on a room they haven't joined. Tapping
 * opens the community, which is where joining happens — this doesn't try to be a
 * join button, because a one-tap join from a card you haven't read is a decision
 * nobody asked to make.
 */
@Composable
private fun DashMusic(
    artists: List<com.stitchsocial.club.landing.Landing>,
    title: String,
    onSeeAll: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DashSectionHeader(title, action = "See all", onAction = onSeeAll)
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            artists.forEach { artist ->
                Column(
                    modifier = Modifier
                        .width(86.dp)
                        .clickable { com.stitchsocial.club.landing.openArtistPage(artist) },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(86.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(14.dp))
                    ) {
                        DashCoverArt(artist.coverURL ?: artist.logoURL, artist.name, Modifier.fillMaxSize())
                    }
                    Text(
                        artist.name,
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    artist.release?.title?.let {
                        Text(it, color = Color.White.copy(alpha = 0.45f), fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun DashSuggested(
    suggested: List<CommunityListItem>,
    onOpenCommunities: (() -> Unit)?,
    onTap: (CommunityListItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DashSectionHeader(
            "COMMUNITIES TO JOIN",
            action = onOpenCommunities?.let { "See all" },
            onAction = onOpenCommunities
        )

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            suggested.forEach { c ->
                val name = c.creatorDisplayName.ifBlank { c.creatorUsername }
                Column(
                    modifier = Modifier
                        .width(86.dp)
                        .clickable { onTap(c) },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(86.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(14.dp))
                    ) {
                        DashCoverArt(c.profileImageURL, name, Modifier.fillMaxSize())
                    }

                    Text(
                        name,
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Member count rather than level: your level in a community
                    // you haven't joined is zero and tells a newcomer nothing,
                    // while member count says whether a room is worth walking into.
                    Text(
                        "${c.memberCount} member${if (c.memberCount == 1) "" else "s"}",
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 9.5.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────
// MARK: - Live now
// ─────────────────────────────────────────────

@Composable
private fun DashLiveNow(
    live: List<CommunityListItem>,
    onTap: (CommunityListItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        DashSectionHeader("LIVE NOW", action = null, onAction = null)

        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            live.forEach { c ->
                val name = c.creatorDisplayName.ifBlank { c.creatorUsername }
                Column(
                    modifier = Modifier
                        .width(58.dp)
                        .clickable { onTap(c) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .border(2.dp, StitchColors.primary, CircleShape)
                    ) {
                        DashCoverArt(c.profileImageURL, name, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Text(
                        c.creatorUsername,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────
// MARK: - Pieces
// ─────────────────────────────────────────────

@Composable
private fun DashSectionHeader(
    title: String,
    action: String?,
    onAction: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 11sp at 62%, not 9.5 at 40%. The quieter values read as disabled, which
        // flattened every section into one texture — nothing announced itself, so
        // nothing had weight.
        Text(
            title,
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        if (action != null && onAction != null) {
            Text(
                action,
                color = DashPalette.cyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable { onAction() }
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp)
            )
        }
    }
}

/**
 * Cover art, with a letter standing in when there's none.
 *
 * A flat translucent rectangle reads as broken rather than as empty — a blank
 * tile looks like an image that failed, not like a community without a picture.
 * The initial is the same convention the greeting avatar uses, so an absent
 * image looks deliberate in both places. The tint is derived from the name, so
 * the same community is the same colour every time.
 */
@Composable
private fun DashCoverArt(
    url: String?,
    fallbackName: String,
    modifier: Modifier = Modifier
) {
    val letter = fallbackName.trim().take(1).uppercase()
    val tint = dashPlaceholderTint(fallbackName)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.22f))
                    )
                )
        )

        if (letter.isNotEmpty()) {
            Text(
                letter,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = fallbackName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/**
 * A stable colour per name — summing the characters rather than using hashCode,
 * so a community doesn't change colour between launches.
 */
private fun dashPlaceholderTint(name: String): Color {
    val palette = listOf(
        StitchColors.primary,
        DashPalette.railAccent,
        DashPalette.cyan,
        Color(0xFFF28C40),
        Color(0xFF66BF80)
    )
    if (name.isEmpty()) return palette[0]
    val sum = name.sumOf { it.code }
    return palette[sum % palette.size]
}

/**
 * Stitch Picks on Dash: the logo, the night, and how it's going. The logo is the
 * cover; a video still here caught whatever the middle of the host's shot was.
 */
@Composable
private fun DashPicksCover(
    page: com.stitchsocial.club.landing.PicksPage?,
    failed: Boolean,
    invited: Boolean = false,
    modifier: Modifier = Modifier
) {
    val night = page?.night
    val title = when {
        failed || page == null -> "Open tonight's slate"
        night == null -> "Stitch Picks"
        else -> night.title.ifBlank { "Stitch Picks" }
    }
    val status = if (failed || page == null) null else dashPicksStatus(night)
    val record = page?.takeIf { !failed && it.recordTotal > 0 }?.let { "${it.recordRight} of ${it.recordTotal} right" }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(16.dp))
            .background(Color(0xFF10151C))
            .clickable {
                com.stitchsocial.club.landing.LandingPresenter.open(
                    com.stitchsocial.club.landing.LandingPresenter.Screen.Guest(
                        slug = com.stitchsocial.club.landing.PicksDash.SLUG,
                        spot = null,
                        source = com.stitchsocial.club.landing.LandingSource.PROFILE,
                        asProfile = true
                    )
                )
            }
            .semantics(mergeDescendants = true) {
                contentDescription = if (invited) "Stitch Picks. You're invited. $title" else "Stitch Picks. $title"
            }
    ) {
        Box {
            Image(
                painter = painterResource(com.stitchsocial.club.R.drawable.stitch_picks_cover),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth()
            )
            // Not following the show yet: the cover carries an invite.
            if (invited) {
                Text(
                    "✉ YOU'RE INVITED",
                    color = Color(0xFF1A1206),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFE8C872))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                status?.let {
                    Text(it, color = Color.White.copy(alpha = 0.75f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            record?.let {
                Text(
                    it,
                    color = Color(0xFFE8C872),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
            Text("›", color = Color.White.copy(alpha = 0.5f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** The cover's status line, from the host's main-slate cards together once they're going. */
private fun dashPicksStatus(night: com.stitchsocial.club.landing.PicksNight?): String {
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
