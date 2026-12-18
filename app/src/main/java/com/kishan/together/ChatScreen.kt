package com.kishan.together

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** WhatsApp-like colours, light and dark. */
private class ChatColors(dark: Boolean) {
    val bg = if (dark) Color(0xFF0B141A) else Color(0xFFEFEAE2)
    val bar = if (dark) Color(0xFF202C33) else Color(0xFF008069)
    val barText = if (dark) Color(0xFFE9EDEF) else Color.White
    val mine = if (dark) Color(0xFF005C4B) else Color(0xFFD9FDD3)
    val theirs = if (dark) Color(0xFF202C33) else Color.White
    val text = if (dark) Color(0xFFE9EDEF) else Color(0xFF111B21)
    val meta = if (dark) Color(0xFF8696A0) else Color(0xFF667781)
    val input = if (dark) Color(0xFF2A3942) else Color.White
    val chip = if (dark) Color(0xFF182229) else Color(0xFFFFFFFF)
    val green = Color(0xFF00A884)
    val blue = Color(0xFF53BDEB)
}

private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
private val dayFmt = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault())

private fun mmss(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** Decodes a stored photo at a reasonable size for the screen. */
private fun loadImage(f: File, maxPx: Int): ImageBitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.absolutePath, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
    BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

@Composable
fun ChatScreen(room: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = ChatColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val all by Chat.msgs.collectAsState()
    val pending by Chat.pending.collectAsState()
    val filesTick by Chat.files.collectAsState()
    val data by Repo.data.collectAsState()
    val fg by Repo.foreground.collectAsState()
    val list = all[room].orEmpty()
    val r = data[room] ?: Room()
    val partner = r.users.values.firstOrNull { it.uid != Repo.uid }
    var now by remember { mutableLongStateOf(Repo.now()) }
    LaunchedEffect(Unit) { while (true) { now = Repo.now(); delay(1000) } }

    DisposableEffect(room) {
        Chat.open.value = room
        onDispose { Chat.open.value = null; Player.stop() }
    }
    LaunchedEffect(list.size, fg) { if (fg) Chat.markSeen(room) }

    var viewing by remember { mutableStateOf<Msg?>(null) }
    var draft by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photo = compressPhoto(ctx, uri) ?: run {
            Toast.makeText(ctx, "Couldn't read that photo", Toast.LENGTH_SHORT).show(); null
        }
    }

    val recorder = remember { Recorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var recStart by remember { mutableLongStateOf(0L) }
    var voiceOnce by remember { mutableStateOf(false) }
    fun finishVoice(send: Boolean) {
        val res = recorder.stop()
        recording = false
        if (send && res != null) Chat.sendMedia(room, "voice", res.first, voiceOnce, res.second)
        else if (send) Toast.makeText(ctx, "Too short", Toast.LENGTH_SHORT).show()
        voiceOnce = false
    }
    fun startVoice() {
        if (Player.playingId != null) Player.stop()
        recording = recorder.start { finishVoice(true) }
        recStart = System.currentTimeMillis()
        if (!recording) Toast.makeText(ctx, "Couldn't start the microphone", Toast.LENGTH_SHORT).show()
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVoice() else Toast.makeText(ctx, "Microphone permission is needed for voice messages", Toast.LENGTH_LONG).show()
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(c.bg).systemBarsPadding().imePadding()) {
            // ---- top bar
            Row(Modifier.fillMaxWidth().background(c.bar).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("←", color = c.barText, fontSize = 22.sp) }
                Avatar(partner?.let { r.pfps[it.uid] }, c.green, 40.dp) {}
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(partner?.let { Repo.display(room, it) } ?: "Waiting…", color = c.barText, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (partner != null) {
                        val (online, _, last) = partner.state(now)
                        val sub = when {
                            partner.hidden(now) -> ""
                            online -> "online"
                            last > 0 -> "last seen " + (if (dayFmt.format(Date(last)) == dayFmt.format(Date(now))) "today at " else dayFmt.format(Date(last)) + " at ") + timeFmt.format(Date(last))
                            else -> ""
                        }
                        if (sub.isNotBlank()) Text(sub, color = c.barText.copy(alpha = 0.8f), fontSize = 13.sp)
                    }
                }
            }

            // ---- messages (newest at the bottom), with date chips between days
            val rows = remember(list) {
                buildList<Any> {
                    var day = ""
                    for (m in list) {
                        val d = dayFmt.format(Date(m.ts.takeIf { it > 0 } ?: System.currentTimeMillis()))
                        if (d != day) { add(d); day = d }
                        add(m)
                    }
                }.reversed()
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp), reverseLayout = true) {
                items(rows, key = { if (it is Msg) it.id else "day-$it" }) { row ->
                    if (row is String) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Surface(color = c.chip, shape = RoundedCornerShape(8.dp)) {
                                Text(row, color = c.meta, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    } else if (row is Msg) {
                        Bubble(room, row, row.from == Repo.uid, row.id in pending, c, filesTick) { viewing = it }
                    }
                }
            }

            // ---- input bar
            Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.Bottom) {
                Surface(color = c.input, shape = RoundedCornerShape(24.dp), modifier = Modifier.weight(1f)) {
                    if (recording) {
                        var t by remember { mutableLongStateOf(0L) }
                        LaunchedEffect(recStart) { while (true) { t = System.currentTimeMillis() - recStart; delay(200) } }
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("🔴 ${mmss(t)}", color = c.text, modifier = Modifier.weight(1f))
                            FilterChip(selected = voiceOnce, onClick = { voiceOnce = !voiceOnce }, label = { Text("① View once") })
                            TextButton(onClick = { recorder.cancel(); recording = false; voiceOnce = false }) { Text("✕", color = c.meta) }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextField(
                                draft, { draft = it },
                                placeholder = { Text("Message", color = c.meta) },
                                modifier = Modifier.weight(1f),
                                maxLines = 5,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = c.input, unfocusedContainerColor = c.input,
                                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = c.text, unfocusedTextColor = c.text,
                                ),
                            )
                            TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Text("📎", fontSize = 20.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                val sendMode = recording || draft.isNotBlank()
                Box(
                    Modifier.size(50.dp).clip(CircleShape).background(c.green).clickable {
                        when {
                            recording -> finishVoice(true)
                            draft.isNotBlank() -> { Chat.sendText(room, draft); draft = "" }
                            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> startVoice()
                            else -> micPerm.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(if (sendMode) "➤" else "🎤", color = Color.White, fontSize = 20.sp) }
            }
        }
    }

    // ---- photo preview before sending
    photo?.let { bytes ->
        var once by remember(bytes) { mutableStateOf(false) }
        val img = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        AlertDialog(
            onDismissRequest = { photo = null },
            title = { Text("Send photo") },
            text = {
                Column {
                    if (img != null) Image(img, null, Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("① View once", modifier = Modifier.weight(1f))
                        Switch(checked = once, onCheckedChange = { once = it })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { Chat.sendMedia(room, "photo", bytes, once); photo = null }) { Text("Send") } },
            dismissButton = { TextButton(onClick = { photo = null }) { Text("Cancel") } },
        )
    }

    // ---- full-screen photo; view-once photos block screenshots and are deleted on close
    viewing?.let { m ->
        val img = remember(m.id) { loadImage(Chat.file(m), 2000) }
        val close = {
            if (m.once && m.from != Repo.uid) Chat.consume(room, m)
            viewing = null
        }
        Dialog(
            onDismissRequest = close,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                securePolicy = if (m.once) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
            ),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { close() }, contentAlignment = Alignment.Center) {
                if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else Text("Couldn't open this photo", color = Color.White)
                if (m.once) Text("① View once · tap to close", color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp))
            }
        }
    }
}

