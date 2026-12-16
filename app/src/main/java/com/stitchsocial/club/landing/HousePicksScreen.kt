package com.stitchsocial.club.landing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stitchsocial.club.viewmodels.HousePicksViewModel
import kotlinx.coroutines.delay

/**
 * House Picks: every pick Stitch's own Kalshi bot bets, and every result.
 * Free public record (phase 1). Opened from the Stitch Picks hub.
 *
 * Layer 5: Views
 */
private object HouseColors {
    val bg = Color(0xFF0D0D14)
    val card = Color(0xFF17172A)
    val line = Color(0xFF2A2A44)
    val magenta = Color(0xFFD81B60)
    val blue = Color(0xFF66B2FF)
    val orange = Color(0xFFFFB257)
    val muted = Color(0xFFA6A6BD)
    val live = Color(0xFFFF3B30)
}

private const val REFRESH_MS = 60_000L

@Composable
fun HousePicksScreen(onClose: () -> Unit, vm: HousePicksViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    BackHandler(onBack = onClose)
    // Refresh now and every minute, only while the screen is showing.
    LaunchedEffect(Unit) {
        while (true) {
            vm.refresh()
            delay(REFRESH_MS)
        }
    }

    Column(Modifier.fillMaxSize().background(HouseColors.bg).displayCutoutPadding().padding(top = 8.dp)) {
        IconButton(onClick = onClose) {
            Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
        }
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { vm.refresh(userPulled = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("header") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("House Picks", fontSize = 30.sp, fontWeight = FontWeight.Black, color = Color.White,
                            modifier = Modifier.semantics { heading() })
                        Text("We bet every pick. You see every result.", fontSize = 14.sp, color = HouseColors.muted)
                    }
                }

                if (state.notForTeens) {
                    item("teens") { Notice("House Picks is for adults 18 and over.") }
                    return@LazyColumn
                }

                val board = state.board
                if (board == null) {
                    item("loading") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                            if (state.isLoading) CircularProgressIndicator(color = HouseColors.magenta, modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
                            else Notice(state.error ?: "Couldn't load House Picks. Pull to try again.")
                        }
                    }
                } else {
                    state.error?.let { err -> item("error") { Text(err, color = HouseColors.orange, fontSize = 12.sp) } }

                    item("record") { RecordStrip(board.record) }

                    item("tonightHead") { SectionTitle("Tonight") }
                    if (board.tonight.isEmpty()) {
                        item("tonightEmpty") { Notice("No picks right now. Nothing cleared our edge — sitting out is part of the plan.") }
                    } else {
                        items(board.tonight, key = { "t_" + it.id }) { TonightCard(it) }
                    }

                    if (board.recent.isNotEmpty()) {
                        item("recentHead") { SectionTitle("Recent results") }
                        item("recent") {
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HouseColors.card)
                            ) {
                                board.recent.forEachIndexed { i, p ->
                                    if (i > 0) HorizontalDivider(color = HouseColors.line, thickness = 1.dp)
                                    ResultRow(p)
                                }
                            }
                        }
                    }
                }

                item("footer") {
                    Text(
                        "18+ · Picks are information, not financial advice · You bet in your own Kalshi account · Problem gambling help: 1-800-GAMBLER",
                        color = HouseColors.muted, fontSize = 11.sp, lineHeight = 15.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() })
}

@Composable
private fun Notice(text: String) {
    Text(
        text, color = HouseColors.muted, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HouseColors.card).padding(16.dp)
    )
}

