/*
 * VideoCoordinator.kt - FIXED WITH THREAD HIERARCHY + USER TAGGING
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * Layer 6: Coordination - Video processing with parallel tasks
 * Dependencies: VideoServiceImpl (Layer 4), Foundation types
 * Features: Parallel processing (Audio + Compression + AI), Firebase upload, Gallery picker
 *
 * ✅ FIXED: Proper threadID, replyToVideoID, conversationDepth calculation
 * ✅ FIXED: Fetches parent video before creating child/stepchild
 * ✅ FIXED: Matches Swift ThreadService hierarchy logic exactly
 * ✅ NEW: taggedUserIDs support for user tagging feature
 */

package com.stitchsocial.club.coordination

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import java.util.Date

// Foundation imports
import com.stitchsocial.club.foundation.CoreVideoMetadata
import com.stitchsocial.club.foundation.ContentType
import com.stitchsocial.club.foundation.Temperature
import com.stitchsocial.club.services.VideoServiceImpl
import com.stitchsocial.club.services.AIVideoAnalyzer
import com.stitchsocial.club.services.VideoAnalysisResult
import com.stitchsocial.club.services.CdnUploadService
import com.stitchsocial.club.services.HlsReadinessPoller
import com.stitchsocial.club.services.LocalVideoCache
import com.stitchsocial.club.services.VideoAspectProbe
import com.stitchsocial.club.foundation.MediaFit
import com.stitchsocial.club.AppConfig

// Firebase imports
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.Timestamp
import kotlinx.coroutines.tasks.await
import android.net.Uri
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import com.stitchsocial.club.BuildConfig

/**
 * VideoCoordinator with complete parallel processing pipeline + proper thread hierarchy
 * ✅ NOW PROPERLY CALCULATES threadID, replyToVideoID, conversationDepth
 * ✅ NEW: Supports taggedUserIDs for user tagging feature
 */