@Composable
private fun Bubble(room: String, m: Msg, mine: Boolean, pending: Boolean, c: ChatColors, filesTick: Int, onPhoto: (Msg) -> Unit) {
    val f = Chat.file(m)
    val have = remember(m.id, filesTick) { f.exists() }
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            color = if (mine) c.mine else c.theirs,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.widthIn(min = 80.dp, max = 300.dp),
        ) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                when (m.kind) {
                    "photo" -> PhotoBody(m, mine, have, f, c, filesTick) { onPhoto(m) }
                    "voice" -> VoiceBody(room, m, mine, have, f, c)
                    else -> Text(m.text, color = c.text, fontSize = 16.sp)
                }
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (m.ts > 0) timeFmt.format(Date(m.ts)) else "", color = c.meta, fontSize = 11.sp)
                    if (mine) {
                        Spacer(Modifier.width(4.dp))
                        // 🕓 not on the server yet · ✓ sent · ✓✓ delivered · blue ✓✓ seen
                        val (tick, col) = when {
                            pending -> "🕓" to c.meta
                            m.seen > 0 -> "✓✓" to c.blue
                            m.del > 0 -> "✓✓" to c.meta
                            else -> "✓" to c.meta
                        }
                        Text(tick, color = col, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoBody(m: Msg, mine: Boolean, have: Boolean, f: File, c: ChatColors, filesTick: Int, onOpen: () -> Unit) {
    if (m.once) {
        val label = when {
            m.opened > 0 -> "① Opened"
            mine -> "① Photo"
            have -> "① Photo · tap to view once"
            m.relay -> "① Photo · downloading…"
            else -> "① Photo · on your other device"
        }
        Text(label, color = c.text, fontSize = 15.sp, modifier = Modifier.clickable(enabled = !mine && have && m.opened == 0L, onClick = onOpen).padding(vertical = 6.dp))
        return
    }
    val img = remember(m.id, filesTick) { if (have) loadImage(f, 700) else null }
    if (img != null) {
        Image(
            img, null, contentScale = ContentScale.Crop,
            modifier = Modifier.width(240.dp).heightIn(max = 300.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen),
        )
    } else {
        Text(if (m.relay && !mine) "📷 Downloading…" else "📷 Photo isn't on this phone", color = c.meta, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
    }
}

@Composable
private fun VoiceBody(room: String, m: Msg, mine: Boolean, have: Boolean, f: File, c: ChatColors) {
    var playing by remember(m.id) { mutableStateOf(Player.playingId == m.id) }
    var pos by remember(m.id) { mutableLongStateOf(0L) }
    LaunchedEffect(playing) {
        while (playing) {
            pos = Player.position().toLong()
            if (Player.playingId != m.id) playing = false
            delay(200)
        }
    }
    val usable = have && !(m.once && (mine || m.opened > 0))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(230.dp).padding(vertical = 4.dp)) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(if (usable) c.green else c.meta)
                .clickable(enabled = usable) {
                    if (playing) {
                        Player.stop(); playing = false
                        if (m.once && !mine) Chat.consume(room, m)
                    } else {
                        playing = Player.play(m.id, f) {
                            playing = false
                            if (m.once && !mine) Chat.consume(room, m)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Text(if (playing) "■" else "▶", color = Color.White) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            when {
                m.once && m.opened > 0 -> Text("① Opened", color = c.meta, fontSize = 14.sp)
                m.once && mine -> Text("① Voice message", color = c.text, fontSize = 14.sp)
                !have && m.relay && !mine -> Text("🎤 Downloading…", color = c.meta, fontSize = 14.sp)
                !have -> Text("🎤 Not on this phone", color = c.meta, fontSize = 14.sp)
                else -> {
                    LinearProgressIndicator(
                        progress = { if (m.dur > 0) (pos.toFloat() / m.dur).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth(), color = c.green, trackColor = c.meta.copy(alpha = 0.3f),
                    )
                    if (m.once) Text("① View once", color = c.meta, fontSize = 11.sp)
                }
            }
            Text(mmss(if (playing) pos else m.dur), color = c.meta, fontSize = 11.sp)
        }
    }
}
