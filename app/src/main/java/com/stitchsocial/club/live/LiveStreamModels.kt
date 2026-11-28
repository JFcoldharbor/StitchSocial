package com.stitchsocial.club.live

import com.google.firebase.Timestamp

// ─────────────────────────────────────────────────────────────────────────────
// Data models for the live streaming module. Mirrors the iOS structures in
// LiveStream.swift so Firestore docs decode identically on both platforms.
//
// Firestore paths (same on both platforms):
//   communities/{creatorID}/streams/{streamID}            — stream doc
//   communities/{creatorID}/streams/{streamID}/chat       — chat messages
//   communities/{creatorID}/streams/{streamID}/videoComments — queue
//   communities/{creatorID}/streams/{streamID}/viewers    — presence
//
// Storage paths:
//   stream-clips/{creatorID}/{streamID}/{commentID}.mp4
//   stream-clips/{creatorID}/{streamID}/{commentID}_thumb.jpg
// ─────────────────────────────────────────────────────────────────────────────

enum class StreamStatus(val raw: String) {
    LIVE("live"),
    ENDED("ended"),
    CONNECTING("connecting");

    companion object {
        fun fromRaw(raw: String?): StreamStatus =
            entries.firstOrNull { it.raw == raw } ?: ENDED
    }
}

/// Duration tier mirrors iOS — each tier has a max duration in seconds. Spark
/// is the entry tier (30 min); higher tiers unlock as the creator completes
/// streams. Viewer doesn't enforce this — only the creator's start flow does.
enum class StreamDurationTier(val raw: String, val durationSeconds: Int, val displayName: String, val emoji: String) {
    SPARK("spark", 1800, "Spark", "✨"),
    FLAME("flame", 3600, "Flame", "🔥"),
    BLAZE("blaze", 7200, "Blaze", "💥"),
    INFERNO("inferno", 10_800, "Inferno", "🌋"),
    SUPERNOVA("supernova", 14_400, "Supernova", "🌟"),
    MARATHON("marathon", 21_600, "Marathon", "🏃"),
    LEGENDARY("legendary", 28_800, "Legendary", "👑");

    companion object {
        fun fromRaw(raw: String?): StreamDurationTier =
            entries.firstOrNull { it.raw == raw } ?: SPARK
    }
}

