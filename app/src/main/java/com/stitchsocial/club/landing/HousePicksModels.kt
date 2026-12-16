package com.stitchsocial.club.landing

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * House Picks: the real bets Stitch's own Kalshi bot places, shown as a free
 * public record. Read from the housePicks_view callable.
 *
 * Layer 1: Models
 */
data class HouseRecord(
    val won: Int,
    val lost: Int,
    val open: Int,
    val profitAt5: Double,
    val staked: Double,
    /** A fraction: 0.12 = 12% return. */
    val roi: Double,
    val nights: Int,
    val since: String,
) {
    val wonLost: String get() = "$won–$lost"
    val profitLine: String get() = HouseFormat.money(profitAt5)
    val roiLine: String get() = HouseFormat.percent(roi)
    val isEarly: Boolean get() = nights < 30

    /** The hub card's line: "7–3 · +$6.57 at $5 a pick". */
    val hubLine: String get() = "$wonLost · $profitLine at \$5 a pick"
}

data class HousePick(
    val id: String,
    val postedAt: Instant?,
    val day: String,
    val league: String,
    val game: String,
    val start: Instant?,
    val pick: String,
    val kind: String,
    val ticker: String,
    val side: String,
    val price: Double?,
    val fair: Double?,
    val edge: Double?,
    val status: String,
    val returnAt5: Double?,
) {
    val isLive: Boolean get() = status == "live"
    val isWon: Boolean get() = status == "won"
    val isLost: Boolean get() = status == "lost"

    /** What "Grab it" copies: the pick, the game and our price, as plain text. No link. */
    val grabText: String
        get() = buildList {
            add("House Pick: ${pick.ifBlank { "Pick" }}")
            if (game.isNotBlank()) add(game)
            if (price != null) add("we paid ${HouseFormat.cents(price)}")
        }.joinToString(" · ")

    /** "7:30 PM" in the viewer's own time zone, or "" when the start is unknown. */
    val startLine: String
        get() = start?.let { HouseFormat.time.format(it.atZone(ZoneId.systemDefault())) } ?: ""
}

data class HousePicksBoard(
    val record: HouseRecord?,
    val tonight: List<HousePick>,
    val recent: List<HousePick>,
    val updated: String?,
)

/** Why a load failed: teens are refused outright, anything else is a retryable error. */
sealed class HousePicksResult {
    data class Loaded(val board: HousePicksBoard) : HousePicksResult()
    object NotForTeens : HousePicksResult()
    data class Failed(val reason: String) : HousePicksResult()
}

object HouseFormat {
    val time: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

    /** "+$6.57" / "−$5.00" (true minus sign). */
    fun money(v: Double): String {
        val sign = if (v < 0) "−" else "+"
        return sign + "$" + String.format(Locale.US, "%.2f", abs(v))
    }

    /** 0.123 → "+12.3%". */
    fun percent(fraction: Double): String {
        val p = fraction * 100
        val sign = if (p < 0) "−" else "+"
        return sign + String.format(Locale.US, "%.1f", abs(p)) + "%"
    }

    /** 0.17 → "17¢"; under 10¢ keeps one decimal: 0.064 → "6.4¢". */
    fun cents(v: Double?): String {
        v ?: return "—"
        val c = v * 100
        return if (abs(c) < 10) String.format(Locale.US, "%.1f¢", c) else String.format(Locale.US, "%.0f¢", c)
    }

    /** Edge in cents, always signed: "+3.2¢". */
    fun edge(v: Double?): String {
        v ?: return "—"
        val c = v * 100
        val sign = if (c < 0) "−" else "+"
        return sign + String.format(Locale.US, "%.1f¢", abs(c))
    }
}

/** Robust parsing of the callable's map: numbers may be Int, Long, Double, String or null. */
internal object HousePicksParser {
    private fun Map<*, *>.str(k: String): String = when (val v = this[k]) {
        null -> ""
        is String -> v
        else -> v.toString()
    }

    private fun Map<*, *>.dbl(k: String): Double? = when (val v = this[k]) {
        is Number -> v.toDouble().takeIf { !it.isNaN() }
        is String -> v.toDoubleOrNull()
        else -> null
    }

    private fun Map<*, *>.int(k: String): Int = dbl(k)?.toInt() ?: 0

    private fun instant(s: String): Instant? =
        s.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    fun record(raw: Any?): HouseRecord? {
        val m = raw as? Map<*, *> ?: return null
        return HouseRecord(
            won = m.int("won"), lost = m.int("lost"), open = m.int("open"),
            profitAt5 = m.dbl("profitAt5") ?: 0.0, staked = m.dbl("staked") ?: 0.0,
            roi = m.dbl("roi") ?: 0.0, nights = m.int("nights"), since = m.str("since"),
        )
    }

    fun pick(raw: Any?): HousePick? {
        val m = raw as? Map<*, *> ?: return null
        val label = m.str("pick")
        if (label.isBlank()) return null
        return HousePick(
            id = m.str("id").ifBlank { m.str("ticker") + label },
            postedAt = instant(m.str("postedAt")),
            day = m.str("day"),
            league = m.str("league"),
            game = m.str("game"),
            start = instant(m.str("start")),
            pick = label,
            kind = m.str("kind"),
            ticker = m.str("ticker"),
            side = m.str("side"),
            price = m.dbl("price"),
            fair = m.dbl("fair"),
            edge = m.dbl("edge") ?: run {
                val f = m.dbl("fair"); val p = m.dbl("price")
                if (f != null && p != null) f - p else null
            },
            status = m.str("status").lowercase(Locale.US),
            returnAt5 = m.dbl("returnAt5"),
        )
    }

    fun board(data: Map<*, *>): HousePicksBoard {
        fun list(k: String) = (data[k] as? List<*>).orEmpty().mapNotNull { pick(it) }
        return HousePicksBoard(
            record = record(data["record"]),
            // Unknown starts go last.
            tonight = list("tonight").sortedWith(compareBy(nullsLast()) { it.start }),
            recent = list("recent"),
            updated = (data["updated"] as? String)?.takeIf { it.isNotBlank() },
        )
    }
}
