/*
 * HomeFeedService.kt - Deep Discovery Feed Service
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * FULL iOS PARITY: HomeFeedService.swift
 * Features:
 *   - Deep time-based discovery (recent 40%, medium 30%, older 20%, deep cuts 10%)
 *   - Seen-video exclusion via FeedViewHistory
 *   - Follower rotation (ensures all followed users get coverage)
 *   - Deduplication across time tiers
 *   - Load more with exclusion of already-loaded videos
 *   - Session resume support
 *   - Children preloading around current position
 */

package com.stitchsocial.club.services

import android.content.Context
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.stitchsocial.club.firebase.FirebaseSchema
import com.stitchsocial.club.foundation.CoreVideoMetadata
import com.stitchsocial.club.foundation.ThreadData
import com.stitchsocial.club.foundation.ContentType
import com.stitchsocial.club.foundation.Temperature
import com.stitchsocial.club.foundation.threadOrdered
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.util.Date
import com.stitchsocial.club.BuildConfig

class HomeFeedService(
    private val videoService: VideoServiceImpl,
    private val userService: UserService,
    private val context: Context
) {
    private val db = FirebaseFirestore.getInstance("stitchfin")
    private val viewHistory: FeedViewHistory? get() = FeedViewHistory.shared

    // Feed state
    private var currentFeed: MutableList<ThreadData> = mutableListOf()
    private val currentFeedVideoIDs: MutableSet<String> = mutableSetOf()
    private var hasMoreContent: Boolean = true

    /** Consecutive pages that filtered down to nothing — see loadMoreContent. */
    private var emptyPasses: Int = 0
    private val MAX_EMPTY_PASSES = 3
    private var isLoading: Boolean = false

    // Follower rotation
    private var allFollowerIDs: List<String> = emptyList()

    // Configuration (matches iOS)
    private val defaultFeedSize = 40
    private val triggerLoadThreshold = 10
    private val maxCachedThreads = 300

    // Following cache
    private var cachedFollowingIDs: List<String> = emptyList()
    private var followingIDsCacheTime: Long = 0
    private val followingCacheExpiration = 300_000L // 5 minutes

    // Children cache for preloading
    private val childrenCache: MutableMap<String, List<CoreVideoMetadata>> = mutableMapOf()

    // MARK: - Primary Feed Loading (Deep Discovery)

    suspend fun loadFeed(userID: String, limit: Int = 40): List<ThreadData> {
        return loadFeedWithDeepDiscovery(userID, limit)
    }

    private suspend fun loadFeedWithDeepDiscovery(userID: String, limit: Int = 40): List<ThreadData> {
        isLoading = true

        try {
            if (BuildConfig.DEBUG) { println("🔍 DEEP DISCOVERY: Loading diverse feed for user $userID") }

            val followingIDs = getCachedFollowingIDs(userID)
            if (followingIDs.isEmpty()) {
                if (BuildConfig.DEBUG) { println("🔍 DEEP DISCOVERY: No following found") }
                return emptyList()
            }

            allFollowerIDs = followingIDs
            if (BuildConfig.DEBUG) { println("🔍 DEEP DISCOVERY: Found ${followingIDs.size} following users") }

            val recentlySeenIDs = viewHistory?.getRecentlySeenVideoIDs() ?: emptySet()
            if (BuildConfig.DEBUG) { println("🔍 DEEP DISCOVERY: Excluding ${recentlySeenIDs.size} recently seen videos") }

            // The four time ranges at once. They were read one after another,
            // ~4s each on a phone, so Home sat on "Loading feed..." for ~18s
            // after launch. None depends on another — duplicates are removed
            // below — so the wait is now the slowest one.
            // 40% recent (7 days) · 30% 7–30 days · 20% 30–90 days · 10% 90–365 days
            val (recentThreads, mediumOldThreads, olderThreads, deepCutThreads) = coroutineScope {
                listOf(
                    async { getRecentContent(followingIDs, (limit * 0.4).toInt(), recentlySeenIDs) },
                    async { getMediumOldContent(followingIDs, (limit * 0.3).toInt(), recentlySeenIDs) },
                    async { getOlderContent(followingIDs, (limit * 0.2).toInt(), recentlySeenIDs) },
                    async { getDeepCutContent(followingIDs, (limit * 0.1).toInt(), recentlySeenIDs) }
                ).awaitAll()
            }
            if (BuildConfig.DEBUG) {
                println("🔍 DEEP DISCOVERY: Loaded ${recentThreads.size} recent, ${mediumOldThreads.size} medium-old, ${olderThreads.size} older, ${deepCutThreads.size} deep cut threads")
            }
            val allThreads = recentThreads + mediumOldThreads + olderThreads + deepCutThreads

            val dedupedThreads = deduplicateThreads(allThreads)
            val shuffledThreads = dedupedThreads.shuffled()

            currentFeed = shuffledThreads.toMutableList()
            currentFeedVideoIDs.clear()
            currentFeedVideoIDs.addAll(shuffledThreads.map { it.parentVideo.id })

            if (BuildConfig.DEBUG) { println("✅ DEEP DISCOVERY: Loaded ${shuffledThreads.size} total threads with diverse time range") }
            return shuffledThreads

        } finally {
            isLoading = false
        }
    }

    // MARK: - Time-Based Content Loading

    private suspend fun getRecentContent(
        followingIDs: List<String>, limit: Int, excludeVideoIDs: Set<String>
    ): List<ThreadData> {
        val sevenDaysAgo = Date(System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
        return getContentInTimeRange(followingIDs, sevenDaysAgo, Date(), limit, excludeVideoIDs)
    }

    private suspend fun getMediumOldContent(
        followingIDs: List<String>, limit: Int, excludeVideoIDs: Set<String>
    ): List<ThreadData> {
        val thirtyDaysAgo = Date(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
        val sevenDaysAgo = Date(System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
        return getContentInTimeRange(followingIDs, thirtyDaysAgo, sevenDaysAgo, limit, excludeVideoIDs)
    }

    private suspend fun getOlderContent(
        followingIDs: List<String>, limit: Int, excludeVideoIDs: Set<String>
    ): List<ThreadData> {
        val ninetyDaysAgo = Date(System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000)
        val thirtyDaysAgo = Date(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
        return getContentInTimeRange(followingIDs, ninetyDaysAgo, thirtyDaysAgo, limit, excludeVideoIDs)
    }

    private suspend fun getDeepCutContent(
        followingIDs: List<String>, limit: Int, excludeVideoIDs: Set<String>
    ): List<ThreadData> {
        val yearAgo = Date(System.currentTimeMillis() - 365L * 24 * 60 * 60 * 1000)
        val ninetyDaysAgo = Date(System.currentTimeMillis() - 90L * 24 * 60 * 60 * 1000)
        return getContentInTimeRange(followingIDs, yearAgo, ninetyDaysAgo, limit, excludeVideoIDs)
    }

    private suspend fun getContentInTimeRange(
        followingIDs: List<String>,
        startDate: Date,
        endDate: Date,
        limit: Int,
        excludeVideoIDs: Set<String>
    ): List<ThreadData> {
        if (followingIDs.isEmpty()) return emptyList()

        // Each chunk can contribute at most `limit` threads, plus a few the
        // filters below drop. It asked every chunk for 3× (min 30) — with 226
        // follows that's ~400 full video docs to keep 16, and processing them
        // was most of an 18s Home load on a budget phone.
        val fetchLimit = (limit + 6).toLong()

        return try {
            // EVERY followed creator, chunked and run in parallel — not a sample.
            //
            // This used to query ONE rotating batch of 15 out of however many
            // people you follow. Follow 228 and it asked about 15 of them, and
            // roughly half of any given batch are creators who have never
            // posted, so the feed regularly came back empty or nearly empty:
            // "not seeing all my follows, no videos".
            //
            // The rotation didn't help either. It shuffled the list FRESH on
            // every call and then indexed into it with a running counter, so the
            // counter pointed into a different permutation each time — random
            // sampling wearing a rotation's clothes, with no guarantee anyone
            // was ever covered.
            //
            // 30 is Firestore's `in` ceiling, so 228 follows is 8 parallel
            // queries. VideoService.getFeedVideos already fans out this way.
            val documents = coroutineScope {
                followingIDs.chunked(30).map { chunk ->
                    async {
                        try {
                            db.collection(FirebaseSchema.Collections.VIDEOS)
                                .whereIn(FirebaseSchema.VideoDocument.CREATOR_ID, chunk)
                                .whereEqualTo(FirebaseSchema.VideoDocument.CONVERSATION_DEPTH, 0)
                                .whereGreaterThanOrEqualTo(FirebaseSchema.VideoDocument.CREATED_AT, Timestamp(startDate))
                                .whereLessThan(FirebaseSchema.VideoDocument.CREATED_AT, Timestamp(endDate))
                                .orderBy(FirebaseSchema.VideoDocument.CREATED_AT, Query.Direction.DESCENDING)
                                .limit(fetchLimit)
                                .get()
                                .await()
                                .documents
                        } catch (e: Exception) {
                            // One bad chunk must not empty the whole feed.
                            if (BuildConfig.DEBUG) { println("⚠️ FEED: chunk failed — ${e.message}") }
                            emptyList<com.google.firebase.firestore.DocumentSnapshot>()
                        }
                    }
                }.awaitAll().flatten()
            }
                // Chunks are each sorted; the union is not. Sort before the
                // limit or "newest first" silently becomes "newest within
                // whichever chunk answered first".
                .sortedByDescending { it.getTimestamp(FirebaseSchema.VideoDocument.CREATED_AT)?.toDate() }

            val threads = mutableListOf<ThreadData>()
            val blockedIDs = BlockService.shared.blockedUserIds.value
            for (document in documents) {
                val videoID = document.getString(FirebaseSchema.VideoDocument.ID) ?: document.id
                if (excludeVideoIDs.contains(videoID)) continue
                if (currentFeedVideoIDs.contains(videoID)) continue

                // Skip videos hidden by moderation (Rekognition flagged/blocked).
                val publicVisibility = document.getString("publicVisibility") ?: "public"
                if (publicVisibility != "public") continue

                // Teens see only what moderation marked teen-safe. Checked here
                // as well as in the decode so a skipped video never counts
                // against the page size.
                if (!TeenSafety.allows(document.data)) continue

                // Episode parts, not posts. They're written to top-level `videos`
                // so engagement can reach them, so every post list has to exclude
                // them or one episode fills the feed with N entries.
                if (document.getBoolean("isCollectionSegment") == true) continue

                // Event moments and the POVs stitched onto them are in-room only
                // until the host records the next moment, which locks this one and
                // publishes it. Recap and promo are public from the start.
                val evID = document.getString("eventId")
                if (!evID.isNullOrBlank() &&
                    document.getBoolean("isEventRecap") != true &&
                    document.getBoolean("isEventPromo") != true &&
                    document.getBoolean("eventMomentPublished") != true
                ) continue

                // Skip blocked users' content (App Store Guideline 1.2 / Play UGC).
                val creatorID = document.getString(FirebaseSchema.VideoDocument.CREATOR_ID) ?: ""
                if (blockedIDs.contains(creatorID)) continue

                val thread = createThreadFromDocument(document)
                if (thread != null) {
                    threads.add(thread)
                    if (threads.size >= limit) break
                }
            }
            threads
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("⚠️ DEEP DISCOVERY: Time range query failed — ${e.message}") }
            emptyList()
        }
    }

    // MARK: - Deduplication

    private fun deduplicateThreads(threads: List<ThreadData>): List<ThreadData> {
        val seen = mutableSetOf<String>()
        return threads.filter { thread ->
            if (seen.contains(thread.parentVideo.id)) {
                false
            } else {
                seen.add(thread.parentVideo.id)
                true
            }
        }
    }

    // MARK: - Load More Content

    suspend fun loadMoreContent(userID: String): List<ThreadData> {
        if (isLoading) return currentFeed
        isLoading = true

        try {
            val recentlySeenIDs = viewHistory?.getRecentlySeenVideoIDs() ?: emptySet()
            val exclusionSet = recentlySeenIDs.toMutableSet()
            exclusionSet.addAll(currentFeedVideoIDs)

            val followingIDs = getCachedFollowingIDs(userID)
            val newThreads = mutableListOf<ThreadData>()

            newThreads.addAll(getRecentContent(followingIDs, 15, exclusionSet))
            newThreads.addAll(getMediumOldContent(followingIDs, 10, exclusionSet))
            newThreads.addAll(getOlderContent(followingIDs, 10, exclusionSet))
            newThreads.addAll(getDeepCutContent(followingIDs, 5, exclusionSet))

            // Deduplicate and shuffle
            val seen = mutableSetOf<String>()
            val shuffledNew = newThreads.shuffled().filter { thread ->
                if (seen.contains(thread.id)) {
                    false
                } else {
                    seen.add(thread.id)
                    true
                }
            }

            if (shuffledNew.isNotEmpty()) {
                currentFeed.addAll(shuffledNew)
                currentFeedVideoIDs.addAll(shuffledNew.map { it.parentVideo.id })

                // Trim if over max
                if (currentFeed.size > maxCachedThreads) {
                    val toRemove = currentFeed.size - maxCachedThreads
                    val removed = currentFeed.take(toRemove)
                    currentFeed = currentFeed.drop(toRemove).toMutableList()
                    removed.forEach { currentFeedVideoIDs.remove(it.parentVideo.id) }
                }

                emptyPasses = 0
                if (BuildConfig.DEBUG) { println("✅ DEEP DISCOVERY: Added ${shuffledNew.size} diverse threads") }
            } else {
                // An empty page is not an empty library.
                //
                // Every tier filters AFTER fetching — moderation, blocks, and
                // TeenSafety. For a teen that filter is brutal: 124 of 1650
                // videos are teen-safe today, so a page can easily contain none
                // of them. Recycling on the first such page means a teen sees
                // the same handful of clips loop, which reads as a bug rather
                // than as a thin feed.
                //
                // Give it a few more pages before falling back to recycling.
                emptyPasses += 1
                if (emptyPasses >= MAX_EMPTY_PASSES) {
                    // Never dead-end. Endless scroll.
                    recycleExistingFeed()
                }
            }

            return currentFeed
        } finally {
            isLoading = false
        }
    }

    // MARK: - Endless Scroll Recycle

    /**
     * When no new content is available, shuffle and re-append existing feed.
     * Ensures the user never hits a dead-end.
     * Clears seen exclusion set so recycled content can re-enter discovery queries next time.
     */
    private fun recycleExistingFeed() {
        if (currentFeed.isEmpty()) return

        val recycled = currentFeed.shuffled()
        currentFeed.addAll(recycled)

        // Clear the exclusion set so next loadMore can find "new" old content
        currentFeedVideoIDs.clear()
        currentFeedVideoIDs.addAll(currentFeed.map { it.parentVideo.id })


        if (BuildConfig.DEBUG) { println("🔄 ENDLESS SCROLL: Recycled ${recycled.size} threads") }
    }

    // MARK: - Thread Creation from Document

    private fun createThreadFromDocument(document: DocumentSnapshot): ThreadData? {
        val data = document.data ?: return null

        // The teen lane, at the one place every home-feed video is decoded —
        // the post loop above and the reply loader below both come through
        // here, so neither has to remember. No-op for an adult viewer.
        if (!TeenSafety.allows(data)) return null

        try {
            val id = data[FirebaseSchema.VideoDocument.ID] as? String ?: document.id
            val title = data[FirebaseSchema.VideoDocument.TITLE] as? String ?: ""
            val description = data[FirebaseSchema.VideoDocument.DESCRIPTION] as? String ?: ""
            val videoURL = data[FirebaseSchema.VideoDocument.VIDEO_URL] as? String ?: ""
            val thumbnailURL = data[FirebaseSchema.VideoDocument.THUMBNAIL_URL] as? String ?: ""
            val creatorID = data[FirebaseSchema.VideoDocument.CREATOR_ID] as? String ?: ""
            val creatorName = data[FirebaseSchema.VideoDocument.CREATOR_NAME] as? String ?: "Unknown"
            val createdAt = (data[FirebaseSchema.VideoDocument.CREATED_AT] as? Timestamp)?.toDate() ?: Date()
            val threadID = data[FirebaseSchema.VideoDocument.THREAD_ID] as? String ?: id
            val conversationDepth = (data[FirebaseSchema.VideoDocument.CONVERSATION_DEPTH] as? Long)?.toInt() ?: 0

            val viewCount = (data[FirebaseSchema.VideoDocument.VIEW_COUNT] as? Long)?.toInt() ?: 0
            val hypeCount = (data[FirebaseSchema.VideoDocument.HYPE_COUNT] as? Long)?.toInt() ?: 0
            val coolCount = (data[FirebaseSchema.VideoDocument.COOL_COUNT] as? Long)?.toInt() ?: 0
            val replyCount = (data[FirebaseSchema.VideoDocument.REPLY_COUNT] as? Long)?.toInt() ?: 0
            val shareCount = (data[FirebaseSchema.VideoDocument.SHARE_COUNT] as? Long)?.toInt() ?: 0
            val lastEngagementAt = (data[FirebaseSchema.VideoDocument.LAST_ENGAGEMENT_AT] as? Timestamp)?.toDate()

            val duration = data[FirebaseSchema.VideoDocument.DURATION] as? Double ?: 0.0
            val aspectRatio = com.stitchsocial.club.foundation.MediaFit.aspectFrom(data[FirebaseSchema.VideoDocument.ASPECT_RATIO]) ?: (9.0 / 16.0)
            val fileSize = data[FirebaseSchema.VideoDocument.FILE_SIZE] as? Long ?: 0L

            @Suppress("UNCHECKED_CAST")
            val hashtags = (data[FirebaseSchema.VideoDocument.HASHTAGS] as? List<String>)?.map { it.lowercase() } ?: emptyList()

            val temperatureStr = data[FirebaseSchema.VideoDocument.TEMPERATURE] as? String ?: "WARM"
            val temperature = try { Temperature.valueOf(temperatureStr.uppercase()) } catch (_: Exception) { Temperature.WARM }

            val contentTypeStr = data[FirebaseSchema.VideoDocument.CONTENT_TYPE] as? String ?: "THREAD"
            val contentType = try { ContentType.valueOf(contentTypeStr.uppercase()) } catch (_: Exception) { ContentType.THREAD }

            val total = hypeCount + coolCount
            val engagementRatio = if (total > 0) hypeCount.toDouble() / total else 0.5

            val parentVideo = CoreVideoMetadata(
                id = id,
                title = title,
                description = description,
                videoURL = videoURL,
                thumbnailURL = thumbnailURL,
                creatorID = creatorID,
                creatorName = creatorName,
                createdAt = createdAt,
                hashtags = hashtags,
                threadID = threadID,
                replyToVideoID = data[FirebaseSchema.VideoDocument.REPLY_TO_VIDEO_ID] as? String,
                conversationDepth = conversationDepth,
                // Thread spine flag (continue-thread flow). Legacy docs -> false;
                // threadOrdered() applies the creatorID fallback for those.
                isContinuation = data["isContinuation"] as? Boolean ?: false,
                viewCount = viewCount,
                hypeCount = hypeCount,
                coolCount = coolCount,
                replyCount = replyCount,
                shareCount = shareCount,
                lastEngagementAt = lastEngagementAt,
                duration = duration,
                aspectRatio = aspectRatio,
                fileSize = fileSize,
                contentType = contentType,
                temperature = temperature,
                qualityScore = (data[FirebaseSchema.VideoDocument.QUALITY_SCORE] as? Long)?.toInt() ?: 50,
                engagementRatio = engagementRatio,
                velocityScore = data[FirebaseSchema.VideoDocument.VELOCITY_SCORE] as? Double ?: 0.0,
                trendingScore = data[FirebaseSchema.VideoDocument.TRENDING_SCORE] as? Double ?: 0.0,
                discoverabilityScore = data[FirebaseSchema.VideoDocument.DISCOVERABILITY_SCORE] as? Double ?: 0.5,
                isPromoted = data[FirebaseSchema.VideoDocument.IS_PROMOTED] as? Boolean ?: false,
                boostCoins = (data["boostCoins"] as? Number)?.toInt() ?: 0,
                boostExpiresAt = (data["boostExpiresAt"] as? com.google.firebase.Timestamp)?.toDate(),
                freeBoostExpiresAt = (data["freeBoostExpiresAt"] as? com.google.firebase.Timestamp)?.toDate(),
                primaryCategory = data["primaryCategory"] as? String,
                isProcessing = data["isProcessing"] as? Boolean ?: false,
                isDeleted = data["isDeleted"] as? Boolean ?: false,
                // Collab: who else is on this post.
                collaboratorIDs = (data["collaboratorIDs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                participantIDs = (data["participantIDs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                collaborators = com.stitchsocial.club.services.Collaborator.list(data["collaborators"]),
                collabBoost = com.stitchsocial.club.services.CollabBoost.from(data["collabBoost"]),
                // Landings: drives the "Posted for a perk" label.
                landingID = data["landingID"] as? String,
                landingSpot = data["landingSpot"] as? String,
                incentivized = data["incentivized"] as? Boolean ?: false,
                landingName = (data["landingName"] as? String)?.takeIf { it.isNotBlank() },
                landingSlug = (data["landingSlug"] as? String)?.takeIf { it.isNotBlank() },
                reviewOfID = (data["reviewOfID"] as? String)?.takeIf { it.isNotBlank() },
                reviewOfTitle = data["reviewOfTitle"] as? String,
                reviewOfKind = data["reviewOfKind"] as? String,
                reviewStars = (data["reviewStars"] as? Number)?.toInt(),
                // Promoted posts: the Sponsored label + CTA while a run is attached.
                promotion = com.stitchsocial.club.foundation.VideoPromotion.from(data["promotion"]),
                wasPromoted = data["wasPromoted"] as? Boolean ?: false,
                isFlyer = data["isFlyer"] as? Boolean ?: false,
                // Lets the author's own pending reply carry its "Under review" label.
                publicVisibility = data["publicVisibility"] as? String,
                // Invite first-post boost: the creator's "Boosted until" line.
                reachBoostUntil = (data["reachBoostUntil"] as? Timestamp)?.toDate()
            )

            return ThreadData(id = threadID, parentVideo = parentVideo, childVideos = emptyList())

        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("⚠️ HOME FEED: Failed to parse document ${document.id} — ${e.message}") }
            return null
        }
    }

    // MARK: - Load Thread Children

    suspend fun loadThreadChildren(threadID: String, threadCreatorID: String? = null): List<CoreVideoMetadata> {
        return try {
            val snapshot = db.collection(FirebaseSchema.Collections.VIDEOS)
                .whereEqualTo(FirebaseSchema.VideoDocument.THREAD_ID, threadID)
                .whereGreaterThan(FirebaseSchema.VideoDocument.CONVERSATION_DEPTH, 0)
                .orderBy(FirebaseSchema.VideoDocument.CONVERSATION_DEPTH, Query.Direction.ASCENDING)
                .orderBy(FirebaseSchema.VideoDocument.CREATED_AT, Query.Direction.ASCENDING)
                .limit(50)
                .get()
                .await()

            val blockedIDs = BlockService.shared.blockedUserIds.value
            val viewerID = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            val fetched = snapshot.documents.mapNotNull { doc ->
                val publicVisibility = doc.getString("publicVisibility") ?: "public"
                ThreadRefreshBus.reconcile(doc.id, publicVisibility, doc.getBoolean("isDeleted") == true)
                // Skip moderation-hidden replies on public surfaces — except
                // the viewer's OWN reply while it's pending, which only they see.
                val isOwnPending = publicVisibility == "pending" && !viewerID.isNullOrEmpty() &&
                    doc.getString(FirebaseSchema.VideoDocument.CREATOR_ID) == viewerID
                if (publicVisibility != "public" && !isOwnPending) return@mapNotNull null

                // Skip blocked users' replies (App Store Guideline 1.2 / Play UGC).
                val creatorID = doc.getString(FirebaseSchema.VideoDocument.CREATOR_ID) ?: ""
                if (blockedIDs.contains(creatorID)) return@mapNotNull null

                val thread = createThreadFromDocument(doc)
                thread?.parentVideo // Reuse the same parser, extract video
            }
            val children = ThreadRefreshBus.mergeOwnReplies(fetched, threadID = threadID, viewerID = viewerID)
                .threadOrdered(threadCreatorID ?: "") // spine (continuations) first, then ranked replies

            // Cache for preloading
            childrenCache[threadID] = children
            if (BuildConfig.DEBUG) { println("✅ HOME FEED: Loaded ${children.size} children for thread $threadID") }
            children
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) { println("❌ HOME FEED: Failed to load children for $threadID — ${e.message}") }
            emptyList()
        }
    }

    // MARK: - Children Preloading

    fun getCachedChildren(threadID: String): List<CoreVideoMetadata>? {
        return childrenCache[threadID]
    }

    /** Drop one thread's cached replies so the next read goes to Firestore. */
    fun invalidateChildren(threadID: String) {
        childrenCache.remove(threadID)
    }

    suspend fun preloadChildrenAround(currentIndex: Int, threads: List<ThreadData>) {
        val range = maxOf(0, currentIndex - 1)..minOf(threads.size - 1, currentIndex + 2)

        // Collect video URLs to prefetch to disk — stops re-streaming on every play
        val urlsToPrefetch = mutableListOf<String>()

        for (i in range) {
            val thread = threads[i]
            // Prefetch parent video URL
            if (thread.parentVideo.videoURL.isNotEmpty()) {
                urlsToPrefetch.add(thread.parentVideo.videoURL)
            }
            // Preload children metadata (existing behaviour)
            if (!childrenCache.containsKey(thread.id) && thread.parentVideo.replyCount > 0) {
                try {
                    val children = loadThreadChildren(thread.id, thread.parentVideo.creatorID)
                    // Also prefetch child video URLs
                    children.take(3).forEach { child ->
                        if (child.videoURL.isNotEmpty()) urlsToPrefetch.add(child.videoURL)
                    }
                } catch (_: Exception) {}
            }
        }

        // Fire-and-forget disk prefetch — matches Swift VideoDiskCache.prefetchVideos()
        if (urlsToPrefetch.isNotEmpty()) {
            com.stitchsocial.club.services.VideoDiskCache.prefetchVideos(urlsToPrefetch)
        }
    }

    // MARK: - Following IDs with Caching

    private suspend fun getCachedFollowingIDs(userID: String): List<String> {
        val now = System.currentTimeMillis()
        if (cachedFollowingIDs.isNotEmpty() && (now - followingIDsCacheTime) < followingCacheExpiration) {
            return cachedFollowingIDs
        }

        val followingIDs = userService.getFollowingIDs(userID)
        cachedFollowingIDs = followingIDs
        followingIDsCacheTime = now
        return followingIDs
    }

    fun getFollowingCount(): Int = cachedFollowingIDs.size

    // MARK: - Feed State

    fun shouldLoadMore(currentIndex: Int): Boolean {
        val remaining = currentFeed.size - currentIndex
        return remaining <= triggerLoadThreshold && !isLoading
    }

    fun getCurrentFeed(): List<ThreadData> = currentFeed.toList()

    fun clearFeed() {
        currentFeed.clear()
        currentFeedVideoIDs.clear()
        hasMoreContent = true
        emptyPasses = 0
        childrenCache.clear()
    }

    // MARK: - View History Tracking

    fun markVideoSeen(videoID: String) {
        viewHistory?.markVideoSeen(videoID)
    }

    fun saveCurrentPosition(itemIndex: Int, stitchIndex: Int, threadID: String?) {
        viewHistory?.saveFeedPosition(itemIndex, stitchIndex, threadID)
    }

    fun saveCurrentFeed(threads: List<ThreadData>) {
        viewHistory?.saveLastSessionFeed(threads)
    }
}