/// Decoded view of the `communities/{creatorID}/streams/{streamID}` doc.
/// `elapsedSeconds` is computed locally from `startedAt` so both creator and
/// viewer can render a timer without polling Firestore.
data class LiveStream(
    val id: String,
    val creatorID: String,
    val communityID: String,
    val channelName: String,
    val status: StreamStatus,
    val durationTier: StreamDurationTier,
    val startedAt: Timestamp?,
    val endedAt: Timestamp?,
    val viewerCount: Int,
    val hypeCount: Int,
    val totalCoinsSpent: Int,
    val creatorDisplayName: String,
    val creatorUsername: String,
) {
    val maxDurationSeconds: Int get() = durationTier.durationSeconds

    val elapsedSeconds: Int
        get() {
            val start = startedAt?.toDate()?.time ?: return 0
            return ((System.currentTimeMillis() - start) / 1000).toInt().coerceAtLeast(0)
        }

    val durationProgress: Double
        get() = elapsedSeconds.toDouble() / maxDurationSeconds.toDouble()

    companion object {
        fun fromDoc(id: String, data: Map<String, Any?>): LiveStream? {
            val creatorID = data["creatorID"] as? String ?: return null
            val communityID = data["communityID"] as? String ?: creatorID
            val channelName = data["channelName"] as? String ?: id

            return LiveStream(
                id = id,
                creatorID = creatorID,
                communityID = communityID,
                channelName = channelName,
                status = StreamStatus.fromRaw(data["status"] as? String),
                durationTier = StreamDurationTier.fromRaw(data["durationTier"] as? String),
                startedAt = data["startedAt"] as? Timestamp,
                endedAt = data["endedAt"] as? Timestamp,
                viewerCount = (data["viewerCount"] as? Number)?.toInt() ?: 0,
                hypeCount = (data["hypeCount"] as? Number)?.toInt() ?: 0,
                totalCoinsSpent = (data["totalCoinsSpent"] as? Number)?.toInt() ?: 0,
                creatorDisplayName = data["creatorDisplayName"] as? String ?: "",
                creatorUsername = data["creatorUsername"] as? String ?: "",
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// PiP mirror — read-only snapshot of the creator's currently-playing video
// comment, written onto the stream doc by `StreamQueueService.syncPipToStream`
// (iOS side, and eventually the Android creator service). Viewer parses this
// out of the same stream doc on every snapshot.
// ─────────────────────────────────────────────────────────────────────────────

/**
 * A hype / gift / tip announced to EVERYONE in the stream, mirrored on the
 * stream doc.
 *
 * The alert used to be read from the `hypeEvents` subcollection, which does not
 * work across platforms: iOS writes that event with a `sentAt` timestamp and
 * Android's listener orders by `createdAt`, and a Firestore orderBy silently
 * EXCLUDES documents missing the field. So an iPhone viewer's hype was invisible
 * to an Android creator — the query never returned it. The only alert that ever
 * showed was the sender's own, set locally at the moment of sending.
 *
 * Announcing on the stream doc removes the dependency on the ledger's schema
 * entirely: one shape, one listener, already open on both sides for the PiP.
 */
data class HypeAlertMirror(
    /** Unique per hype, so two identical gifts in a row still read as two. */
    val alertID: String,
    val senderID: String,
    val senderUsername: String,
    val hypeTypeRaw: String,
    val coins: Int,
) {
    val hypeType: StreamHypeType? get() = StreamHypeType.fromRaw(hypeTypeRaw)

    companion object {
        fun fromDoc(data: Map<String, Any?>): HypeAlertMirror? {
            val alertID = data["lastHypeAlertID"] as? String ?: return null
            val username = data["lastHypeSenderUsername"] as? String ?: return null
            if (alertID.isEmpty()) return null
            return HypeAlertMirror(
                alertID = alertID,
                senderID = data["lastHypeSenderID"] as? String ?: "",
                senderUsername = username,
                hypeTypeRaw = data["lastHypeType"] as? String ?: "",
                coins = (data["lastHypeCoins"] as? Number)?.toInt() ?: 0,
            )
        }
    }
}

data class PipMirrorState(
    val commentID: String,
    val videoURL: String,
    val authorUsername: String,
    val authorLevel: Int,
    val durationSeconds: Int,
    val playbackToken: String,
) {
    companion object {
        fun fromDoc(data: Map<String, Any?>): PipMirrorState? {
            val commentID = data["activePipCommentID"] as? String ?: return null
            val videoURL = data["activePipVideoURL"] as? String ?: return null
            val token = data["pipPlaybackToken"] as? String ?: return null
            if (videoURL.isEmpty()) return null
            return PipMirrorState(
                commentID = commentID,
                videoURL = videoURL,
                authorUsername = data["activePipAuthorUsername"] as? String ?: "",
                authorLevel = (data["activePipAuthorLevel"] as? Number)?.toInt() ?: 0,
                durationSeconds = (data["activePipDurationSeconds"] as? Number)?.toInt() ?: 0,
                playbackToken = token,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Stream chat message — flat doc in the `chat` subcollection. Mirrors iOS
// `StreamChatMessage`. Creator messages get a special render (gold username,
// crown emoji) on both platforms.
// ─────────────────────────────────────────────────────────────────────────────

data class StreamChatMessage(
    val id: String,
    val authorID: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorLevel: Int,
    val isCreator: Boolean,
    val body: String,
    /** "chat" / "text" / "system" / "freeHype" / "gift" / "thanks" — matches iOS. */
    val messageType: String,
    val createdAt: Timestamp?,
    /**
     * The author's supporter level with this creator — server-set on gift
     * lines, stamped by the author's app on their chat lines.
     */
    val supporterLevel: String? = null,
    /** Gift lines (server-written): which gift, and the run's ×N. */
    val giftID: String? = null,
    val combo: Int = 1,
) {
    val isSystem: Boolean get() = messageType == "system"
    val isGift: Boolean get() = messageType == "gift"
    val isFreeHype: Boolean get() = messageType == "freeHype"
    val isThanks: Boolean get() = messageType == "thanks"
    val supporter: SupporterLevel? get() = SupporterLevel.fromRaw(supporterLevel)
    val liveGift: LiveGift? get() = LiveGift.find(giftID)

    companion object {
        fun fromDoc(id: String, data: Map<String, Any?>): StreamChatMessage? {
            val authorID = data["authorID"] as? String ?: return null
            val body = data["body"] as? String ?: return null
            return StreamChatMessage(
                id = id,
                authorID = authorID,
                authorUsername = data["authorUsername"] as? String ?: "",
                authorDisplayName = data["authorDisplayName"] as? String ?: "",
                authorLevel = (data["authorLevel"] as? Number)?.toInt() ?: 0,
                isCreator = (data["isCreator"] as? Boolean) ?: false,
                body = body,
                messageType = data["messageType"] as? String ?: "chat",
                createdAt = data["createdAt"] as? Timestamp,
                supporterLevel = data["supporterLevel"] as? String,
                giftID = data["giftID"] as? String,
                combo = (data["combo"] as? Number)?.toInt() ?: 1,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Video comment — queued clip from a viewer. Same schema as iOS VideoComment.
// Viewer side uses this for submission; creator side reads pending entries
// from the queue subcollection and writes accept/reject status updates.
// ─────────────────────────────────────────────────────────────────────────────

enum class VideoCommentStatus(val raw: String) {
    PENDING("pending"),
    ACCEPTED("accepted"),
    DISPLAYED("displayed"),
    REJECTED("rejected");

    companion object {
        fun fromRaw(raw: String?): VideoCommentStatus =
            entries.firstOrNull { it.raw == raw } ?: PENDING
    }
}

data class VideoComment(
    val id: String,
    val streamID: String,
    val communityID: String,
    val authorID: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorLevel: Int,
    val videoURL: String,
    val thumbnailURL: String?,
    val durationSeconds: Int,
    val caption: String,
    val isPriority: Boolean,
    val priorityCoinsCost: Int,
    val status: VideoCommentStatus,
    val submittedAt: Timestamp?,
    val reviewedAt: Timestamp?,
) {
    companion object {
        const val MINIMUM_LEVEL = 5
        fun maxClipSeconds(forLevel: Int): Int = when {
            forLevel >= 50 -> 60
            forLevel >= 20 -> 30
            else -> 15
        }

        fun fromDoc(id: String, data: Map<String, Any?>): VideoComment? {
            val authorID = data["authorID"] as? String ?: return null
            val videoURL = data["videoURL"] as? String ?: return null
            return VideoComment(
                id = id,
                streamID = data["streamID"] as? String ?: "",
                communityID = data["communityID"] as? String ?: "",
                authorID = authorID,
                authorUsername = data["authorUsername"] as? String ?: "",
                authorDisplayName = data["authorDisplayName"] as? String ?: "",
                authorLevel = (data["authorLevel"] as? Number)?.toInt() ?: 0,
                videoURL = videoURL,
                thumbnailURL = data["thumbnailURL"] as? String,
                durationSeconds = (data["durationSeconds"] as? Number)?.toInt() ?: 0,
                caption = data["caption"] as? String ?: "",
                isPriority = (data["isPriority"] as? Boolean) ?: false,
                priorityCoinsCost = (data["priorityCoinsCost"] as? Number)?.toInt() ?: 0,
                status = VideoCommentStatus.fromRaw(data["status"] as? String),
                submittedAt = data["submittedAt"] as? Timestamp,
                reviewedAt = data["reviewedAt"] as? Timestamp,
            )
        }
    }
}