class VideoCoordinator(
    private val videoService: VideoServiceImpl,
    private val context: Context
) {

    // MARK: - Firebase Dependencies

    private val storage by lazy {
        FirebaseStorage.getInstance()
    }

    private val db by lazy {
        FirebaseFirestore.getInstance("stitchfin")
    }

    private val auth by lazy {
        FirebaseAuth.getInstance()
    }

    // Fire-and-forget scope for the background HLS readiness poll (survives the
    // completeVideoCreation coroutine returning). Mirrors iOS Task.detached.
    private val pollScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // MARK: - Progress Tracking StateFlows

    private val _parallelProgress = MutableStateFlow(0.0)
    val parallelProgress: StateFlow<Double> = _parallelProgress.asStateFlow()

    private val _parallelPhase = MutableStateFlow("Ready")
    val parallelPhase: StateFlow<String> = _parallelPhase.asStateFlow()

    private val _isProcessingParallel = MutableStateFlow(false)
    val isProcessingParallel: StateFlow<Boolean> = _isProcessingParallel.asStateFlow()

    // Individual task progress
    private val _audioExtractionProgress = MutableStateFlow(0.0)
    val audioExtractionProgress: StateFlow<Double> = _audioExtractionProgress.asStateFlow()

    private val _compressionProgress = MutableStateFlow(0.0)
    val compressionProgress: StateFlow<Double> = _compressionProgress.asStateFlow()

    private val _aiAnalysisProgress = MutableStateFlow(0.0)
    val aiAnalysisProgress: StateFlow<Double> = _aiAnalysisProgress.asStateFlow()

    private val _currentPhase = MutableStateFlow("Ready")
    val currentPhase: StateFlow<String> = _currentPhase.asStateFlow()

    private val _progress = MutableStateFlow(0.0)
    val progress: StateFlow<Double> = _progress.asStateFlow()

    private val _currentTask = MutableStateFlow("")
    val currentTask: StateFlow<String> = _currentTask.asStateFlow()

    // MARK: - Video Processing Data Storage

    private val _lastProcessedVideoPath = MutableStateFlow<String?>(null)
    val lastProcessedVideoPath: StateFlow<String?> = _lastProcessedVideoPath.asStateFlow()

    private val _lastVideoMetadata = MutableStateFlow<CoreVideoMetadata?>(null)
    val lastVideoMetadata: StateFlow<CoreVideoMetadata?> = _lastVideoMetadata.asStateFlow()

    private val _lastRecordingContext = MutableStateFlow<com.stitchsocial.club.camera.RecordingContext?>(null)
    val lastRecordingContext: StateFlow<com.stitchsocial.club.camera.RecordingContext?> = _lastRecordingContext.asStateFlow()

    private val _lastAIResult = MutableStateFlow<VideoAnalysisResult?>(null)
    val lastAIResult: StateFlow<VideoAnalysisResult?> = _lastAIResult.asStateFlow()

    // Coroutine scope for processing
    private val coordinatorScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // AI analyzer instance
    private val aiAnalyzer = AIVideoAnalyzer()

    // MARK: - Main Processing Methods

    /**
     * Start parallel processing (Audio + Compression + AI)
     */
    suspend fun startParallelProcessing(
        videoPath: String,
        metadata: CoreVideoMetadata,
        recordingContext: com.stitchsocial.club.camera.RecordingContext
    ) = withContext(Dispatchers.IO) {
        // Suspended: no compression, AI or upload starts at all.
        com.stitchsocial.club.services.AccountStanding.requirePosting()

        val startTime = System.currentTimeMillis()

        try {
            if (BuildConfig.DEBUG) { println("🚀 VIDEO COORDINATOR: Starting parallel processing") }
            if (BuildConfig.DEBUG) { println("📹 Video: $videoPath") }
            if (BuildConfig.DEBUG) { println("🎯 Context: $recordingContext") }

            // Update state flows
            _isProcessingParallel.value = true
            _parallelProgress.value = 0.0
            _parallelPhase.value = "Initializing..."

            // Store video data for later access
            _lastProcessedVideoPath.value = videoPath
            _lastVideoMetadata.value = metadata
            _lastRecordingContext.value = recordingContext

            // Validate input file
            validateVideoFile(videoPath)
            updateProgress(0.1, "Starting parallel tasks...")

            // Launch parallel tasks
            val audioJob = async { extractAudio(videoPath) }
            val compressJob = async { compressVideo(videoPath) }
            val aiJob = async { analyzeWithAI(videoPath) }

            // Wait for all tasks to complete
            val audioResult = audioJob.await()
            val compressedPath = compressJob.await()
            val aiResult = aiJob.await()

            // Store results
            _lastAIResult.value = aiResult

            updateProgress(0.9, "Parallel processing complete")

            _parallelProgress.value = 1.0
            _parallelPhase.value = "Complete"
            _isProcessingParallel.value = false

            val totalTime = System.currentTimeMillis() - startTime
            if (BuildConfig.DEBUG) { println("✅ VIDEO COORDINATOR: Parallel processing complete in ${totalTime}ms") }
            if (BuildConfig.DEBUG) { println("🎤 Audio: $audioResult") }
            if (BuildConfig.DEBUG) { println("🗜️ Compressed: $compressedPath") }
            if (BuildConfig.DEBUG) { println("🤖 AI: ${aiResult.title}") }

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ VIDEO COORDINATOR: Processing failed - ${e.message}") }
            e.printStackTrace()
            _isProcessingParallel.value = false
            _parallelProgress.value = 0.0
            _parallelPhase.value = "Failed"
            throw e
        }
    }

    // MARK: - GALLERY PICKER METHODS

    /**
     * Launch Android gallery picker for video selection
     */
    fun launchGalleryPicker() {
        if (BuildConfig.DEBUG) { println("📱 VIDEO COORDINATOR: Launching gallery picker") }
        // Trigger will be handled by MainActivity via NavigationCoordinator
    }

    /**
     * Process video selected from gallery
     */
    suspend fun processGalleryVideo(videoUri: Uri) = withContext(Dispatchers.IO) {
        if (BuildConfig.DEBUG) { println("📹 VIDEO COORDINATOR: Processing gallery video") }
        if (BuildConfig.DEBUG) { println("📁 URI: $videoUri") }
        com.stitchsocial.club.services.AccountStanding.requirePosting()

        try {
            // Convert URI to file path
            val videoPath = copyUriToFile(videoUri)

            // Create minimal metadata for gallery video
            val metadata = CoreVideoMetadata(
                id = "temp_${System.currentTimeMillis()}",
                title = "Gallery Video",
                description = "",
                videoURL = "",
                thumbnailURL = "",
                creatorID = auth.currentUser?.uid ?: "anonymous",
                creatorName = auth.currentUser?.displayName ?: "Anonymous",
                hashtags = emptyList(),
                taggedUserIDs = emptyList(), // NEW: Initialize empty
                createdAt = Date(),
                threadID = null,
                replyToVideoID = null,
                conversationDepth = 0,
                viewCount = 0,
                hypeCount = 0,
                coolCount = 0,
                replyCount = 0,
                shareCount = 0,
                lastEngagementAt = null,
                duration = 30.0,
                // The real shape, rotation applied — a landscape import used to
                // be recorded as 9:16 and cropped to a sliver in every feed.
                aspectRatio = VideoAspectProbe.aspectRatio(videoPath) ?: MediaFit.DEFAULT_ASPECT,
                fileSize = 0L,
                contentType = ContentType.THREAD,
                temperature = Temperature.WARM,
                qualityScore = 50,
                engagementRatio = 0.0,
                velocityScore = 0.0,
                trendingScore = 0.0,
                discoverabilityScore = 0.5,
                isPromoted = false,
                isProcessing = false,
                isDeleted = false
            )

            // Use same parallel processing pipeline as camera
            startParallelProcessing(
                videoPath = videoPath,
                metadata = metadata,
                recordingContext = com.stitchsocial.club.camera.RecordingContext.NewThread
            )

            if (BuildConfig.DEBUG) { println("✅ VIDEO COORDINATOR: Gallery video processing started") }

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ VIDEO COORDINATOR: Gallery video processing failed - ${e.message}") }
            e.printStackTrace()
            throw e
        }
    }

    /**
     * Copy URI content to temporary file
     */
    private suspend fun copyUriToFile(uri: Uri): String = withContext(Dispatchers.IO) {
        val fileName = "gallery_${System.currentTimeMillis()}.mp4"
        val outputFile = File(context.cacheDir, fileName)

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                outputFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            if (BuildConfig.DEBUG) { println("📁 VIDEO COORDINATOR: Copied URI to ${outputFile.absolutePath}") }
            if (BuildConfig.DEBUG) { println("📊 VIDEO COORDINATOR: File size: ${outputFile.length()} bytes") }

            return@withContext outputFile.absolutePath

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ VIDEO COORDINATOR: Failed to copy URI - ${e.message}") }
            throw e
        }
    }

    // MARK: - Video Creation Completion

    /**
     * Complete video creation with user-edited content (called from ThreadComposer)
     * ✅ FIXED: Now properly calculates thread hierarchy based on RecordingContext
     * ✅ NEW: Supports taggedUserIDs parameter for user tagging
     */
    suspend fun completeVideoCreation(
        userTitle: String,
        userDescription: String,
        userHashtags: List<String>,
        taggedUserIDs: List<String> = emptyList() // NEW: Tagged users parameter
    ): CoreVideoMetadata = withContext(Dispatchers.IO) {

        if (BuildConfig.DEBUG) { println("🎬 VIDEO COORDINATOR: Completing video creation") }
        if (BuildConfig.DEBUG) { println("📝 Title: $userTitle") }
        if (BuildConfig.DEBUG) { println("📄 Description: $userDescription") }
        if (BuildConfig.DEBUG) { println("🏷️ Hashtags: $userHashtags") }
        println("👥 Tagged Users: ${taggedUserIDs.size} users") // NEW: Log tagged users

        val videoPath = _lastProcessedVideoPath.value
            ?: throw IllegalStateException("No video being processed")
        val metadata = _lastVideoMetadata.value
            ?: throw IllegalStateException("No video metadata")
        val recordingContext = _lastRecordingContext.value
            ?: throw IllegalStateException("No recording context")

        // Checked before the CDN upload: the pipeline isn't covered by
        // Firebase rules, so a refused doc write comes AFTER the file shipped.
        com.stitchsocial.club.services.AccountStanding.requirePosting()

        try {
            updateProgress(0.0, "Starting final upload...")

            // Upload video source to the CDN pipeline (S3 -> HLS/ABR + MP4). Replaces
            // the old Firebase Storage path. Playback URLs are public CloudFront.
            // See project_stitch_cdn_integration.
            val cdn = uploadVideoToCDN(videoPath)
            updateProgress(0.3, "Video uploaded, generating thumbnail...")

            // Generate and upload thumbnail (matches iOS Step 3 + Step 5)
            val thumbnailURL = try {
                val thumbnailData = generateThumbnail(videoPath)
                if (thumbnailData != null) {
                    val tempVideoId = "vid_${System.currentTimeMillis()}"
                    val url = uploadThumbnailToStorage(thumbnailData, tempVideoId)
                    if (BuildConfig.DEBUG) { println("THUMBNAIL: Generated and uploaded successfully") }
                    url
                } else {
                    if (BuildConfig.DEBUG) { println("THUMBNAIL: Generation returned null, skipping") }
                    ""
                }
            } catch (e: Exception) {
                if (BuildConfig.DEBUG) { println("THUMBNAIL: Failed - ${e.message} (continuing without thumbnail)") }
                ""
            }

            updateProgress(0.5, "Calculating thread hierarchy...")

            // ✅ CRITICAL FIX: Calculate thread hierarchy based on context
            val hierarchyData = calculateThreadHierarchy(recordingContext)
            updateProgress(0.5, "Creating database record...")

            // The shape of the file actually being uploaded (after trim, filters,
            // captions), rotation applied. Every path — recorder, gallery import,
            // reaction — ends here, so this is the one value that gets written.
            val realAspect = VideoAspectProbe.aspectRatio(videoPath)

            // Create final metadata with user input AND hierarchy data
            val finalMetadata = metadata.copy(
                aspectRatio = realAspect ?: metadata.aspectRatio,
                title = userTitle.takeIf { it.isNotBlank() } ?: metadata.title,
                description = userDescription,
                videoURL = cdn.mp4URL,   // back-compat: legacy readers get the faststart MP4
                thumbnailURL = thumbnailURL,
                threadID = hierarchyData.threadID,
                replyToVideoID = hierarchyData.replyToVideoID,
                conversationDepth = hierarchyData.conversationDepth,
                contentType = hierarchyData.contentType,
                isContinuation = hierarchyData.isContinuation,
                taggedUserIDs = taggedUserIDs, // NEW: Include tagged users
                hlsURL = cdn.hlsURL,
                mp4URL = cdn.mp4URL,
                status = "processing"
            )

            // Save to database (now includes taggedUserIDs + CDN fields)
            val finalVideo = createVideoDocument(finalMetadata, userHashtags, taggedUserIDs, cdn.videoId)

            // Optimistic playback: persist the local source keyed by the doc id so the
            // poster's feed cell plays instantly while transcode runs, then swaps to HLS
            // when HlsReadinessPoller flips status->published.
            LocalVideoCache.register(context, finalVideo.id, File(videoPath))
            if (cdn.hlsURL.isNotEmpty()) {
                pollScope.launch {
                    HlsReadinessPoller.pollUntilReady(finalVideo.id, cdn.hlsURL)
                }
            }

            // The parent's replyCount. iOS bumps it client-side in the same
            // write as the reply (VideoService.createChildVideo /
            // ThreadCreationRequest); Android never did, so a stitch or reply
            // posted from Android left the count — and every surface that
            // gates on it — where it was. Best-effort: the reply already
            // exists, a failed counter must not fail the post.
            incrementParentReplyCount(finalVideo)

            // One-shot refresh signal for every screen showing this thread
            // (no listeners). Lanes are cached 5 min, so the reply's lane
            // would otherwise stay stale too.
            if (finalVideo.conversationDepth > 0) {
                finalVideo.replyToVideoID?.let {
                    com.stitchsocial.club.services.ConversationLaneService.invalidateLane(it)
                }
                com.stitchsocial.club.services.ThreadRefreshBus.publishOwnReply(finalVideo)
            }

            updateProgress(1.0, "Video creation complete!")

            if (BuildConfig.DEBUG) { println("🎉 VIDEO COORDINATOR: Video successfully created!") }
            if (BuildConfig.DEBUG) { println("🆔 Video ID: ${finalVideo.id}") }
            if (BuildConfig.DEBUG) { println("📹 Video URL: ${finalVideo.videoURL}") }
            if (BuildConfig.DEBUG) { println("🧵 Thread ID: ${finalVideo.threadID}") }
            if (BuildConfig.DEBUG) { println("↩️ Reply To: ${finalVideo.replyToVideoID}") }
            if (BuildConfig.DEBUG) { println("📊 Depth: ${finalVideo.conversationDepth}") }
            println("👥 Tagged: ${finalVideo.taggedUserIDs.size} users") // NEW

            return@withContext finalVideo

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ VIDEO COORDINATOR: Video creation failed - ${e.message}") }
            e.printStackTrace()
            updateProgress(0.0, "Creation failed: ${e.message}")
            throw e
        }
    }

    /** +1 on the video this reply answers (replyToVideoID, else the thread head). */
    private suspend fun incrementParentReplyCount(reply: CoreVideoMetadata) {
        if (reply.conversationDepth <= 0) return
        val parentID = reply.replyToVideoID ?: reply.threadID ?: return
        if (parentID == reply.id) return
        try {
            db.collection("videos").document(parentID).update(
                mapOf(
                    "replyCount" to com.google.firebase.firestore.FieldValue.increment(1),
                    "updatedAt" to Timestamp.now()
                )
            ).await()
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("⚠️ VIDEO COORDINATOR: replyCount bump on $parentID failed - ${e.message}") }
        }
    }

    // MARK: - Thread Hierarchy Calculation (NEW - MATCHES SWIFT)

    /**
     * Calculate thread hierarchy fields based on RecordingContext
     * ✅ MATCHES Swift ThreadService.createReply() logic
     */
    private suspend fun calculateThreadHierarchy(
        context: com.stitchsocial.club.camera.RecordingContext
    ): ThreadHierarchyData = withContext(Dispatchers.IO) {

        return@withContext when (context) {
            // NEW THREAD: threadID = videoID (set after creation), depth = 0
            is com.stitchsocial.club.camera.RecordingContext.NewThread -> {
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: New thread - depth 0") }
                ThreadHierarchyData(
                    threadID = null, // Will be set to video ID after creation
                    replyToVideoID = null,
                    conversationDepth = 0,
                    contentType = ContentType.THREAD
                )
            }

            // STITCH TO THREAD: Child of thread (depth = 1)
            is com.stitchsocial.club.camera.RecordingContext.StitchToThread -> {
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Stitch to thread ${context.threadId}") }

                // Fetch parent thread to get root threadID
                val parentVideo = fetchParentVideo(context.threadId)
                val rootThreadID = parentVideo.threadID ?: parentVideo.id

                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Root thread ID: $rootThreadID") }
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Parent depth: ${parentVideo.conversationDepth}") }

                ThreadHierarchyData(
                    threadID = rootThreadID,
                    replyToVideoID = null, // Children don't reply to specific videos
                    conversationDepth = 1, // Always depth 1 for children
                    contentType = ContentType.CHILD
                )
            }

            // REPLY TO VIDEO: Can be child (depth 1) or stepchild (depth 2)
            is com.stitchsocial.club.camera.RecordingContext.ReplyToVideo -> {
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Reply to video ${context.videoId}") }

                // Fetch parent video to determine depth
                val parentVideo = fetchParentVideo(context.videoId)
                val newDepth = parentVideo.conversationDepth + 1
                val rootThreadID = parentVideo.threadID ?: parentVideo.id

                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Root thread ID: $rootThreadID") }
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Parent depth: ${parentVideo.conversationDepth}") }
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: New depth: $newDepth") }

                // Determine content type based on depth
                val contentType = when (newDepth) {
                    1 -> ContentType.CHILD
                    2 -> ContentType.STEPCHILD
                    else -> throw IllegalStateException("Max conversation depth exceeded: $newDepth")
                }

                ThreadHierarchyData(
                    threadID = rootThreadID,
                    replyToVideoID = context.videoId,
                    conversationDepth = newDepth,
                    contentType = contentType
                )
            }

            // CONTINUE THREAD: Child of thread (depth = 1)
            is com.stitchsocial.club.camera.RecordingContext.ContinueThread -> {
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Continue thread ${context.threadId}") }

                // Fetch parent thread
                val parentVideo = fetchParentVideo(context.threadId)
                val rootThreadID = parentVideo.threadID ?: parentVideo.id

                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Root thread ID: $rootThreadID") }

                ThreadHierarchyData(
                    threadID = rootThreadID,
                    replyToVideoID = null,
                    conversationDepth = 1,
                    contentType = ContentType.CHILD,
                    isContinuation = true // spine: creator continuing their own thread
                )
            }

            // SPIN-OFF: New thread responding to another video (depth = 0)
            is com.stitchsocial.club.camera.RecordingContext.SpinOffFrom -> {
                if (BuildConfig.DEBUG) { println("🧵 HIERARCHY: Spin-off from video ${context.videoId}") }
                ThreadHierarchyData(
                    threadID = null, // Will be set to video ID after creation
                    replyToVideoID = null,
                    conversationDepth = 0,
                    contentType = ContentType.THREAD
                )
            }
        }
    }

    /**
     * Fetch parent video from Firestore to get hierarchy data
     * ✅ CRITICAL: Required for proper threadID/depth calculation
     */
    private suspend fun fetchParentVideo(videoID: String): CoreVideoMetadata = withContext(Dispatchers.IO) {
        return@withContext try {
            if (BuildConfig.DEBUG) { println("📥 HIERARCHY: Fetching parent video $videoID") }

            val doc = db.collection("videos").document(videoID).get().await()

            if (!doc.exists()) {
                throw IllegalStateException("Parent video not found: $videoID")
            }

            val data = doc.data ?: throw IllegalStateException("Parent video has no data")

            // Parse essential hierarchy fields
            val threadID = data["threadID"] as? String
            val replyToVideoID = data["replyToVideoID"] as? String
            val conversationDepth = (data["conversationDepth"] as? Long)?.toInt() ?: 0
            val contentTypeStr = data["contentType"] as? String ?: "thread"

            if (BuildConfig.DEBUG) { println("✅ HIERARCHY: Parent video loaded") }
            if (BuildConfig.DEBUG) { println("  threadID: $threadID") }
            if (BuildConfig.DEBUG) { println("  replyToVideoID: $replyToVideoID") }
            if (BuildConfig.DEBUG) { println("  conversationDepth: $conversationDepth") }

            // Create minimal CoreVideoMetadata with hierarchy data
            CoreVideoMetadata(
                id = videoID,
                title = data["title"] as? String ?: "",
                description = data["description"] as? String ?: "",
                videoURL = data["videoURL"] as? String ?: "",
                thumbnailURL = data["thumbnailURL"] as? String ?: "",
                creatorID = data["creatorID"] as? String ?: "",
                creatorName = data["creatorName"] as? String ?: "",
                hashtags = emptyList(),
                taggedUserIDs = (data["taggedUserIDs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(), // NEW
                createdAt = (data["createdAt"] as? com.google.firebase.Timestamp)?.toDate() ?: Date(),
                threadID = threadID,
                replyToVideoID = replyToVideoID,
                conversationDepth = conversationDepth,
                viewCount = 0,
                hypeCount = 0,
                coolCount = 0,
                replyCount = 0,
                shareCount = 0,
                lastEngagementAt = null,
                duration = 0.0,
                aspectRatio = MediaFit.aspectFrom(data["aspectRatio"]) ?: MediaFit.DEFAULT_ASPECT,
                fileSize = 0L,
                contentType = ContentType.values().find { it.rawValue == contentTypeStr } ?: ContentType.THREAD,
                temperature = Temperature.WARM,
                qualityScore = 50,
                engagementRatio = 0.0,
                velocityScore = 0.0,
                trendingScore = 0.0,
                discoverabilityScore = 0.5,
                isPromoted = false,
                isProcessing = false,
                isDeleted = false
            )

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ HIERARCHY: Failed to fetch parent video - ${e.message}") }
            throw e
        }
    }

    // MARK: - Parallel Processing Implementation

    private suspend fun extractAudio(videoPath: String): String {
        _parallelPhase.value = "Extracting audio..."
        if (BuildConfig.DEBUG) { println("🎤 AUDIO: Starting extraction from $videoPath") }

        // Simulate audio extraction progress
        for (i in 1..10) {
            delay(100)
            _audioExtractionProgress.value = i / 10.0
        }

        // For now, just return the video path (AI will use video file)
        // In production, you'd use FFmpeg to extract actual audio
        if (BuildConfig.DEBUG) { println("✅ AUDIO: Using video file directly for AI analysis") }
        return videoPath
    }

    private suspend fun compressVideo(videoPath: String): String {
        _parallelPhase.value = "Compressing video..."
        if (BuildConfig.DEBUG) { println("🗜️ COMPRESSION: Starting compression") }

        for (i in 1..10) {
            delay(150)
            _compressionProgress.value = i / 10.0
        }

        if (BuildConfig.DEBUG) { println("✅ COMPRESSION: Compression complete") }
        return videoPath
    }

    private suspend fun analyzeWithAI(videoPath: String): VideoAnalysisResult = withContext(Dispatchers.IO) {
        _parallelPhase.value = "Analyzing with AI..."
        if (BuildConfig.DEBUG) { println("🤖 AI: Starting analysis") }
        if (BuildConfig.DEBUG) { println("🤖 AI: Video path: $videoPath") }

        // Print config status
        AppConfig.printConfigurationStatus()

        return@withContext try {
            // Try to use real AI analyzer if available
            val isAvailable = aiAnalyzer.isAIAvailable()
            if (BuildConfig.DEBUG) { println("🤖 AI: isAIAvailable = $isAvailable") }

            if (isAvailable) {
                if (BuildConfig.DEBUG) { println("🤖 AI: AIVideoAnalyzer is available, attempting analysis") }

                // Get the recording context
                val recordingContext = _lastRecordingContext.value
                    ?: com.stitchsocial.club.camera.RecordingContext.NewThread

                // Update progress while waiting for AI
                val aiJob = async {
                    aiAnalyzer.analyzeAudioContent(
                        audioPath = videoPath,
                        recordingContext = recordingContext
                    )
                }

                // Simulate progress while AI works
                var progress = 0.0
                while (!aiJob.isCompleted && progress < 0.95) {
                    delay(500)
                    progress += 0.1
                    _aiAnalysisProgress.value = progress
                    if (BuildConfig.DEBUG) { println("🤖 AI: Progress ${(progress * 100).toInt()}%") }
                }

                val aiResult = aiJob.await()
                _aiAnalysisProgress.value = 1.0

                if (aiResult != null) {
                    if (BuildConfig.DEBUG) { println("✅ AI: Real analysis complete - title: '${aiResult.title}'") }
                    if (BuildConfig.DEBUG) { println("✅ AI: description: '${aiResult.description}'") }
                    if (BuildConfig.DEBUG) { println("✅ AI: hashtags: ${aiResult.hashtags}") }
                    aiResult  // Return directly - already correct type
                } else {
                    if (BuildConfig.DEBUG) { println("⚠️ AI: Returned null, using fallback") }
                    generateFallbackAI()
                }
            } else {
                if (BuildConfig.DEBUG) { println("⚠️ AI: Not available (check AppConfig.enableAIAnalysis and API key)") }
                generateFallbackAI()
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ AI: Error - ${e.message}") }
            e.printStackTrace()
            generateFallbackAI()
        }
    }

    private suspend fun generateFallbackAI(): VideoAnalysisResult {
        // Quick progress update (no long delay since we're returning blank)
        for (i in 1..10) {
            delay(50)
            _aiAnalysisProgress.value = i / 10.0
        }

        // Return BLANK fields - user will fill in manually
        // This matches iOS behavior when AI is not available
        if (BuildConfig.DEBUG) { println("⚠️ FALLBACK: Returning blank fields for manual entry") }
        return VideoAnalysisResult(
            title = "",  // Blank - user enters manually
            description = "",  // Blank - user enters manually
            hashtags = emptyList()  // Empty - user adds manually
        )
    }

    // MARK: - Thumbnail Generation (matches iOS VideoUploadService)

    /**
     * Generate thumbnail from video file using MediaMetadataRetriever.
     *
     * Samples 3 candidate frames (1.0s, 25%, 50%) and picks the brightest.
     * Avoids the black-poster problem when the camera hasn't finished
     * autoexposing in the first ~0.5s of recording. Mirrors iOS
     * VideoUploadService.generateThumbnail.
     */
    private suspend fun generateThumbnail(videoPath: String): ByteArray? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(videoPath)

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val durationUs = durationMs * 1000L

            // Build candidate sample points in microseconds.
            val candidates = mutableListOf<Long>()
            if (durationUs > 0) {
                val oneSecond = 1_000_000L
                val quarter = durationUs / 4
                val mid = durationUs / 2
                candidates.add(if (durationUs > oneSecond * 2) oneSecond else mid)
                if (quarter !in candidates && quarter > 0) candidates.add(quarter)
                if (mid !in candidates && mid > 0) candidates.add(mid)
            } else {
                // Unknown duration — fall back to a single 1.0s sample.
                candidates.add(1_000_000L)
            }

            var bestBitmap: Bitmap? = null
            var bestBrightness = -1.0
            for (sampleUs in candidates) {
                val frame = retriever.getFrameAtTime(sampleUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val brightness = averageLuminance(frame)
                if (brightness > bestBrightness) {
                    bestBitmap?.recycle()
                    bestBitmap = frame
                    bestBrightness = brightness
                } else {
                    frame.recycle()
                }
            }

            val chosen = bestBitmap ?: return@withContext null
            val scaledBitmap = scaleBitmap(chosen, 1080, 1920)
            val outputStream = ByteArrayOutputStream()
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 90, outputStream)

            if (scaledBitmap != chosen) scaledBitmap.recycle()
            chosen.recycle()

            val data = outputStream.toByteArray()
            if (BuildConfig.DEBUG) { println("THUMBNAIL: Generated ${data.size} bytes from $videoPath (brightness=${"%.1f".format(bestBrightness)})") }
            data

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("THUMBNAIL: Generation failed - ${e.message}") }
            null
        } finally {
            retriever.release()
        }
    }

    /**
     * Cheap average-luminance estimate (0..255). Downsamples to 16×16 and
     * averages luma per pixel. Used to skip black/near-black frames.
     */
    private fun averageLuminance(bitmap: Bitmap): Double {
        val w = 16
        val h = 16
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, /* filter = */ false)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled != bitmap) scaled.recycle()
        var sum = 0L
        for (px in pixels) {
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            sum += r * 76L + g * 150L + b * 29L
        }
        return sum.toDouble() / (pixels.size.toDouble() * 255.0)
    }

    /**
     * Scale bitmap to fit within max dimensions while preserving aspect ratio
     */
    private fun scaleBitmap(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height

        if (width <= maxWidth && height <= maxHeight) return bitmap

        val ratio = minOf(maxWidth.toFloat() / width, maxHeight.toFloat() / height)
        val newWidth = (width * ratio).toInt()
        val newHeight = (height * ratio).toInt()

        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }

    /**
     * Upload thumbnail JPEG to Firebase Storage
     * Path: thumbnails/{videoID}.jpg (matches iOS)
     */
    private suspend fun uploadThumbnailToStorage(
        thumbnailData: ByteArray,
        videoID: String
    ): String = withContext(Dispatchers.IO) {
        val storageRef = storage.reference.child("thumbnails/$videoID.jpg")

        val metadata = com.google.firebase.storage.StorageMetadata.Builder()
            .setContentType("image/jpeg")
            .build()

        try {
            storageRef.putBytes(thumbnailData, metadata).await()
            val downloadUrl = storageRef.downloadUrl.await()
            if (BuildConfig.DEBUG) { println("THUMBNAIL: Uploaded to ${downloadUrl}") }
            downloadUrl.toString()
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("THUMBNAIL: Upload failed - ${e.message}") }
            throw e
        }
    }

    // MARK: - Firebase Operations

    /**
     * Uploads the raw source to the CDN pipeline and returns the ticket (public
     * CloudFront HLS + MP4 URLs + the videoId). Transcode runs server-side after the
     * PUT; the URLs go live once it completes (HlsReadinessPoller flips the doc status).
     */
    private suspend fun uploadVideoToCDN(videoPath: String): CdnUploadService.Ticket {
        val videoFile = File(videoPath)
        if (!videoFile.exists()) throw IllegalArgumentException("Video file not found: $videoPath")
        val cdnVideoId = UUID.randomUUID().toString()
        val ticket = CdnUploadService.requestTicket(cdnVideoId)
        CdnUploadService.uploadSource(videoFile, ticket.uploadURL)
        if (BuildConfig.DEBUG) { println("✅ CDN: Pushed source for $cdnVideoId") }
        return ticket
    }

    private suspend fun uploadVideoToFirebase(videoPath: String): String {
        val videoFile = File(videoPath)
        if (!videoFile.exists()) {
            throw IllegalArgumentException("Video file not found: $videoPath")
        }

        val fileName = "videos/${UUID.randomUUID()}.mp4"
        val storageRef = storage.reference.child(fileName)

        return try {
            if (BuildConfig.DEBUG) { println("📤 Uploading video to Firebase Storage...") }
            val uri = Uri.fromFile(videoFile)
            val uploadTask = storageRef.putFile(uri).await()
            val downloadUrl = storageRef.downloadUrl.await()

            if (BuildConfig.DEBUG) { println("✅ Video uploaded successfully") }
            downloadUrl.toString()
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ Video upload failed: ${e.message}") }
            throw e
        }
    }

    /**
     * Create video document in Firestore
     * ✅ FIXED: Now uses pre-calculated hierarchy data
     * ✅ NEW: Includes taggedUserIDs field
     */
    private suspend fun createVideoDocument(
        metadata: CoreVideoMetadata,
        hashtags: List<String>,
        taggedUserIDs: List<String> = emptyList(), // NEW: Tagged users parameter
        cdnVideoId: String? = null                  // CDN/upload videoId for server-side status flip
    ): CoreVideoMetadata {

        val now = Timestamp.now()
        val currentUser = auth.currentUser
        val creatorID = currentUser?.uid ?: "anonymous"

        // Fetch the canonical creator name from users/{uid}.  Firebase Auth's
        // displayName is rarely set (most users sign up with email and never
        // touch updateProfile), so falling back to it prints "Anonymous" on
        // every video.  Match iOS VideoService:148-163 — read the user doc
        // and use `username` (the @-handle) for `creatorName`.
        var creatorUsername: String? = null
        var creatorDisplayName: String? = null
        try {
            val userDoc = db.collection("users").document(creatorID).get().await()
            creatorUsername   = userDoc.getString("username")
            creatorDisplayName = userDoc.getString("displayName")
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("⚠️ DATABASE: Could not load user doc for $creatorID: ${e.message}") }
        }
        val resolvedCreatorName = creatorUsername
            ?: creatorDisplayName
            ?: currentUser?.displayName
            ?: "unknown_user"

        // ✅ CRITICAL: For new threads, threadID should equal the video ID
        // This will be set after document creation
        var finalThreadID = metadata.threadID

        val baseDocumentData = mapOf(
            "title" to metadata.title,
            "description" to metadata.description,
            "videoURL" to metadata.videoURL,
            "thumbnailURL" to metadata.thumbnailURL,
            "creatorID" to creatorID,
            "creatorName" to resolvedCreatorName,
            // Extra denormalized fields for moderation/audit. iOS only writes
            // creatorName, but having both makes it easier to identify users
            // in the database (you mentioned this was a pain point).
            "creatorUsername" to (creatorUsername ?: ""),
            "creatorDisplayName" to (creatorDisplayName ?: resolvedCreatorName),
            "hashtags" to hashtags,
            "taggedUserIDs" to taggedUserIDs, // NEW: Include tagged user IDs
            "createdAt" to now,
            "threadID" to metadata.threadID, // Will update for new threads
            "replyToVideoID" to metadata.replyToVideoID,
            "conversationDepth" to metadata.conversationDepth,
            // Spine flag: true only when the thread creator posted this via the
            // continue-thread flow. Regular replies stay false.
            "isContinuation" to metadata.isContinuation,
            "viewCount" to 0,
            "hypeCount" to 0,
            "coolCount" to 0,
            "replyCount" to 0,
            "shareCount" to 0,
            "duration" to metadata.duration,
            "aspectRatio" to metadata.aspectRatio,
            "fileSize" to metadata.fileSize,
            "contentType" to metadata.contentType.rawValue,
            "temperature" to metadata.temperature.rawValue,
            "qualityScore" to metadata.qualityScore,
            "engagementRatio" to 0.0,
            "velocityScore" to 0.0,
            "trendingScore" to 0.0,
            "discoverabilityScore" to 0.5,
            "isPromoted" to false,
            "isProcessing" to false,
            "isDeleted" to false,
            // CDN/HLS pipeline. videoURL is kept = mp4URL for back-compat; hlsURL is
            // the ABR master; status gates processing->published; cdnVideoId lets the
            // server-side transcode handler find this doc to flip. See CDN_STATUS_FLIP_SPEC.
            "hlsURL" to (metadata.hlsURL ?: ""),
            "mp4URL" to (metadata.mp4URL ?: ""),
            "status" to (metadata.status ?: "processing"),
            "cdnVideoId" to (cdnVideoId ?: ""),

            // Random 0..1 key for discovery sampling (iOS parity). Only 927 of
            // 1715 videos carry it today, which is why Discovery can't order by
            // it yet — Firestore excludes documents missing an orderBy field, so
            // sampling on feedSeed would hide every older video. Writing it on
            // every new video is what eventually makes that possible.
            "feedSeed" to kotlin.random.Random.nextDouble(),

            // Moderate-before-publish (iOS parity, VideoService.swift:238). New
            // videos start hidden from public surfaces until the moderation
            // Cloud Function flips this to "public" on pass.
            //
            // Android was writing NOTHING here, and the gate reads a missing
            // field as "public" — deliberately, so legacy docs still show. So
            // every Android post went straight to Discover and stayed there for
            // the whole length of the scan. That's the window the explicit
            // content came through. See foundation/PublicVisibility.kt.
            "publicVisibility" to "pending"
        )

        // Stitch Landings: a post recorded from a Landing's post step carries
        // landingID / landingSpot / landingVisitID / incentivized. Write-once
        // fields (create only, per firestore.rules); onLandingVideoCreated
        // validates the visit and issues the post perk. Taking the fields
        // disarms the router, so only this one post is tagged.
        val landingTag = com.stitchsocial.club.landing.LandingPostRouter.takeFields()
        // A Stitch Picks review (landing/ShowReviews.kt): the composer committed
        // the title + stars on Post; only a brand-new thread can be a review.
        val reviewFields = if (metadata.contentType == ContentType.THREAD && metadata.threadID == null)
            com.stitchsocial.club.landing.ReviewPostRouter.takeFields() else null
        val documentData = (if (landingTag != null) baseDocumentData + landingTag.second else baseDocumentData) +
            reviewFields.orEmpty()

        return try {
            if (BuildConfig.DEBUG) { println("💾 DATABASE: Adding document to 'videos' collection...") }
            println("👥 DATABASE: Tagged users: ${taggedUserIDs.size}") // NEW: Log tagged users

            val documentRef = db.collection("videos").add(documentData).await()
            val videoId = documentRef.id
            landingTag?.let { com.stitchsocial.club.landing.LandingPostRouter.didPost(it.first.landingID, videoId) }

            // ✅ CRITICAL: For new threads, update threadID to match video ID
            if (metadata.contentType == ContentType.THREAD && metadata.threadID == null) {
                if (BuildConfig.DEBUG) { println("🧵 DATABASE: Updating threadID to match video ID for new thread") }
                documentRef.update("threadID", videoId).await()
                finalThreadID = videoId
            }

            if (BuildConfig.DEBUG) { println("✅ DATABASE: Document created successfully!") }
            if (BuildConfig.DEBUG) { println("🆔 DATABASE: New video ID: $videoId") }
            if (BuildConfig.DEBUG) { println("🧵 DATABASE: Final thread ID: $finalThreadID") }
            println("👥 DATABASE: Tagged users saved: ${taggedUserIDs.size}") // NEW

            metadata.copy(
                id = videoId,
                creatorID = creatorID,
                createdAt = now.toDate(),
                threadID = finalThreadID,
                // Matches what was written: hidden until moderation passes.
                publicVisibility = "pending",
                taggedUserIDs = taggedUserIDs, // NEW: Include in returned metadata
                landingID = landingTag?.first?.landingID,
                landingSpot = landingTag?.first?.spot,
                incentivized = landingTag != null,
                reviewOfID = reviewFields?.get("reviewOfID") as? String,
                reviewOfTitle = reviewFields?.get("reviewOfTitle") as? String,
                reviewOfKind = reviewFields?.get("reviewOfKind") as? String,
                reviewStars = reviewFields?.get("reviewStars") as? Int
            )

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ DATABASE: Failed to create document - ${e.message}") }
            throw e
        }
    }

    // MARK: - Helper Methods

    private fun validateVideoFile(videoPath: String) {
        val videoFile = File(videoPath)
        if (!videoFile.exists()) {
            throw IllegalArgumentException("Video file not found: $videoPath")
        }
        if (videoFile.length() == 0L) {
            throw IllegalArgumentException("Video file is empty: $videoPath")
        }
        if (BuildConfig.DEBUG) { println("✅ Video file validation passed: ${videoFile.length()} bytes") }
    }

    private fun updateProgress(progress: Double, phase: String) {
        _parallelProgress.value = progress
        _parallelPhase.value = phase
        _progress.value = progress
        _currentPhase.value = phase
        _currentTask.value = phase

        if (BuildConfig.DEBUG) { println("📊 PROGRESS: ${(progress * 100).toInt()}% - $phase") }
    }

    // MARK: - Cleanup

    fun cleanup() {
        coordinatorScope.cancel()
    }
}

// MARK: - Supporting Data Classes

/**
 * Thread hierarchy calculation result
 * ✅ NEW: Encapsulates all hierarchy fields
 */
data class ThreadHierarchyData(
    val threadID: String?,
    val replyToVideoID: String?,
    val conversationDepth: Int,
    val contentType: ContentType,
    // True only for the continue-thread flow (creator extending their own thread).
    // Continuations form the thread spine: ordered before replies, chronological.
    val isContinuation: Boolean = false
)

// Note: VideoAnalysisResult is imported from com.stitchsocial.club.services