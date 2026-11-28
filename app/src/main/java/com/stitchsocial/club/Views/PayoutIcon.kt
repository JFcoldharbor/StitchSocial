package com.stitchsocial.club.views

// The "stitched patch" payout icons (option B, approved 2026-11-17): a dark
// rounded tile, a dashed gradient border like stitching, a white glyph, and the
// glyph's stitch details dashed in the same gradient. Used in Settings,
// Earnings & payouts, Payout history and the payout notifications.
// iOS twin: PayoutIcon.swift.
//
// Glyphs are drawn in a 24×24 box (generated from the mockup's SVG, arcs
// converted to curves); the tile is 36×36 with the glyph inset by 6.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class PayoutIcon {
    EARNINGS, METHOD, HISTORY, TAX, SENT, DEPOSITED, FAILED, SCHEDULED, CAMPAIGN, TEST, REVERSED;

    /** Gradient stops, top-left → bottom-right. */
    val colors: List<Color>
        get() = when (this) {
            FAILED -> listOf(Color(0xFFFF6A3D), Color(0xFFFF3B30))
            REVERSED -> listOf(Color(0xFF8A8AA0), Color(0xFF6E6E82))
            SCHEDULED, TAX, HISTORY, TEST -> listOf(Color(0xFF5B8CFF), Color(0xFF3399FF))
            else -> listOf(Color(0xFF3399FF), Color(0xFFE91E63))
        }

    /** Glyph path in the 24×24 box. [stitch] = the dashed details. */
    fun glyph(stitch: Boolean): Path = Path().apply {
        when (this@PayoutIcon to stitch) {
            PayoutIcon.EARNINGS to false -> {
                addOval(Rect(3.5f, 3.5f, 20.5f, 20.5f))
                moveTo(13.9f, 9.6f)
                cubicTo(13.4f, 8.9f, 12.7f, 8.6f, 11.9f, 8.6f)
                cubicTo(10.8f, 8.6f, 10.0f, 9.2f, 10.0f, 10.0f)
                cubicTo(10.0f, 12.0f, 14.0f, 11.2f, 14.0f, 13.3f)
                cubicTo(14.0f, 14.2f, 13.1f, 14.8f, 11.9f, 14.8f)
                cubicTo(11.0f, 14.8f, 10.3f, 14.5f, 9.8f, 13.8f)
                moveTo(12.0f, 7.6f)
                lineTo(12.0f, 8.5f)
                moveTo(12.0f, 15.4f)
                lineTo(12.0f, 16.4f)
            }
            PayoutIcon.EARNINGS to true -> {
                addOval(Rect(6.1f, 6.1f, 17.9f, 17.9f))
            }
            PayoutIcon.METHOD to false -> {
                moveTo(3.8f, 9.4f)
                lineTo(12.0f, 4.6f)
                lineTo(20.2f, 9.4f)
                moveTo(4.2f, 9.6f)
                lineTo(19.8f, 9.6f)
                moveTo(4.0f, 19.6f)
                lineTo(20.0f, 19.6f)
                moveTo(6.8f, 12.2f)
                lineTo(6.8f, 16.8f)
                moveTo(10.3f, 12.2f)
                lineTo(10.3f, 16.8f)
                moveTo(13.7f, 12.2f)
                lineTo(13.7f, 16.8f)
                moveTo(17.2f, 12.2f)
                lineTo(17.2f, 16.8f)
            }
            PayoutIcon.METHOD to true -> {
                moveTo(4.0f, 21.6f)
                lineTo(20.0f, 21.6f)
            }
            PayoutIcon.HISTORY to false -> {
                moveTo(4.6f, 12.2f)
                cubicTo(4.625f, 15.811f, 7.188f, 18.906f, 10.73f, 19.604f)
                cubicTo(14.273f, 20.302f, 17.818f, 18.411f, 19.211f, 15.079f)
                cubicTo(20.605f, 11.748f, 19.461f, 7.896f, 16.476f, 5.864f)
                cubicTo(13.491f, 3.833f, 9.488f, 4.182f, 6.9f, 6.7f)
                moveTo(4.8f, 3.9f)
                lineTo(4.8f, 7.3f)
                lineTo(8.2f, 7.3f)
                moveTo(12.0f, 8.2f)
                lineTo(12.0f, 12.0f)
                lineTo(14.8f, 13.7f)
            }
            PayoutIcon.HISTORY to true -> {
                addOval(Rect(7.1f, 7.1f, 16.9f, 16.9f))
            }
            PayoutIcon.TAX to false -> {
                moveTo(7.0f, 3.6f)
                lineTo(14.2f, 3.6f)
                lineTo(18.0f, 7.4f)
                lineTo(18.0f, 20.4f)
                lineTo(7.0f, 20.4f)
                close()
                moveTo(14.0f, 3.8f)
                lineTo(14.0f, 7.6f)
                lineTo(17.8f, 7.6f)
            }
            PayoutIcon.TAX to true -> {
                moveTo(9.6f, 12.0f)
                lineTo(15.4f, 12.0f)
                moveTo(9.6f, 15.0f)
                lineTo(15.4f, 15.0f)
                moveTo(9.6f, 18.0f)
                lineTo(13.2f, 18.0f)
            }
            PayoutIcon.SENT to false -> {
                addRoundRect(RoundRect(2.8f, 6.4f, 21.2f, 17.6f, 2.2f, 2.2f))
                moveTo(6.0f, 12.0f)
                lineTo(6.1f, 12.0f)
                moveTo(17.9f, 12.0f)
                lineTo(18.0f, 12.0f)
            }
            PayoutIcon.SENT to true -> {
                addOval(Rect(9.0f, 9.0f, 15.0f, 15.0f))
            }
            PayoutIcon.DEPOSITED to false -> {
                moveTo(12.0f, 2.8f)
                lineTo(12.0f, 9.2f)
                moveTo(9.4f, 6.8f)
                lineTo(12.0f, 9.4f)
                lineTo(14.6f, 6.8f)
                moveTo(4.2f, 13.0f)
                lineTo(12.0f, 11.0f)
                lineTo(19.8f, 13.0f)
                moveTo(4.4f, 13.4f)
                lineTo(19.6f, 13.4f)
                moveTo(4.0f, 20.4f)
                lineTo(20.0f, 20.4f)
                moveTo(7.4f, 15.6f)
                lineTo(7.4f, 18.4f)
                moveTo(12.0f, 15.6f)
                lineTo(12.0f, 18.4f)
                moveTo(16.6f, 15.6f)
                lineTo(16.6f, 18.4f)
            }
            PayoutIcon.DEPOSITED to true -> {
    
            }
            PayoutIcon.FAILED to false -> {
                moveTo(3.8f, 9.4f)
                lineTo(12.0f, 4.6f)
                lineTo(20.2f, 9.4f)
                moveTo(4.2f, 9.6f)
                lineTo(19.8f, 9.6f)
                moveTo(4.0f, 19.6f)
                lineTo(13.0f, 19.6f)
                moveTo(6.8f, 12.2f)
                lineTo(6.8f, 16.8f)
                moveTo(10.3f, 12.2f)
                lineTo(10.3f, 16.8f)
                addOval(Rect(13.6f, 13.0f, 21.6f, 21.0f))
                moveTo(17.6f, 15.0f)
                lineTo(17.6f, 17.2f)
                moveTo(17.6f, 19.1f)
                lineTo(17.6f, 19.2f)
            }
            PayoutIcon.FAILED to true -> {
    
            }
            PayoutIcon.SCHEDULED to false -> {
                addRoundRect(RoundRect(4.0f, 5.4f, 20.0f, 20.2f, 2.6f, 2.6f))
                moveTo(4.0f, 9.8f)
                lineTo(20.0f, 9.8f)
                moveTo(8.4f, 3.4f)
                lineTo(8.4f, 6.8f)
                moveTo(15.6f, 3.4f)
                lineTo(15.6f, 6.8f)
            }
            PayoutIcon.SCHEDULED to true -> {
    
            }
            PayoutIcon.CAMPAIGN to false -> {
                moveTo(4.2f, 10.0f)
                lineTo(4.2f, 14.0f)
                lineTo(7.2f, 14.0f)
                lineTo(14.6f, 18.2f)
                lineTo(14.6f, 5.8f)
                lineTo(7.2f, 10.0f)
                close()
                moveTo(7.6f, 14.2f)
                lineTo(9.0f, 19.4f)
            }
            PayoutIcon.CAMPAIGN to true -> {
                moveTo(17.4f, 9.4f)
                cubicTo(18.167f, 10.046f, 18.609f, 10.997f, 18.609f, 12.0f)
                cubicTo(18.609f, 13.003f, 18.167f, 13.954f, 17.4f, 14.6f)
                moveTo(19.6f, 7.4f)
                cubicTo(20.901f, 8.575f, 21.643f, 10.247f, 21.643f, 12.0f)
                cubicTo(21.643f, 13.753f, 20.901f, 15.425f, 19.6f, 16.6f)
            }
            PayoutIcon.TEST to false -> {
                moveTo(9.4f, 3.6f)
                lineTo(14.6f, 3.6f)
                moveTo(10.4f, 3.6f)
                lineTo(10.4f, 8.6f)
                lineTo(5.6f, 17.8f)
                cubicTo(5.193f, 18.301f, 5.128f, 18.998f, 5.434f, 19.566f)
                cubicTo(5.74f, 20.135f, 6.358f, 20.463f, 7.0f, 20.4f)
                lineTo(17.0f, 20.4f)
                cubicTo(17.642f, 20.463f, 18.26f, 20.135f, 18.566f, 19.566f)
                cubicTo(18.872f, 18.998f, 18.807f, 18.301f, 18.4f, 17.8f)
                lineTo(13.6f, 8.6f)
                lineTo(13.6f, 3.6f)
            }
            PayoutIcon.TEST to true -> {
                moveTo(7.6f, 15.0f)
                lineTo(16.4f, 15.0f)
            }
            PayoutIcon.REVERSED to false -> {
                moveTo(9.0f, 6.6f)
                lineTo(5.0f, 10.6f)
                lineTo(9.0f, 14.6f)
            }
            PayoutIcon.REVERSED to true -> {
                moveTo(5.2f, 10.6f)
                lineTo(14.4f, 10.6f)
                cubicTo(16.941f, 10.6f, 19.0f, 12.659f, 19.0f, 15.2f)
                cubicTo(19.0f, 17.741f, 16.941f, 19.8f, 14.4f, 19.8f)
                lineTo(12.0f, 19.8f)
            }            else -> {}
        }
    }

    companion object {
        /** The icon for a notification's stored type, if it is a payout one. */
        fun forNotification(rawType: String?): PayoutIcon? = when (rawType?.lowercase()) {
            "payoutsent" -> SENT
            "payoutdeposited" -> DEPOSITED
            "payoutfailed" -> FAILED
            "stripeconnectactive" -> METHOD
            "campaignpayout" -> CAMPAIGN
            else -> null
        }

        /** The icon for a Payout history "sent" row by its kind. */
        fun forSentKind(kind: String, reversed: Boolean): PayoutIcon = when {
            reversed -> REVERSED
            kind == "campaign" -> CAMPAIGN
            kind == "test" -> TEST
            else -> SENT
        }

        /** The icon for a bank deposit by its Stripe status. */
        fun forDeposit(status: String): PayoutIcon =
            if (status == "failed" || status == "canceled") FAILED else DEPOSITED
    }
}

