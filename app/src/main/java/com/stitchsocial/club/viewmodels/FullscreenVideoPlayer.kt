/*
 * FullscreenVideoPlayer.kt - FIXED BOOLEAN TYPE MISMATCH
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * ✅ FIXED: processHype/processCool return Unit, not Boolean
 * ✅ FIXED: Removed incorrect Boolean assignment from engagement calls
 */

package com.stitchsocial.club.views

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

// Foundation imports
import com.stitchsocial.club.foundation.CoreVideoMetadata
import com.stitchsocial.club.foundation.UserTier

// Coordination imports
import com.stitchsocial.club.coordination.EngagementCoordinator
import com.stitchsocial.club.coordination.NavigationCoordinator
import com.stitchsocial.club.coordination.ModalState
import com.stitchsocial.club.camera.RecordingContextFactory
import com.stitchsocial.club.FollowManager

// ViewModel imports
import com.stitchsocial.club.viewmodels.EngagementViewModel
import com.stitchsocial.club.viewmodels.FloatingIconManager

// View imports
import com.stitchsocial.club.views.VideoPlayerComposable
import com.stitchsocial.club.views.ContextualVideoOverlay
import com.stitchsocial.club.views.OverlayContext
import com.stitchsocial.club.views.OverlayAction
import com.stitchsocial.club.views.EngagementType
import com.stitchsocial.club.BuildConfig

// MARK: - VideoInfo Data Class

data class VideoInfo(
    val id: String,
    val title: String,
    val videoUrl: String,
    val thumbnailUrl: String,
    val duration: Long = 30000L,
    val creatorID: String = "unknown",
    val creatorName: String = "Unknown User",
    val threadID: String? = null,
    val conversationDepth: Int = 0,
    val replyCount: Int = 0,
    /** width ÷ height after rotation; drives media fit. Missing = 9:16. */
    val aspectRatio: Double = 9.0 / 16.0
)

// MARK: - Main Composable

