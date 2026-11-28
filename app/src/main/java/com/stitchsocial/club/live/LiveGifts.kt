package com.stitchsocial.club.live

import android.content.Context
import android.util.Log
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.stitchsocial.club.R
import com.stitchsocial.club.community.CommunityXPService
import com.stitchsocial.club.community.CommunityXPSource
import com.stitchsocial.club.foundation.CoinError
import com.stitchsocial.club.services.HypeCoinService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.UUID

// ─────────────────────────────────────────────────────────────────────────────
// Live gifts: the catalog, supporter levels, the room state the stream doc
// carries (Top Gifters, glowing names, the pinned Legend, the last gift), and
// sending one. Mirrors iOS LiveGifts.swift.
//
// The server owns every price and every effect (StitchSocialFunctions
// gifts.js → gifts_send). This file only mirrors the catalog for display; if
// the two ever disagree, the server's price is what's charged.
// ─────────────────────────────────────────────────────────────────────────────

// MARK: - Catalog

enum class LiveGiftTier(val raw: String, val displayName: String, val blurb: String, val rank: Int) {
    TAPS("taps", "Taps", "Quick love. Combos stack in chat.", 1),
    POPS("pops", "Pops", "Slides in with your name and a ×N count.", 2),
    MOMENTS("moments", "Moments", "Plays in the middle of the stream. Your name glows for 10 min.", 3),
    TAKEOVERS("takeovers", "Takeovers", "Full screen for everyone. You’re in the stream recap.", 4),
    LEGENDS("legends", "Legends", "Full screen, pinned all stream, Hall of Fame, and a badge for good.", 5),
    BOOSTS("boosts", "Boosts", "XP boosts, pinned messages and more.", 0);

    /** Gifts at or above Takeovers ask "are you sure" before sending. */
    val needsConfirm: Boolean get() = rank >= TAKEOVERS.rank

    companion object {
        fun fromRaw(raw: String?): LiveGiftTier? = entries.firstOrNull { it.raw == raw }
    }
}

data class LiveGift(
    /** Server giftID. */
    val id: String,
    val name: String,
    val coins: Int,
    val tier: LiveGiftTier,
) {
    /** The original hype type for a boost, which carries its effect. */
    val boostType: StreamHypeType? get() = StreamHypeType.fromRaw(id)

    /** Drawable of the art, or null for boosts (they use their emoji). */
    val artRes: Int? get() = if (tier == LiveGiftTier.BOOSTS) null else GIFT_ART[id]

    companion object {
        val all: List<LiveGift> = listOf(
            LiveGift("spark", "Spark", 1, LiveGiftTier.TAPS),
            LiveGift("thread_spool", "Thread Spool", 3, LiveGiftTier.TAPS),
            LiveGift("needle_drop", "Needle Drop", 5, LiveGiftTier.TAPS),
            LiveGift("clap_back", "Clap Back", 9, LiveGiftTier.TAPS),
            LiveGift("stitch_patch", "Stitch Patch", 10, LiveGiftTier.POPS),
            LiveGift("mic_drop", "Mic Drop", 25, LiveGiftTier.POPS),
            LiveGift("heat_check", "Heat Check", 49, LiveGiftTier.POPS),
            LiveGift("gold_thimble", "Gold Thimble", 75, LiveGiftTier.POPS),
            LiveGift("boombox", "Boombox", 99, LiveGiftTier.POPS),
            LiveGift("sewing_machine", "Sewing Machine", 199, LiveGiftTier.MOMENTS),
            LiveGift("golden_shears", "Golden Shears", 299, LiveGiftTier.MOMENTS),
            LiveGift("hype_train", "Hype Train", 499, LiveGiftTier.MOMENTS),
            LiveGift("crown_patch", "Crown Patch", 999, LiveGiftTier.MOMENTS),
            LiveGift("stitch_jacket", "Stitch Jacket", 1999, LiveGiftTier.TAKEOVERS),
            LiveGift("neon_billboard", "Neon Billboard", 2999, LiveGiftTier.TAKEOVERS),
            LiveGift("launch", "Launch", 4999, LiveGiftTier.TAKEOVERS),
            LiveGift("main_stage", "Main Stage", 9999, LiveGiftTier.TAKEOVERS),
            LiveGift("meteor_shower", "Meteor Shower", 19999, LiveGiftTier.LEGENDS),
            LiveGift("stitch_galaxy", "Stitch Galaxy", 29999, LiveGiftTier.LEGENDS),
            LiveGift("golden_stitch", "The Golden Stitch", 49999, LiveGiftTier.LEGENDS),
        ) + StreamHypeType.entries.sortedBy { it.coinCost }.map {
            LiveGift(it.raw, it.displayName, it.coinCost, LiveGiftTier.BOOSTS)
        }

        fun find(id: String?): LiveGift? = if (id == null) null else all.firstOrNull { it.id == id }
        fun inTier(tier: LiveGiftTier): List<LiveGift> = all.filter { it.tier == tier }

        private val GIFT_ART: Map<String, Int> = mapOf(
            "spark" to R.drawable.gift_spark,
            "thread_spool" to R.drawable.gift_thread_spool,
            "needle_drop" to R.drawable.gift_needle_drop,
            "clap_back" to R.drawable.gift_clap_back,
            "stitch_patch" to R.drawable.gift_stitch_patch,
            "mic_drop" to R.drawable.gift_mic_drop,
            "heat_check" to R.drawable.gift_heat_check,
            "gold_thimble" to R.drawable.gift_gold_thimble,
            "boombox" to R.drawable.gift_boombox,
            "sewing_machine" to R.drawable.gift_sewing_machine,
            "golden_shears" to R.drawable.gift_golden_shears,
            "hype_train" to R.drawable.gift_hype_train,
            "crown_patch" to R.drawable.gift_crown_patch,
            "stitch_jacket" to R.drawable.gift_stitch_jacket,
            "neon_billboard" to R.drawable.gift_neon_billboard,
            "launch" to R.drawable.gift_launch,
            "main_stage" to R.drawable.gift_main_stage,
            "meteor_shower" to R.drawable.gift_meteor_shower,
            "stitch_galaxy" to R.drawable.gift_stitch_galaxy,
            "golden_stitch" to R.drawable.gift_golden_stitch,
        )
    }
}