@Composable
fun PayoutIconView(icon: PayoutIcon, size: Dp = 30.dp, modifier: Modifier = Modifier) {
    val solid = remember(icon) { icon.glyph(false) }
    val stitch = remember(icon) { icon.glyph(true) }
    Box(modifier.size(size), contentAlignment = Alignment.TopStart) {
        Canvas(Modifier.size(size)) {
            val s = this.size.width / 36f
            scale(s, pivot = Offset.Zero) {
                val g = Brush.linearGradient(icon.colors, start = Offset.Zero, end = Offset(36f, 36f))
                drawRoundRect(Color(0xFF22222C), size = Size(36f, 36f), cornerRadius = CornerRadius(10f))
                drawRoundRect(
                    g, topLeft = Offset(2.4f, 2.4f), size = Size(31.2f, 31.2f), cornerRadius = CornerRadius(8f),
                    style = Stroke(1.4f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.6f, 2.2f))),
                )
                translate(6f, 6f) {
                    val gg = Brush.linearGradient(icon.colors, start = Offset(-6f, -6f), end = Offset(30f, 30f))
                    drawPath(solid, Color.White, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    drawPath(
                        stitch, gg,
                        style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.6f, 2f))),
                    )
                }
            }
        }
        if (icon == PayoutIcon.SCHEDULED) {
            // "15": payouts go out on the 15th.
            val u = size / 36
            Text(
                "15", color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = (7 * size.value / 36).sp, lineHeight = (7 * size.value / 36).sp,
                modifier = Modifier.align(Alignment.Center).offset(y = u * 3.2f),
            )
        }
    }
}