@Composable
private fun RecordStrip(record: HouseRecord?) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HouseColors.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (record == null) {
            Text("The record starts with the first settled pick.", color = HouseColors.muted, fontSize = 13.sp)
            return@Column
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RecordCell("Record", record.wonLost, Color.White, Modifier.weight(1f))
            RecordCell("At \$5 a pick", record.profitLine, if (record.profitAt5 < 0) HouseColors.orange else HouseColors.blue, Modifier.weight(1f))
            RecordCell("Return", record.roiLine, if (record.roi < 0) HouseColors.orange else HouseColors.blue, Modifier.weight(1f))
            RecordCell("Nights", record.nights.toString(), Color.White, Modifier.weight(1f))
        }
        if (record.isEarly) {
            Text("Early record. Judge us after a month.", color = HouseColors.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RecordCell(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier.clearAndSetSemantics { contentDescription = "$label: $value" }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, color = color, fontSize = 18.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Text(label, color = HouseColors.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Chip(text: String, fg: Color, bg: Color) {
    Text(
        text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

@Composable
private fun TonightCard(p: HousePick) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(HouseColors.card)
            .border(1.dp, HouseColors.line, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (p.league.isNotBlank()) Chip(p.league.uppercase(), Color.White, HouseColors.line)
            if (p.startLine.isNotBlank()) Text(p.startLine, color = HouseColors.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (p.isLive) Chip("LIVE", Color.White, HouseColors.live)
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(p.pick, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (p.game.isNotBlank()) Text(p.game, color = HouseColors.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBox("We paid", HouseFormat.cents(p.price), Color.White, Modifier.weight(1f))
            StatBox("Our price", HouseFormat.cents(p.fair), Color.White, Modifier.weight(1f))
            StatBox("Edge", HouseFormat.edge(p.edge), HouseColors.blue, Modifier.weight(1f))
        }
        // "Grab it" copies the pick as text. No link out: the user finds it in
        // their own app (Play rules on apps that link to betting sites).
        var grabbed by remember(p.id) { mutableStateOf(false) }
        LaunchedEffect(grabbed) { if (grabbed) { kotlinx.coroutines.delay(2000); grabbed = false } }
        Button(
            onClick = {
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("House Pick", p.grabText))
                grabbed = true
            },
            colors = ButtonDefaults.buttonColors(containerColor = HouseColors.magenta, contentColor = Color.White),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { contentDescription = if (grabbed) "Copied ${p.pick}" else "Grab it: copy ${p.pick} and our price" },
        ) {
            Icon(if (grabbed) Icons.Filled.Check else Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (grabbed) "Grabbed" else "Grab it", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(HouseColors.bg).padding(horizontal = 10.dp, vertical = 9.dp)
            .clearAndSetSemantics { contentDescription = "$label: $value" },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, color = HouseColors.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 17.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun ResultRow(p: HousePick) {
    val (badge, badgeColor) = when {
        p.isWon -> "W" to HouseColors.blue
        p.isLost -> "L" to HouseColors.orange
        else -> "–" to HouseColors.muted
    }
    val statusWord = when { p.isWon -> "Won"; p.isLost -> "Lost"; else -> "Open" }
    val ret = p.returnAt5?.let { HouseFormat.money(it) }
    val detail = listOfNotNull(p.game.takeIf { it.isNotBlank() }, p.price?.let { "paid ${HouseFormat.cents(it)}" }).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
            .clearAndSetSemantics { contentDescription = listOfNotNull(statusWord, p.pick, detail, ret?.let { "$it at \$5" }).joinToString(". ") },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(badgeColor.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(badge, color = badgeColor, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.pick, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = HouseColors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ret?.let {
            Text(it, color = if ((p.returnAt5 ?: 0.0) < 0) HouseColors.orange else HouseColors.blue, fontSize = 15.sp, fontWeight = FontWeight.Black)
        }
    }
}

/**
 * The hub's House Picks row: "We bet every pick", then the record once it has
 * loaded. Hidden for teens (client flag, or the server's not_for_teens).
 */
@Composable
fun HousePicksHubCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    var record by remember { mutableStateOf(HousePicksService.last?.record) }
    var hidden by remember { mutableStateOf(HousePicksService.notForTeens) }
    LaunchedEffect(Unit) {
        when (val r = HousePicksService.load()) {
            is HousePicksResult.Loaded -> record = r.board.record
            HousePicksResult.NotForTeens -> hidden = true
            is HousePicksResult.Failed -> Unit
        }
    }
    if (hidden) return
    val line = record?.hubLine
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(HouseColors.card)
            .border(1.dp, HouseColors.blue.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .clickable(onClickLabel = "Open House Picks", onClick = onOpen)
            .padding(16.dp)
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("HOUSE PICKS", color = HouseColors.blue, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp)
            Text("We bet every pick", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
            line?.let { Text(it, color = HouseColors.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = HouseColors.muted)
    }
}