// MARK: - Supporter levels

/** Lifetime coins sent to ONE creator, gifts and tips together. Server-set. */
enum class SupporterLevel(val raw: String, val minCoins: Int) {
    BRONZE("bronze", 500),
    SILVER("silver", 2_500),
    GOLD("gold", 10_000),
    PLATINUM("platinum", 50_000);

    val label: String get() = raw.uppercase()

    val fill: Brush
        get() = when (this) {
            BRONZE -> Brush.linearGradient(listOf(Color(0xFFCD8B4E), Color(0xFFCD8B4E)))
            SILVER -> Brush.linearGradient(listOf(Color(0xFFC9D1DC), Color(0xFFC9D1DC)))
            GOLD -> Brush.linearGradient(listOf(Color(0xFFFFC83D), Color(0xFFFFC83D)))
            PLATINUM -> Brush.horizontalGradient(listOf(Color(0xFF22D3EE), Color(0xFF8B5CF6)))
        }

    companion object {
        fun fromRaw(raw: Any?): SupporterLevel? = entries.firstOrNull { it.raw == raw as? String }
    }
}

// MARK: - Room state (mirrored from the stream doc)

data class LiveGiftEvent(
    val id: String,
    val giftID: String,
    val name: String,
    val tier: LiveGiftTier,
    val coins: Int,
    val combo: Int,
    val senderID: String,
    val senderUsername: String,
    val supporterLevel: SupporterLevel?,
) {
    val gift: LiveGift? get() = LiveGift.find(giftID)

    companion object {
        fun from(raw: Any?): LiveGiftEvent? {
            val m = raw as? Map<*, *> ?: return null
            val id = m["id"] as? String ?: return null
            if (id.isEmpty()) return null
            val giftID = m["giftID"] as? String ?: return null
            return LiveGiftEvent(
                id = id,
                giftID = giftID,
                name = m["name"] as? String ?: LiveGift.find(giftID)?.name ?: "Gift",
                tier = LiveGiftTier.fromRaw(m["tier"] as? String) ?: LiveGiftTier.POPS,
                coins = (m["coins"] as? Number)?.toInt() ?: 0,
                combo = (m["combo"] as? Number)?.toInt() ?: 1,
                senderID = m["senderID"] as? String ?: "",
                senderUsername = m["senderUsername"] as? String ?: "someone",
                supporterLevel = SupporterLevel.fromRaw(m["supporterLevel"]),
            )
        }
    }
}

data class LiveTopGifter(val userID: String, val username: String, val coins: Int)

