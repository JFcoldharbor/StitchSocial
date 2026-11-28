/*
 * SimulcastSettings.kt
 * STITCH SOCIAL - ANDROID KOTLIN
 *
 * Simulcast (Agora Media Push, server liveCapture.js): a partner saves RTMP
 * destinations — YouTube, Twitch, Facebook, Kick, or any custom server — and
 * every Stitch live they start is pushed there too. Partners only (the same
 * rule as live recording).
 *
 * Stream keys are WRITE-ONLY: the app sends one, the server keeps it in a
 * collection clients can't read, and only ever hands back "••••1234". So this
 * screen never shows or holds a saved key.
 */

package com.stitchsocial.club.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.functions.FirebaseFunctions
import com.stitchsocial.club.ui.theme.StitchColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class SimulcastPlatform(val id: String, val name: String, val server: String?)
data class SimulcastTarget(val id: String, val platform: String, val name: String, val server: String, val keyHint: String, val enabled: Boolean)
data class SimulcastState(val eligible: Boolean, val platforms: List<SimulcastPlatform>, val targets: List<SimulcastTarget>)

object SimulcastService {
    private val functions by lazy { FirebaseFunctions.getInstance("us-central1") }

    @Suppress("UNCHECKED_CAST")
    private fun parse(d: Map<String, Any?>): SimulcastState {
        fun list(k: String) = (d[k] as? List<*>).orEmpty().mapNotNull { it as? Map<String, Any?> }
        fun Map<String, Any?>.s(k: String) = this[k] as? String ?: ""
        return SimulcastState(
            eligible = d["eligible"] as? Boolean ?: false,
            platforms = list("platforms").map { SimulcastPlatform(it.s("id"), it.s("name"), (it["server"] as? String)?.takeIf { s -> s.isNotBlank() }) },
            targets = list("targets").map { SimulcastTarget(it.s("id"), it.s("platform"), it.s("name"), it.s("server"), it.s("keyHint"), it["enabled"] as? Boolean ?: true) },
        )
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun load(): SimulcastState? = runCatching {
        parse(functions.getHttpsCallable("live_getSimulcastTargets").call(emptyMap<String, Any>()).await().data as? Map<String, Any?> ?: emptyMap())
    }.getOrNull()

    /** Returns null on success, else the reason to show. */
    suspend fun save(platform: String, server: String?, streamKey: String?, id: String? = null, enabled: Boolean = true): String? = runCatching {
        functions.getHttpsCallable("live_setSimulcastTarget").call(buildMap {
            put("platform", platform); put("enabled", enabled)
            server?.takeIf { it.isNotBlank() }?.let { put("server", it.trim()) }
            streamKey?.takeIf { it.isNotBlank() }?.let { put("streamKey", it.trim()) }
            id?.let { put("id", it) }
        }).await()
        null
    }.getOrElse { (it as? com.google.firebase.functions.FirebaseFunctionsException)?.message ?: "Couldn't save. Check the server and key." }

    suspend fun remove(id: String) = runCatching {
        functions.getHttpsCallable("live_removeSimulcastTarget").call(mapOf("id" to id)).await()
    }
}

/** The go-live sheet's row: shown only to partners. Says where the live is also going. */
@Composable
fun SimulcastRow(onOpen: () -> Unit) {
    var state by remember { mutableStateOf<SimulcastState?>(null) }
    LaunchedEffect(Unit) { state = SimulcastService.load() }
    val s = state ?: return
    if (!s.eligible) return
    val on = s.targets.filter { it.enabled }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.06f))
            .clickable(onClickLabel = "Simulcast settings", onClick = onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("Simulcast", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                if (on.isEmpty()) "Also stream to YouTube, Twitch, Kick…" else "Also streaming to " + on.joinToString(", ") { it.name },
                color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp
            )
        }
        Text("›", color = Color.White.copy(alpha = 0.5f), fontSize = 18.sp)
    }
}

@Composable
fun SimulcastSettingsScreen(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<SimulcastState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var adding by remember { mutableStateOf<SimulcastPlatform?>(null) }
    suspend fun reload() { state = SimulcastService.load(); loading = false }
    LaunchedEffect(Unit) { reload() }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF0D0D14)).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (adding != null) adding = null else onClose() }) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Text(adding?.let { "Add ${it.name}" } ?: "Simulcast", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val s = state
                val add = adding
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = StitchColors.primary) }
                    s == null -> Text("Couldn't load your destinations.", color = Color.White.copy(alpha = 0.7f))
                    !s.eligible -> Text("Simulcast is for Partner creators for now.", color = Color.White.copy(alpha = 0.7f))
                    add != null -> AddTargetForm(add) { server, key ->
                        val err = SimulcastService.save(add.id, server, key)
                        if (err == null) { adding = null; reload() }
                        err
                    }
                    else -> {
                        Text("Your Stitch lives also go out to these, at the same time. Keys stay on Stitch's server; you'll only see the last 4 characters.",
                            color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                        s.targets.forEach { t ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF1A1A26)).padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    Text("Key ${t.keyHint}", color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
                                }
                                Switch(checked = t.enabled, onCheckedChange = { on ->
                                    scope.launch { SimulcastService.save(t.platform, t.server, null, id = t.id, enabled = on); reload() }
                                })
                                IconButton(onClick = { scope.launch { SimulcastService.remove(t.id); reload() } }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove ${t.name}", tint = Color.White.copy(alpha = 0.6f))
                                }
                            }
                        }
                        if (s.targets.size < 5) {
                            Text("Add a destination", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                s.platforms.forEach { p ->
                                    Text(p.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                                            .clickable { adding = p }.padding(horizontal = 14.dp, vertical = 10.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddTargetForm(p: SimulcastPlatform, onSave: suspend (server: String?, key: String) -> String?) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(p.server ?: "") }
    var key by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
        focusedBorderColor = StitchColors.primary, unfocusedBorderColor = Color.White.copy(alpha = 0.2f), cursorColor = StitchColors.primary,
        focusedLabelColor = Color.White.copy(alpha = 0.7f), unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
    )
    Text(
        if (p.server != null) "Paste the stream key from ${p.name}'s live dashboard." else "Paste the server URL and stream key from ${p.name}'s stream settings.",
        color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp
    )
    if (p.server == null) {
        OutlinedTextField(server, { server = it }, label = { Text("Server URL (rtmp:// or rtmps://)") }, singleLine = true,
            colors = fieldColors, modifier = Modifier.fillMaxWidth())
    }
    OutlinedTextField(key, { key = it }, label = { Text("Stream key") }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), colors = fieldColors, modifier = Modifier.fillMaxWidth())
    error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp) }
    Button(
        onClick = {
            saving = true; error = null
            scope.launch {
                error = onSave(if (p.server == null) server else null, key)
                saving = false
            }
        },
        enabled = !saving && key.isNotBlank() && (p.server != null || server.isNotBlank()),
        colors = ButtonDefaults.buttonColors(containerColor = StitchColors.primary),
        shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().height(48.dp)
    ) { Text(if (saving) "Saving…" else "Save ${p.name}", color = Color.White, fontWeight = FontWeight.Bold) }
}