@Composable
fun FullscreenVideoPlayer(
    video: VideoInfo,
    onDismiss: () -> Unit,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    currentUserID: String? = null,
    currentUserTier: UserTier = UserTier.ROOKIE,
    engagementCoordinator: EngagementCoordinator? = null,
    engagementViewModel: EngagementViewModel? = null,
    iconManager: FloatingIconManager? = null,
    navigationCoordinator: NavigationCoordinator? = null,
    followManager: FollowManager? = null,
    onShowThreadView: ((threadID: String, targetVideoID: String?) -> Unit)? = null,
    // Tells the contextual overlay where it's mounted so canReply / button
    // visibility logic resolves correctly. Default HOME_FEED for backwards
    // compat with existing call sites; ProfileView should pass PROFILE_OWN
    // or PROFILE_OTHER explicitly.
    overlayContext: OverlayContext = OverlayContext.HOME_FEED,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    // Create instances if not provided
    val viewModel = engagementViewModel ?: viewModel<EngagementViewModel>()
    val iconMgr = iconManager ?: remember { FloatingIconManager() }

    var showControls by remember { mutableStateOf(true) }

    // A tile tapped in the thread rail plays here, in place of the video the
    // caller passed (iOS onSelectStitch). Reset when the caller moves on.
    var stitchOverride by remember(video.id) { mutableStateOf<CoreVideoMetadata?>(null) }
    val shownMeta = stitchOverride ?: convertToMetadata(video)

    // CRITICAL: Fullscreen containment Box
    // This Box ensures complete edge-to-edge coverage and blocks all parent content
    // Required to prevent bleed-through from Discovery/Home feed videos
    Box(
        modifier = modifier
            .fillMaxSize()
            .fillMaxWidth() // Explicit full width - prevents edge bleed-through
            .background(Color.Black)
    ) {
        // ACTUAL VIDEO PLAYER
        key(shownMeta.id) {
        VideoPlayerComposable(
            video = shownMeta,
            isActive = true,
            onEngagement = { interactionType ->
                if (BuildConfig.DEBUG) { println("VIDEO: ${interactionType.name} on ${video.title}") }
            },
            onVideoClick = {
                showControls = !showControls
            },
            modifier = Modifier.fillMaxSize(),
            fitBand = MediaFitBand(bottom = TabBarMetrics.clearance)
        )
        }

        // ContextualVideoOverlay with all required parameters
        ContextualVideoOverlay(
            video = shownMeta,
            onSelectStitch = { target -> stitchOverride = target; true },
            overlayContext = overlayContext,
            currentUserID = currentUserID,
            threadVideo = null,
            isVisible = true,
            currentUserTier = currentUserTier,
            followManager = followManager,
            engagementViewModel = viewModel,
            iconManager = iconMgr,
            onAction = { action ->
                if (BuildConfig.DEBUG) { println("FULLSCREEN: action received: $action") }
                when (action) {
                    is OverlayAction.NavigateToProfile -> {
                        // Route through the navigation coordinator's modal
                        // system so MainActivity can switch to USER_PROFILE.
                        // We dismiss this player so the new profile is on top.
                        if (BuildConfig.DEBUG) { println("FULLSCREEN: Navigate to profile ${video.creatorID}") }
                        navigationCoordinator?.showModal(
                            ModalState.USER_PROFILE,
                            mapOf("userID" to video.creatorID)
                        )
                        onDismiss()
                    }
                    is OverlayAction.NavigateToThread -> {
                        val threadID = shownMeta.threadID ?: shownMeta.id
                        // ThreadView lives at the MainActivity level via the
                        // isShowingThreadView boolean (not the ModalState
                        // system), so the only way in is the onShowThreadView
                        // callback. Callers (ProfileView) MUST pass a real
                        // handler — MainActivity now does this since the
                        // recent fix.
                        // Respect the Thread3DInfoPanel's focus target if set.
                        if (onShowThreadView != null) {
                            onShowThreadView.invoke(threadID, action.targetVideoID ?: shownMeta.id)
                        } else {
                            if (BuildConfig.DEBUG) { println("FULLSCREEN: ⚠️ Navigate to thread but no onShowThreadView handler wired — caller forgot to pass it") }
                        }
                    }
                    is OverlayAction.Follow -> {
                        if (BuildConfig.DEBUG) { println("FULLSCREEN: Follow user ${video.creatorID}") }
                        followManager?.toggleFollow(video.creatorID)
                            ?: println("FULLSCREEN: ⚠️ followManager is null — Follow ignored")
                    }
                    is OverlayAction.Unfollow -> {
                        if (BuildConfig.DEBUG) { println("FULLSCREEN: Unfollow user ${video.creatorID}") }
                        followManager?.toggleFollow(video.creatorID)
                            ?: println("FULLSCREEN: ⚠️ followManager is null — Unfollow ignored")
                    }
                    is OverlayAction.Engagement -> {
                        // INTENTIONAL NO-OP. ContextualVideoOverlay processes
                        // hype/cool internally via the engagementViewModel we
                        // already passed in (same pattern as HomeFeedView,
                        // line 464-473). Calling processHype/processCool here
                        // again would DOUBLE-PROCESS each tap — combined with
                        // the FOUNDER tier 20x visual multiplier this caused
                        // the "20x maxed" symptom you saw on profile videos.
                        // Leave it to the overlay; do not duplicate.
                    }
                    is OverlayAction.Share -> {
                        if (BuildConfig.DEBUG) { println("FULLSCREEN: Share video ${video.id}") }
                    }
                    is OverlayAction.StitchRecording -> {
                        val isOwn = video.creatorID == currentUserID
                        // Use the thread root's ID, not this video's id. When
                        // the user opens a REPLY from a profile grid (depth>=1)
                        // and taps Stitch, we need to attach the new clip under
                        // the original thread, not under the reply itself.
                        // HomeFeedView uses the same `threadID ?: id` pattern.
                        val threadParentID = video.threadID ?: video.id
                        val ctx = if (isOwn) {
                            RecordingContextFactory.createContinueThread(
                                threadParentID, video.creatorName, video.title
                            )
                        } else {
                            RecordingContextFactory.createStitchToThread(
                                threadParentID, video.creatorName, video.title
                            )
                        }
                        if (BuildConfig.DEBUG) { println("FULLSCREEN: Stitch from profile-launched video — threadParent=$threadParentID, isOwn=$isOwn") }
                        navigationCoordinator?.showModal(
                            ModalState.RECORDING,
                            mapOf(
                                "context" to ctx,
                                "parentVideo" to convertToMetadata(video)
                            )
                        )
                        // CRITICAL: dismiss the fullscreen player so the
                        // recording modal (which lives one layer up in
                        // MainActivity) is actually visible. Without this,
                        // showModal updates state and PAUSE_ALL_VIDEOS fires
                        // (video freezes) but the recording UI is hidden
                        // behind this player. Same pattern as onShowThreadView
                        // in the parent (ProfileView).
                        onDismiss()
                    }
                    is OverlayAction.Report -> {
                        // TODO: present ReportSheet from the parent navigator —
                        // FullscreenVideoPlayer doesn't own a sheet stack today.
                        if (BuildConfig.DEBUG) {
                            println("🚩 REPORT: ${action.targetType}/${action.targetID}")
                        }
                    }
                }
            }
        )

        // Back chevron, top-start (swipe also exits).
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
                .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
        ) {
            Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

// MARK: - Single Video (notification taps)

/**
 * One video, fullscreen — where a tapped notification about a video lands.
 *
 * Takes [CoreVideoMetadata] rather than [VideoInfo] so the overlay shows the
 * real counts (the VideoInfo path rebuilds metadata with zeros), and mounts the
 * player + overlay directly, the same structure ProfileView's player uses.
 *
 * Every way out of the video (profile, thread, stitch) dismisses this player
 * first: it sits above ProfileView and below the recorder, so leaving it up
 * would hide the destination or keep playing underneath it.
 */
@Composable
fun FullscreenVideoPlayer(
    video: CoreVideoMetadata,
    currentUserID: String?,
    currentUserTier: UserTier,
    navigationCoordinator: NavigationCoordinator?,
    onShowThreadView: (threadID: String, targetVideoID: String?) -> Unit,
    onShowProfile: (userID: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Closing the video gives the sound back to the music.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { com.stitchsocial.club.landing.MusicSession.leftVideo() }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val authService = remember { com.stitchsocial.club.services.AuthService() }
    val videoService = remember { com.stitchsocial.club.services.VideoServiceImpl() }
    val userService = remember { com.stitchsocial.club.services.UserService(context) }
    val engagementViewModel = remember { EngagementViewModel(authService, videoService, userService) }
    val iconManager = remember { FloatingIconManager() }
    val followManager = remember { FollowManager(context) }

    // Without this every hype/cool is written as "anonymous" (see ProfileView).
    LaunchedEffect(currentUserID) {
        if (!currentUserID.isNullOrEmpty()) engagementViewModel.setCurrentUser(currentUserID)
    }

    androidx.activity.compose.BackHandler(onBack = onDismiss)

    // A tile tapped in the thread rail plays here in place (iOS onSelectStitch);
    // every action below acts on what's on screen.
    var shown by remember(video.id) { mutableStateOf(video) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        key(shown.id) {
            VideoPlayerComposable(
                video = shown,
                isActive = true,
                modifier = Modifier.fillMaxSize(),
                // A cover: no header, and the tab bar is hidden under it.
                fitBand = MediaFitBand(bottom = TabBarMetrics.clearance),
                tapToPause = true
            )
        }

        ContextualVideoOverlay(
            video = shown,
            overlayContext = if (shown.creatorID == currentUserID) OverlayContext.PROFILE_OWN else OverlayContext.PROFILE_OTHER,
            currentUserID = currentUserID,
            threadVideo = null,
            currentUserTier = currentUserTier,
            engagementViewModel = engagementViewModel,
            iconManager = iconManager,
            followManager = followManager,
            navigationCoordinator = navigationCoordinator,
            onSelectStitch = { target -> shown = target; true },
            onAction = { action ->
                when (action) {
                    is OverlayAction.NavigateToProfile -> {
                        onDismiss()
                        onShowProfile(action.userID)
                    }
                    is OverlayAction.NavigateToThread -> {
                        onDismiss()
                        onShowThreadView(shown.threadID ?: shown.id, action.targetVideoID ?: shown.id)
                    }
                    is OverlayAction.StitchRecording -> {
                        val threadID = shown.threadID ?: shown.id
                        val ctx = if (shown.creatorID == currentUserID) {
                            RecordingContextFactory.createContinueThread(threadID, shown.creatorName, shown.title)
                        } else {
                            RecordingContextFactory.createStitchToThread(threadID, shown.creatorName, shown.title)
                        }
                        onDismiss()
                        navigationCoordinator?.showModal(
                            ModalState.RECORDING,
                            mapOf("context" to ctx, "parentVideo" to shown)
                        )
                    }
                    else -> {
                        // Hype/cool are processed inside the overlay via
                        // engagementViewModel — handling them here too would
                        // double-count (see the VideoInfo player above).
                    }
                }
            }
        )

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(16.dp)
                .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
        ) {
            Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

// MARK: - Helper Functions

/**
 * Convert VideoInfo to CoreVideoMetadata using ACTUAL video data
 */
private fun convertToMetadata(video: VideoInfo): CoreVideoMetadata {
    return CoreVideoMetadata(
        id = video.id,
        title = video.title,
        description = "",
        videoURL = video.videoUrl,
        thumbnailURL = video.thumbnailUrl,
        creatorID = video.creatorID,
        creatorName = video.creatorName,
        hashtags = emptyList(),
        createdAt = java.util.Date(),
        threadID = video.threadID,
        replyToVideoID = null,
        conversationDepth = video.conversationDepth,
        viewCount = 0,
        hypeCount = 0,
        coolCount = 0,
        replyCount = video.replyCount,
        shareCount = 0,
        lastEngagementAt = null,
        duration = video.duration / 1000.0,
        aspectRatio = video.aspectRatio,
        fileSize = 0L,
        contentType = com.stitchsocial.club.foundation.ContentType.THREAD,
        temperature = com.stitchsocial.club.foundation.Temperature.WARM,
        qualityScore = 50,
        engagementRatio = 0.0,
        velocityScore = 0.0,
        trendingScore = 0.0,
        discoverabilityScore = 0.5,
        isPromoted = false,
        isProcessing = false,
        isDeleted = false
    )
}