data class LivePinnedLegend(
    val id: String,
    val giftID: String,
    val name: String,
    val senderID: String,
    val senderUsername: String,
    /** When it landed — the room bonus is only for people there at the time. */
    val atMs: Long,
)

/** Room-goal XP for everyone watching (server goal_5000). */
data class LiveRoomBonus(val id: String, val xp: Int, val atMs: Long)

data class LiveGiftRoomState(
    val lastGift: LiveGiftEvent? = null,
    val topGifters: List<LiveTopGifter> = emptyList(),
    val glowUntilMs: Map<String, Long> = emptyMap(),
    val pinnedLegend: LivePinnedLegend? = null,
    val legendBonusID: String? = null,
    /** Takeovers and Legends sent this stream, oldest first. */
    val recapMoments: List<LiveGiftEvent> = emptyList(),
    /** Room goal goal_500: the stream wears a HOT tag. */
    val isHot: Boolean = false,
    val roomBonus: LiveRoomBonus? = null,
    /** True once parsed from a real stream snapshot (vs. the empty default). */
    val loaded: Boolean = false,
) {
    /** #1 on this stream's Top Gifters wears the crown in chat. */
    val crownedUserID: String? get() = topGifters.firstOrNull()?.userID

    fun isGlowing(userID: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        (glowUntilMs[userID] ?: 0L) > nowMs

    companion object {
        fun fromDoc(d: Map<String, Any?>): LiveGiftRoomState {
            val gifters = (d["topGifters"] as? List<*>).orEmpty().mapNotNull { raw ->
                val g = raw as? Map<*, *> ?: return@mapNotNull null
                val uid = g["userID"] as? String ?: return@mapNotNull null
                LiveTopGifter(
                    userID = uid,
                    username = g["username"] as? String ?: "someone",
                    coins = (g["coins"] as? Number)?.toInt() ?: 0,
                )
            }
            val glow = mutableMapOf<String, Long>()
            (d["glowUntil"] as? Map<*, *>)?.forEach { (k, v) ->
                val uid = k as? String ?: return@forEach
                (v as? Timestamp)?.let { glow[uid] = it.toDate().time }
            }
            val pinned = (d["pinnedLegend"] as? Map<*, *>)?.let { p ->
                val id = p["id"] as? String ?: return@let null
                LivePinnedLegend(
                    id = id,
                    giftID = p["giftID"] as? String ?: "",
                    name = p["name"] as? String ?: "Legend",
                    senderID = p["senderID"] as? String ?: "",
                    senderUsername = p["senderUsername"] as? String ?: "someone",
                    atMs = (p["at"] as? Timestamp)?.toDate()?.time ?: 0L,
                )
            }
            return LiveGiftRoomState(
                lastGift = LiveGiftEvent.from(d["lastGift"]),
                topGifters = gifters,
                glowUntilMs = glow,
                pinnedLegend = pinned,
                legendBonusID = d["legendBonusID"] as? String,
                recapMoments = (d["recapMoments"] as? List<*>).orEmpty().mapNotNull { LiveGiftEvent.from(it) },
                isHot = d["isHot"] as? Boolean ?: false,
                roomBonus = (d["roomBonus"] as? Map<*, *>)?.let { b ->
                    val id = b["id"] as? String ?: return@let null
                    LiveRoomBonus(
                        id = id,
                        xp = (b["xp"] as? Number)?.toInt() ?: 0,
                        atMs = (b["at"] as? Timestamp)?.toDate()?.time ?: 0L,
                    )
                },
                loaded = true,
            )
        }
    }
}

// MARK: - Sending

data class LiveGiftSendResult(
    val txnID: String,
    val combo: Int,
    val balanceAfter: Int?,
    val xpAward: Int,
    val supporterLevel: SupporterLevel?,
    val leveledUp: Boolean,
    val alreadyProcessed: Boolean,
)

sealed class LiveGiftError(message: String) : Exception(message) {
    object StreamEnded : LiveGiftError("This stream has ended.")
    object Unavailable : LiveGiftError("That gift isn’t available right now. Update the app to see the latest gifts.")
    object StreamNotFound : LiveGiftError("This stream has ended.")
}

class LiveGiftService private constructor() {

    companion object {
        val shared = LiveGiftService()
        private const val TAG = "LiveGifts"
        private const val PREFS = "live_gifts"
        private const val SEEN_LEGEND_KEY = "live.legendBonus.seen"
    }

    private val functions = FirebaseFunctions.getInstance("us-central1")
    private val db = FirebaseFirestore.getInstance("stitchfin")

    /** The signed-in user's level with the creator whose stream is open. */
    private val _mySupporterLevel = MutableStateFlow<SupporterLevel?>(null)
    val mySupporterLevel: StateFlow<SupporterLevel?> = _mySupporterLevel.asStateFlow()

    /**
     * Sends one gift. The server charges its own price, moves the coins and
     * does every effect; this applies the new balance, the capped XP, and a
     * boost's local multiplier. Retries transient failures with the SAME
     * clientTxnID so the server returns the first answer.
     */
    suspend fun send(
        gift: LiveGift,
        creatorID: String,
        streamID: String,
        senderID: String,
        clientTxnID: String = UUID.randomUUID().toString(),
    ): LiveGiftSendResult {
        val payload = mapOf(
            "creatorID" to creatorID,
            "streamID" to streamID,
            "giftID" to gift.id,
            "clientTxnID" to clientTxnID,
        )
        var attempt = 0
        var data: Map<*, *>
        while (true) {
            attempt++
            try {
                val res = functions.getHttpsCallable("gifts_send").call(payload).await()
                data = res.data as? Map<*, *> ?: emptyMap<String, Any?>()
                break
            } catch (e: FirebaseFunctionsException) {
                val transient = e.code == FirebaseFunctionsException.Code.UNAVAILABLE ||
                    e.code == FirebaseFunctionsException.Code.DEADLINE_EXCEEDED
                if (attempt < 3 && transient) {
                    delay(500L * attempt)
                    continue
                }
                Log.w(TAG, "gifts_send failed: ${e.code} ${e.message}")
                throw map(e)
            } catch (e: java.io.IOException) {
                if (attempt < 3) {
                    delay(500L * attempt)
                    continue
                }
                throw CoinError.TransferFailed
            }
        }
        if (data["ok"] != true) throw CoinError.TransferFailed

        val result = LiveGiftSendResult(
            txnID = data["txnID"] as? String ?: "",
            combo = (data["combo"] as? Number)?.toInt() ?: 1,
            balanceAfter = (data["balanceAfter"] as? Number)?.toInt(),
            xpAward = (data["xpAward"] as? Number)?.toInt() ?: 0,
            supporterLevel = SupporterLevel.fromRaw(data["supporterLevel"]),
            leveledUp = data["leveledUp"] as? Boolean ?: false,
            alreadyProcessed = data["alreadyProcessed"] as? Boolean ?: false,
        )
        result.balanceAfter?.let { HypeCoinService.shared.applyBalanceAfter(senderID, it) }

        if (!result.alreadyProcessed) {
            if (result.xpAward > 0) {
                CommunityXPService.shared.awardXP(
                    userID = senderID,
                    communityID = creatorID,
                    source = CommunityXPSource.SPENT_HYPE_COIN,
                    multiplier = result.xpAward.toDouble() / CommunityXPSource.SPENT_HYPE_COIN.xpAmount,
                )
            }
            gift.boostType?.let { boost ->
                if (boost.xpMultiplier > 1) StreamCoinService.getInstance().applyMultiplier(boost)
            }
            // Room total: the server already added the coins; count them here
            // too so the HUD doesn't wait on the listener. (Android has no
            // collective-goal UI yet — see StreamCoinService.)
            LiveStreamService.getInstance().bumpCoinTotal(gift.coins)
        }
        result.supporterLevel?.let { _mySupporterLevel.value = it }
        return result
    }

    /** Reads the viewer's own level with this creator (for their chat lines). */
    suspend fun loadMyLevel(userID: String, creatorID: String) {
        _mySupporterLevel.value = null
        if (userID.isEmpty() || creatorID.isEmpty()) return
        val doc = runCatching {
            db.collection("communities").document(creatorID)
                .collection("supporters").document(userID).get().await()
        }.getOrNull()
        _mySupporterLevel.value = SupporterLevel.fromRaw(doc?.get("level"))
    }

    // MARK: Legend room bonus

    /**
     * Everyone watching gets +100 XP when someone sends a Legend — once per
     * Legend, never for your own, and only for people in the room when it
     * landed (within 60 s of pinnedLegend.at).
     */
    fun claimLegendBonus(
        context: Context,
        bonusID: String?,
        legend: LivePinnedLegend?,
        userID: String,
        creatorID: String,
    ) {
        if (bonusID.isNullOrEmpty() || userID.isEmpty() || legend == null) return
        if (legend.id != bonusID || legend.senderID == userID) return
        if (System.currentTimeMillis() - legend.atMs >= 60_000L) return
        if (!markSeen(context, bonusID)) return
        // attendedLive is 50 XP; ×2 = the Legend room bonus (gifts.js LEGEND_ROOM_XP).
        CommunityXPService.shared.awardXP(
            userID = userID,
            communityID = creatorID,
            source = CommunityXPSource.ATTENDED_LIVE,
            multiplier = 2.0,
        )
    }

    /**
     * Room goal bonus (server goal_5000): everyone watching gets its XP once,
     * only if they were in the room when it landed, never the host.
     */
    fun claimRoomBonus(context: Context, bonus: LiveRoomBonus?, userID: String, creatorID: String) {
        if (bonus == null || bonus.xp <= 0 || userID.isEmpty() || userID == creatorID) return
        if (System.currentTimeMillis() - bonus.atMs >= 60_000L) return
        if (!markSeen(context, bonus.id)) return
        CommunityXPService.shared.awardXP(
            userID = userID,
            communityID = creatorID,
            source = CommunityXPSource.ATTENDED_LIVE,
            multiplier = bonus.xp.toDouble() / CommunityXPSource.ATTENDED_LIVE.xpAmount,
        )
    }

    /** Shared once-per-id memory for the Legend and room bonuses. False if already seen. */
    private fun markSeen(context: Context, id: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getString(SEEN_LEGEND_KEY, "").orEmpty()
            .split('\n').filter { it.isNotEmpty() }
        if (id in seen) return false
        prefs.edit().putString(SEEN_LEGEND_KEY, (seen + id).takeLast(50).joinToString("\n")).apply()
        return true
    }

    private fun map(e: FirebaseFunctionsException): Exception {
        val message = e.message.orEmpty()
        return when {
            message.contains("stream_not_live") -> LiveGiftError.StreamEnded
            message.contains("stream_not_found") -> LiveGiftError.StreamNotFound
            message.contains("unknown_gift") -> LiveGiftError.Unavailable
            message.contains("insufficient_coins") -> CoinError.InsufficientBalance
            message.contains("coins_frozen") -> CoinError.CoinsFrozen
            message.contains("self_gift") -> Exception("You can’t send a gift to yourself.")
            else -> CoinError.TransferFailed
        }
    }
}

// MARK: - Supporters (community + profile)

data class SupporterRow(
    val userID: String,
    val username: String,
    val profileImageURL: String,
    val lifetimeCoins: Int,
    val level: SupporterLevel?,
)

data class HallOfFameEntry(
    val id: String,
    val userID: String,
    val username: String,
    val giftID: String,
    val name: String,
    val at: Date,
    /** "gift" (a Legend) or "stream" (a 25,000-coin stream). */
    val kind: String = "gift",
    val coins: Int = 0,
)

/** users/{uid}/streamHonors/{streamID} — "was there" for a Legendary stream. */
data class StreamHonor(
    val streamID: String,
    val kind: String,
    val creatorID: String,
    val creatorUsername: String,
    val creatorImageURL: String,
    val at: Date,
)

data class SupportingRow(
    val creatorID: String,
    val creatorUsername: String,
    val creatorImageURL: String,
    val lifetimeCoins: Int,
    val level: SupporterLevel?,
)

data class LegendBadge(
    val creatorID: String,
    val creatorUsername: String,
    val giftID: String,
    val name: String,
    val count: Int,
    val lastAt: Date,
)

/**
 * Community and profile reads. Level maps are cached per creator for 5 min;
 * these change only when someone gifts or tips.
 */
class SupporterService private constructor() {

    companion object {
        val shared = SupporterService()
    }

    private val db = FirebaseFirestore.getInstance("stitchfin")

    /** creatorID → (userID → level), Bronze and up. */
    private val _levels = MutableStateFlow<Map<String, Map<String, SupporterLevel>>>(emptyMap())
    val levels: StateFlow<Map<String, Map<String, SupporterLevel>>> = _levels.asStateFlow()
    private val levelsLoadedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun level(of: String, creatorID: String): SupporterLevel? = _levels.value[creatorID]?.get(of)

    suspend fun loadLevels(creatorID: String, force: Boolean = false) {
        if (creatorID.isEmpty()) return
        val now = System.currentTimeMillis()
        val at = levelsLoadedAt[creatorID]
        if (!force && at != null && now - at < 300_000L) return
        levelsLoadedAt[creatorID] = now
        val snap = runCatching {
            db.collection("communities").document(creatorID).collection("supporters")
                .whereGreaterThanOrEqualTo("lifetimeCoins", SupporterLevel.BRONZE.minCoins)
                .limit(1000).get().await()
        }.getOrNull() ?: return
        val map = snap.documents.mapNotNull { d ->
            SupporterLevel.fromRaw(d.get("level"))?.let { d.id to it }
        }.toMap()
        _levels.value = _levels.value + (creatorID to map)
    }

    suspend fun topSupporters(creatorID: String, limit: Long = 10): List<SupporterRow> {
        if (creatorID.isEmpty()) return emptyList()
        val snap = runCatching {
            db.collection("communities").document(creatorID).collection("supporters")
                .orderBy("lifetimeCoins", Query.Direction.DESCENDING)
                .limit(limit).get().await()
        }.getOrNull() ?: return emptyList()
        return snap.documents.map { d ->
            SupporterRow(
                userID = d.id,
                username = d.getString("username") ?: "someone",
                profileImageURL = d.getString("profileImageURL") ?: "",
                lifetimeCoins = (d.get("lifetimeCoins") as? Number)?.toInt() ?: 0,
                level = SupporterLevel.fromRaw(d.get("level")),
            )
        }
    }

    suspend fun hallOfFame(creatorID: String, limit: Long = 20): List<HallOfFameEntry> {
        if (creatorID.isEmpty()) return emptyList()
        val snap = runCatching {
            db.collection("communities").document(creatorID).collection("hallOfFame")
                .orderBy("at", Query.Direction.DESCENDING)
                .limit(limit).get().await()
        }.getOrNull() ?: return emptyList()
        return snap.documents.map { d ->
            HallOfFameEntry(
                id = d.id,
                userID = d.getString("userID") ?: "",
                username = d.getString("username") ?: "someone",
                giftID = d.getString("giftID") ?: "",
                name = d.getString("name") ?: "Legend",
                at = d.getTimestamp("at")?.toDate() ?: Date(),
                kind = d.getString("kind") ?: "gift",
                coins = (d.get("coins") as? Number)?.toInt() ?: 0,
            )
        }
    }

    suspend fun streamHonors(userID: String): List<StreamHonor> {
        if (userID.isEmpty()) return emptyList()
        val snap = runCatching {
            db.collection("users").document(userID).collection("streamHonors")
                .orderBy("at", Query.Direction.DESCENDING)
                .limit(20).get().await()
        }.getOrNull() ?: return emptyList()
        return snap.documents.map { d ->
            StreamHonor(
                streamID = d.id,
                kind = d.getString("kind") ?: "legendary_stream",
                creatorID = d.getString("creatorID") ?: "",
                creatorUsername = d.getString("creatorUsername") ?: "creator",
                creatorImageURL = d.getString("creatorImageURL") ?: "",
                at = d.getTimestamp("at")?.toDate() ?: Date(),
            )
        }
    }

    suspend fun supporting(userID: String): List<SupportingRow> {
        if (userID.isEmpty()) return emptyList()
        val snap = runCatching {
            db.collection("users").document(userID).collection("supporting")
                .orderBy("lifetimeCoins", Query.Direction.DESCENDING)
                .limit(30).get().await()
        }.getOrNull() ?: return emptyList()
        return snap.documents.mapNotNull { d ->
            // Profiles show Bronze and up.
            val level = SupporterLevel.fromRaw(d.get("level")) ?: return@mapNotNull null
            SupportingRow(
                creatorID = d.id,
                creatorUsername = d.getString("creatorUsername") ?: "creator",
                creatorImageURL = d.getString("creatorImageURL") ?: "",
                lifetimeCoins = (d.get("lifetimeCoins") as? Number)?.toInt() ?: 0,
                level = level,
            )
        }
    }

    suspend fun legendBadges(userID: String): List<LegendBadge> {
        if (userID.isEmpty()) return emptyList()
        val snap = runCatching {
            db.collection("users").document(userID).collection("legendBadges").get().await()
        }.getOrNull() ?: return emptyList()
        return snap.documents.map { d ->
            LegendBadge(
                creatorID = d.id,
                creatorUsername = d.getString("creatorUsername") ?: "creator",
                giftID = d.getString("giftID") ?: "golden_stitch",
                name = d.getString("name") ?: "Legend",
                count = (d.get("count") as? Number)?.toInt() ?: 1,
                lastAt = d.getTimestamp("lastAt")?.toDate() ?: Date(),
            )
        }.sortedByDescending { it.lastAt }
    }
}
