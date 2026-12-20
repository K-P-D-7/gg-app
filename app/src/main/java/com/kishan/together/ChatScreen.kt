package com.kishan.together

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** WhatsApp colours, light and dark. */
private class ChatColors(val dark: Boolean) {
    val bg = if (dark) Color(0xFF0B141A) else Color(0xFFEFEAE2)
    val bar = if (dark) Color(0xFF1F2C34) else Color(0xFF008069)
    val barText = if (dark) Color(0xFFE9EDEF) else Color.White
    val barSub = if (dark) Color(0xFF8696A0) else Color(0xE6FFFFFF)
    val mine = if (dark) Color(0xFF005C4B) else Color(0xFFD9FDD3)
    val theirs = if (dark) Color(0xFF1F2C34) else Color.White
    val text = if (dark) Color(0xFFE9EDEF) else Color(0xFF111B21)
    val meta = if (dark) Color(0x99E9EDEF) else Color(0xFF667781)
    val input = if (dark) Color(0xFF1F2C34) else Color.White
    val icon = if (dark) Color(0xFF8696A0) else Color(0xFF54656F)
    val chip = if (dark) Color(0xFF182229) else Color(0xFFFFFFFF)
    val chipText = if (dark) Color(0xFF8696A0) else Color(0xFF54656F)
    val panel = if (dark) Color(0xFF111B21) else Color(0xFFF0F2F5)
    val quote = if (dark) Color(0x33000000) else Color(0x0F000000)
    val select = Color(0x3300A884)
    val green = Color(0xFF00A884)
    val blue = Color(0xFF53BDEB)
    val red = Color(0xFFEA0038)
    val youName = if (dark) Color(0xFF06CF9C) else Color(0xFF1FA855)
    val themName = if (dark) Color(0xFFC4A1F7) else Color(0xFF7F66FF)
}

private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
private val weekdayFmt = SimpleDateFormat("EEEE", Locale.getDefault())
private val longDateFmt = SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
private val shortDateFmt = SimpleDateFormat("d MMM", Locale.getDefault())

private fun time(ts: Long) = if (ts > 0) timeFmt.format(Date(ts)).lowercase() else ""

private fun mmss(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private fun dayNum(t: Long) = (t + TimeZone.getDefault().getOffset(t)) / 86_400_000L

/** "Today", "Yesterday", a weekday within the last week, else the date. */
private fun dayLabel(ts: Long, now: Long): String = when (val d = dayNum(now) - dayNum(ts)) {
    0L -> "Today"
    1L -> "Yesterday"
    in 2..6 -> weekdayFmt.format(Date(ts))
    else -> longDateFmt.format(Date(ts))
}

private fun lastSeen(last: Long, now: Long): String = "last seen " + when (dayNum(now) - dayNum(last)) {
    0L -> "today"
    1L -> "yesterday"
    else -> shortDateFmt.format(Date(last))
} + " at " + time(last)

/** Decodes a stored photo at a reasonable size for the screen. */
private fun loadImage(f: File, maxPx: Int): ImageBitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.absolutePath, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
    BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

/** Loudness samples → 40 bars written as digits 0-9. */
private fun waveOf(s: List<Int>): String {
    if (s.isEmpty()) return ""
    val n = 40
    val max = s.max().coerceAtLeast(1)
    return (0 until n).joinToString("") { i ->
        val from = i * s.size / n
        val to = maxOf(from + 1, (i + 1) * s.size / n).coerceAtMost(s.size)
        (sqrt(s.subList(from, to).max().toFloat() / max) * 9).roundToInt().coerceIn(0, 9).toString()
    }
}

/** True for a message made of 1–3 emoji only; WhatsApp shows those large without a bubble. */
private fun jumboEmoji(t: String): Boolean {
    if (t.isBlank() || t.length > 30) return false
    val ok = t.codePoints().allMatch {
        Character.getType(it) == Character.OTHER_SYMBOL.toInt() || it == 0xFE0F || it == 0x200D || it in 0x1F3FB..0x1F3FF || it == 0x20E3
    }
    if (!ok) return false
    val b = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(t) }
    var n = 0
    while (b.next() != android.icu.text.BreakIterator.DONE) n++
    return n in 1..3
}

private sealed interface ChatRow { val key: String }
private class DayRow(val label: String) : ChatRow { override val key = "day-$label" }
private class UnreadRow(val count: Int) : ChatRow { override val key = "unread" }
private class MsgRow(val m: Msg, val first: Boolean) : ChatRow { override val key = m.id }

private enum class Rec { OFF, HOLD, LOCKED }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(room: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val c = ChatColors(MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val all by Chat.msgs.collectAsState()
    val hidden by Chat.hidden.collectAsState()
    val pending by Chat.pending.collectAsState()
    val filesTick by Chat.files.collectAsState()
    val data by Repo.data.collectAsState()
    val fg by Repo.foreground.collectAsState()
    val list = remember(all, hidden, room) { all[room].orEmpty().filter { it.id !in hidden } }
    val byId = remember(list) { list.associateBy { it.id } }
    val r = data[room] ?: Room()
    val partner = r.users.values.firstOrNull { it.uid != Repo.uid }
    val partnerName = partner?.let { Repo.display(room, it) } ?: "Waiting…"
    var now by remember { mutableLongStateOf(Repo.now()) }
    LaunchedEffect(Unit) { while (true) { now = Repo.now(); delay(1000) } }

    DisposableEffect(room) {
        Chat.open.value = room
        onDispose {
            Chat.open.value = null
            Player.stop()
            Repo.setTyping(room, "typing", false)
            Repo.setTyping(room, "rec", false)
        }
    }
    LaunchedEffect(list.size, fg) { if (fg) Chat.markSeen(room) }

    // "N unread messages" divider: fixed to the first unseen message when the chat was opened.
    val firstUnread = remember(room) { Chat.msgs.value[room].orEmpty().firstOrNull { it.from != Repo.uid && it.seen == 0L }?.id }

    val rows = remember(list, now / 60_000) {
        buildList<ChatRow> {
            var day = -1L
            var prev: Msg? = null
            val unreadAt = list.indexOfFirst { it.id == firstUnread }
            list.forEachIndexed { i, m ->
                val ts = m.ts.takeIf { it > 0 } ?: System.currentTimeMillis()
                val d = dayNum(ts)
                val newDay = d != day
                if (newDay) { add(DayRow(dayLabel(ts, now))); day = d }
                if (i == unreadAt) add(UnreadRow(list.drop(i).count { it.from != Repo.uid }))
                add(MsgRow(m, newDay || i == unreadAt || prev?.from != m.from))
                prev = m
            }
        }.reversed()
    }

    // ---- scrolling: newest at the bottom; jump down when I send, or when a message comes in while at the bottom
    val listState = rememberLazyListState()
    var newBelow by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex <= 1 } }
    LaunchedEffect(atBottom) { if (atBottom) newBelow = 0 }
    fun scrollDown() = scope.launch { listState.animateScrollToItem(0) }
    LaunchedEffect(list.lastOrNull()?.id) {
        val last = list.lastOrNull() ?: return@LaunchedEffect
        if (!started) {
            started = true
            val u = rows.indexOfFirst { it is UnreadRow }
            if (u > 4) listState.scrollToItem(u)
            return@LaunchedEffect
        }
        if (last.from == Repo.uid || listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0)
        else newBelow++
    }

    var selected by remember { mutableStateOf(setOf<String>()) }
    var reacting by remember { mutableStateOf<String?>(null) }
    var pickEmojiFor by remember { mutableStateOf<Msg?>(null) }
    var reactionsOf by remember { mutableStateOf<Msg?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<Msg?>(null) }
    var replyTo by remember { mutableStateOf<Msg?>(null) }
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    var emojiPanel by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) { if (imeVisible) emojiPanel = false }

    fun jumpTo(id: String) {
        val i = rows.indexOfFirst { it is MsgRow && it.m.id == id }
        if (i < 0) return
        scope.launch {
            listState.animateScrollToItem(i)
            flash = id; delay(1200); if (flash == id) flash = null
        }
    }

    fun startReply(m: Msg) {
        replyTo = m
        selected = emptySet(); reacting = null
        emojiPanel = false
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }

    // ---- photos: gallery or camera, then a WhatsApp-style preview with caption and view once
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    fun usePhoto(uri: android.net.Uri) {
        photo = compressPhoto(ctx, uri) ?: run {
            Toast.makeText(ctx, "Couldn't read that photo", Toast.LENGTH_SHORT).show(); null
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) usePhoto(uri) }
    val camFile = remember { File(ctx.cacheDir, "camera/shot.jpg") }
    val camUri = remember {
        camFile.parentFile?.mkdirs()
        FileProvider.getUriForFile(ctx, ctx.packageName + ".files", camFile)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) usePhoto(camUri) }
    fun openCamera() = runCatching { camera.launch(camUri) }.onFailure {
        Toast.makeText(ctx, "No camera app found", Toast.LENGTH_SHORT).show()
    }

    // ---- voice notes: hold the mic to record, release to send, slide left to cancel, slide up to lock
    val recorder = remember { Recorder(ctx) }
    var rec by remember { mutableStateOf(Rec.OFF) }
    var recStart by remember { mutableLongStateOf(0L) }
    var voiceOnce by remember { mutableStateOf(false) }
    val samples = remember { mutableListOf<Int>() }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    fun finishVoice(send: Boolean) {
        if (rec == Rec.OFF) return
        val res = if (send) recorder.stop() else { recorder.cancel(); null }
        val once = voiceOnce
        rec = Rec.OFF; voiceOnce = false
        Repo.setTyping(room, "rec", false)
        if (send && res != null) {
            Chat.sendMedia(room, "voice", res.first, once, res.second, re = replyTo?.id, wave = waveOf(samples))
            replyTo = null
            scrollDown()
        } else if (send) Toast.makeText(ctx, "Too short", Toast.LENGTH_SHORT).show()
    }
    fun startVoice(): Boolean {
        if (Player.playingId != null) Player.stop()
        samples.clear()
        val ok = recorder.start { finishVoice(true) }
        if (!ok) { Toast.makeText(ctx, "Couldn't start the microphone", Toast.LENGTH_SHORT).show(); return false }
        recStart = System.currentTimeMillis()
        rec = Rec.HOLD
        return true
    }
    LaunchedEffect(rec != Rec.OFF) {
        while (rec != Rec.OFF) {
            samples += recorder.amp()
            Repo.setTyping(room, "rec", true)
            delay(100)
        }
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        Toast.makeText(
            ctx, if (ok) "Hold the mic to record" else "Microphone permission is needed for voice messages", Toast.LENGTH_LONG,
        ).show()
    }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }

    fun sendText() {
        if (draft.text.isBlank()) return
        Chat.sendText(room, draft.text, replyTo?.id)
        draft = TextFieldValue("")
        replyTo = null
        Repo.setTyping(room, "typing", false)
        scrollDown()
    }

    Dialog(
        onDismissRequest = {
            when {
                selected.isNotEmpty() -> { selected = emptySet(); reacting = null }
                emojiPanel -> { emojiPanel = false }
                else -> onClose()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(c.bg)) {
            // ---- top bar (or the selection bar while messages are selected)
            Box(Modifier.fillMaxWidth().background(c.bar).statusBarsPadding()) {
                if (selected.isEmpty()) {
                    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.clip(RoundedCornerShape(30.dp)).clickable(onClick = onClose).padding(start = 4.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Ic.back, "Back", tint = c.barText, modifier = Modifier.size(24.dp))
                            ChatAvatar(partner?.let { r.pfps[it.uid] }, 40.dp)
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(partnerName, color = c.barText, fontWeight = FontWeight.Medium, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = when {
                                partner == null -> ""
                                now - partner.rec < 6000 -> "recording audio…"
                                now - partner.typing < 6000 -> "typing…"
                                partner.hidden(now) -> ""
                                partner.state(now).first -> "online"
                                partner.state(now).third > 0 -> lastSeen(partner.state(now).third, now)
                                else -> ""
                            }
                            if (sub.isNotBlank()) Text(sub, color = c.barSub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Ic.more, "More", tint = c.barText) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Clear chat") }, onClick = { menu = false; askClear = true })
                            }
                        }
                    }
                } else {
                    val sel = list.filter { it.id in selected }
                    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selected = emptySet(); reacting = null }) { Icon(Ic.back, "Cancel", tint = c.barText) }
                        Text("${selected.size}", color = c.barText, fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (sel.size == 1 && sel[0].kind != "deleted") {
                            IconButton(onClick = { startReply(sel[0]) }) { Icon(Ic.reply, "Reply", tint = c.barText) }
                        }
                        if (sel.isNotEmpty() && sel.all { it.kind == "text" || (it.kind == "photo" && it.text.isNotBlank() && !it.once) }) {
                            IconButton(onClick = {
                                clipboard.setText(AnnotatedString(sel.joinToString("\n") { it.text }))
                                Toast.makeText(ctx, if (sel.size == 1) "Message copied" else "Messages copied", Toast.LENGTH_SHORT).show()
                                selected = emptySet(); reacting = null
                            }) { Icon(Ic.copy, "Copy", tint = c.barText) }
                        }
                        IconButton(onClick = { reacting = null; askDelete = true }) { Icon(Ic.delete, "Delete", tint = c.barText) }
                    }
                }
            }

            // ---- messages
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(Modifier.fillMaxSize(), state = listState, reverseLayout = true, contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is DayRow -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Surface(color = c.chip, shape = RoundedCornerShape(8.dp), shadowElevation = 0.5.dp) {
                                    Text(row.label, color = c.chipText, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                                }
                            }
                            is UnreadRow -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(c.chip.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                                Text(
                                    "${row.count} unread message${if (row.count == 1) "" else "s"}".uppercase(),
                                    color = c.chipText, fontSize = 12.5.sp, modifier = Modifier.padding(vertical = 5.dp),
                                )
                            }
                            is MsgRow -> {
                                val m = row.m
                                val mine = m.from == Repo.uid
                                MessageRow(
                                    room = room, m = m, mine = mine, first = row.first, c = c,
                                    pending = m.id in pending, filesTick = filesTick,
                                    quoted = m.re.takeIf { it.isNotBlank() }?.let { byId[it] }, hasQuote = m.re.isNotBlank(),
                                    quoteName = { q -> if (q.from == Repo.uid) "You" else partnerName },
                                    pfp = r.pfps[m.from],
                                    selected = m.id in selected || flash == m.id,
                                    selecting = selected.isNotEmpty(),
                                    reacting = reacting == m.id,
                                    onTap = {
                                        if (selected.isNotEmpty()) {
                                            selected = if (m.id in selected) selected - m.id else selected + m.id
                                            reacting = null
                                        } else if (m.kind == "photo" && Chat.file(m).exists() && !(m.once && (mine || m.opened > 0))) {
                                            viewing = m
                                        }
                                    },
                                    onLongPress = {
                                        selected = if (m.id in selected) selected - m.id else selected + m.id
                                        reacting = if (selected.size == 1 && m.id in selected && m.kind != "deleted") m.id else null
                                    },
                                    onReply = { startReply(m) },
                                    onQuote = { jumpTo(m.re) },
                                    onReact = { e -> Chat.react(room, m, e); selected = emptySet(); reacting = null },
                                    onMoreEmoji = { pickEmojiFor = m; reacting = null },
                                    onDismissReact = { reacting = null },
                                    onShowReactions = { reactionsOf = m },
                                )
                            }
                        }
                    }
                }
                // Scroll-to-bottom button, with a count of messages that came in while scrolled up.
                if (!atBottom) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                        Surface(shape = CircleShape, color = c.chip, shadowElevation = 3.dp, modifier = Modifier.size(42.dp).clickable { scrollDown() }) {
                            Box(contentAlignment = Alignment.Center) { Icon(Ic.down, "Scroll down", tint = c.icon) }
                        }
                        if (newBelow > 0) {
                            Box(
                                Modifier.align(Alignment.TopStart).offset((-4).dp, (-6).dp).clip(CircleShape).background(c.green).padding(horizontal = 6.dp, vertical = 1.dp),
                            ) { Text("$newBelow", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }

            // ---- input bar
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                    Surface(color = c.input, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f), shadowElevation = 0.5.dp) {
                        Column {
                            replyTo?.let { q ->
                                Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp)) {
                                    Quote(q, if (q.from == Repo.uid) "You" else partnerName, q.from == Repo.uid, c, filesTick) {}
                                    IconButton(onClick = { replyTo = null }, modifier = Modifier.align(Alignment.TopEnd).size(32.dp)) {
                                        Icon(Ic.close, "Cancel reply", tint = c.icon, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            when (rec) {
                                Rec.HOLD -> RecordingRow(recStart, c) {
                                    Row(Modifier.offset { IntOffset((dragX / 2).roundToInt(), 0) }, verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Ic.left, null, tint = c.icon, modifier = Modifier.size(18.dp))
                                        Text("Slide to cancel", color = c.icon, fontSize = 15.sp)
                                    }
                                }
                                Rec.LOCKED -> RecordingRow(recStart, c) {
                                    IconButton(onClick = { finishVoice(false) }) { Icon(Ic.delete, "Delete", tint = c.icon) }
                                    OnceToggle(voiceOnce, c, light = false) {
                                        voiceOnce = !voiceOnce
                                        Toast.makeText(ctx, if (voiceOnce) "Voice message set to view once" else "View once off", Toast.LENGTH_SHORT).show()
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                Rec.OFF -> Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.heightIn(min = 50.dp)) {
                                    IconButton(onClick = {
                                        if (emojiPanel) { emojiPanel = false; runCatching { focus.requestFocus() }; keyboard?.show() }
                                        else { keyboard?.hide(); emojiPanel = true }
                                    }, modifier = Modifier.padding(bottom = 1.dp)) {
                                        Icon(if (emojiPanel) Ic.keyboard else Ic.emoji, "Emoji", tint = c.icon, modifier = Modifier.size(24.dp))
                                    }
                                    BasicTextField(
                                        value = draft,
                                        onValueChange = { draft = it; Repo.setTyping(room, "typing", it.text.isNotBlank()) },
                                        modifier = Modifier.weight(1f).padding(vertical = 14.dp).focusRequester(focus),
                                        textStyle = TextStyle(color = c.text, fontSize = 17.sp),
                                        cursorBrush = SolidColor(c.green),
                                        maxLines = 6,
                                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                        decorationBox = { inner ->
                                            Box {
                                                if (draft.text.isEmpty()) Text("Message", color = c.icon, fontSize = 17.sp)
                                                inner()
                                            }
                                        },
                                    )
                                    IconButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.padding(bottom = 1.dp)) {
                                        Icon(Ic.attach, "Attach", tint = c.icon, modifier = Modifier.size(24.dp).scale(scaleX = -1f, scaleY = 1f))
                                    }
                                    if (draft.text.isEmpty()) {
                                        IconButton(onClick = { openCamera() }, modifier = Modifier.padding(bottom = 1.dp)) {
                                            Icon(Ic.camera, "Camera", tint = c.icon, modifier = Modifier.size(24.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    val sendMode = rec == Rec.LOCKED || draft.text.isNotBlank()
                    val density = LocalDensity.current
                    val cancelPx = with(density) { 110.dp.toPx() }
                    val lockPx = with(density) { 90.dp.toPx() }
                    Box {
                        if (rec == Rec.HOLD) {
                            Surface(
                                shape = RoundedCornerShape(24.dp), color = c.input, shadowElevation = 3.dp,
                                modifier = Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (-130).dp.roundToPx() + (dragY / 2).roundToInt()) },
                            ) {
                                Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Ic.lock, "Lock", tint = c.icon, modifier = Modifier.size(20.dp))
                                    Icon(Ic.up, null, tint = c.icon, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                        val btn = Modifier
                            .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
                            .scale(if (rec == Rec.HOLD) 1.5f else 1f)
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(c.green)
                        Box(
                            if (sendMode) btn.clickable { if (rec == Rec.LOCKED) finishVoice(true) else sendText() }
                            else btn.pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown()
                                    if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                        micPerm.launch(Manifest.permission.RECORD_AUDIO)
                                        return@awaitEachGesture
                                    }
                                    if (!startVoice()) return@awaitEachGesture
                                    val t0 = System.currentTimeMillis()
                                    var dx = 0f
                                    var dy = 0f
                                    var outcome = 0 // 0 = released, 1 = cancelled, 2 = locked
                                    try {
                                        while (true) {
                                            val ch = awaitPointerEvent().changes.firstOrNull() ?: break
                                            if (!ch.pressed) break
                                            val d = ch.positionChange()
                                            ch.consume()
                                            dx = (dx + d.x).coerceAtMost(0f)
                                            dy = (dy + d.y).coerceAtMost(0f)
                                            if (abs(dx) > abs(dy)) { dragX = dx; dragY = 0f } else { dragY = dy; dragX = 0f }
                                            if (rec == Rec.OFF) break // hit the 2-minute limit and already sent
                                            if (dx < -cancelPx) { outcome = 1; break }
                                            if (dy < -lockPx) { outcome = 2; break }
                                        }
                                    } catch (e: CancellationException) {
                                        dragX = 0f; dragY = 0f
                                        finishVoice(false)
                                        throw e
                                    }
                                    dragX = 0f; dragY = 0f
                                    when {
                                        rec == Rec.OFF -> {}
                                        outcome == 1 -> finishVoice(false)
                                        outcome == 2 -> { rec = Rec.LOCKED }
                                        System.currentTimeMillis() - t0 < 600 -> {
                                            finishVoice(false)
                                            Toast.makeText(ctx, "Hold to record, release to send", Toast.LENGTH_SHORT).show()
                                        }
                                        else -> finishVoice(true)
                                    }
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) { Icon(if (sendMode) Ic.send else Ic.mic, if (sendMode) "Send" else "Record", tint = Color.White, modifier = Modifier.size(24.dp)) }
                    }
                }
                if (emojiPanel) EmojiPanel(c, onPick = { e ->
                    val s = draft.selection
                    val t = draft.text.replaceRange(s.min, s.max, e)
                    draft = TextFieldValue(t, TextRange(s.min + e.length))
                    Repo.setTyping(room, "typing", true)
                }, onBackspace = {
                    val s = draft.selection
                    if (s.min != s.max) {
                        draft = TextFieldValue(draft.text.removeRange(s.min, s.max), TextRange(s.min))
                    } else if (s.min > 0) {
                        val b = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(draft.text) }
                        val from = b.preceding(s.min).coerceAtLeast(0)
                        draft = TextFieldValue(draft.text.removeRange(from, s.min), TextRange(from))
                    }
                })
            }
        }
    }

    // ---- delete selected messages
    if (askDelete) {
        val sel = list.filter { it.id in selected }
        val forAll = sel.isNotEmpty() && sel.all { it.from == Repo.uid && it.kind != "deleted" }
        AlertDialog(
            onDismissRequest = { askDelete = false },
            text = { Text(if (sel.size == 1) "Delete message?" else "Delete ${sel.size} messages?", fontSize = 17.sp) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (forAll) TextButton(onClick = {
                        Chat.deleteForEveryone(room, sel); askDelete = false; selected = emptySet()
                    }) { Text("Delete for everyone", color = c.green) }
                    TextButton(onClick = { Chat.deleteForMe(sel); askDelete = false; selected = emptySet() }) { Text("Delete for me", color = c.green) }
                    TextButton(onClick = { askDelete = false }) { Text("Cancel", color = c.green) }
                }
            },
        )
    }
    if (askClear) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("Clear this chat?") },
            text = { Text("Messages are removed from this phone only.") },
            confirmButton = { TextButton(onClick = { Chat.deleteForMe(list); askClear = false }) { Text("Clear chat", color = c.green) } },
            dismissButton = { TextButton(onClick = { askClear = false }) { Text("Cancel", color = c.green) } },
        )
    }

    // ---- full emoji list for a reaction
    pickEmojiFor?.let { m ->
        Dialog(onDismissRequest = { pickEmojiFor = null }) {
            Surface(shape = RoundedCornerShape(16.dp), color = c.panel) {
                LazyVerticalGrid(GridCells.Adaptive(46.dp), Modifier.heightIn(max = 420.dp).padding(8.dp)) {
                    items(EMOJIS) { e ->
                        Box(Modifier.size(46.dp).clip(CircleShape).clickable {
                            Chat.react(room, m, e); pickEmojiFor = null; selected = emptySet()
                        }, contentAlignment = Alignment.Center) { Text(e, fontSize = 26.sp) }
                    }
                }
            }
        }
    }

    // ---- who reacted
    reactionsOf?.let { m0 ->
        val m = byId[m0.id] ?: m0
        AlertDialog(
            onDismissRequest = { reactionsOf = null },
            title = { Text("${m.rx.size} reaction${if (m.rx.size == 1) "" else "s"}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.rx.forEach { (uid, e) ->
                        val me = uid == Repo.uid
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = me) { Chat.unreact(room, m); reactionsOf = null }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChatAvatar(r.pfps[uid], 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (me) "You" else partnerName, fontWeight = FontWeight.Medium)
                                if (me) Text("Tap to remove", color = Color.Gray, fontSize = 13.sp)
                            }
                            Text(e, fontSize = 24.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reactionsOf = null }) { Text("Close", color = c.green) } },
        )
    }

    // ---- photo preview before sending
    photo?.let { bytes ->
        PhotoSend(bytes, partnerName, c, onCancel = { photo = null }) { caption, once ->
            Chat.sendMedia(room, "photo", bytes, once, caption = caption, re = replyTo?.id)
            replyTo = null
            photo = null
            scrollDown()
        }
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
                decorFitsSystemWindows = false,
                securePolicy = if (m.once) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
            ),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (img != null) Image(img, null, Modifier.fillMaxSize().clickable { close() }, contentScale = ContentScale.Fit)
                else Text("Couldn't open this photo", color = Color.White, modifier = Modifier.align(Alignment.Center))
                Row(
                    Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.4f)).statusBarsPadding().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = close) { Icon(Ic.back, "Back", tint = Color.White) }
                    Column {
                        Text(if (m.from == Repo.uid) "You" else partnerName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        Text(dayLabel(m.ts, now) + ", " + time(m.ts), color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                    }
                }
                if (m.once) Text(
                    "View once", color = Color.White,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
                )
                else if (m.text.isNotBlank()) Text(
                    m.text, color = Color.White, fontSize = 16.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.4f))
                        .navigationBarsPadding().padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatAvatar(photo: String?, size: androidx.compose.ui.unit.Dp) {
    val img = remember(photo) { photo?.takeIf { it.isNotBlank() }?.let { decodePhoto(it) } }
    if (img != null) {
        Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(CircleShape))
    } else {
        Box(Modifier.size(size).clip(CircleShape).background(Color(0xFFDFE5E7)), contentAlignment = Alignment.Center) {
            Icon(Ic.person, null, tint = Color.White, modifier = Modifier.size(size * 0.7f))
        }
    }
}

/** Speech bubble with WhatsApp's little tail on the first message of a group. */
private class BubbleShape(private val mine: Boolean, private val tail: Boolean, private val tw: Float, private val r: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val th = minOf(tw * 1.4f, h - r)
        val p = Path()
        if (mine) {
            val right = w - tw
            if (!tail) p.addRoundRect(RoundRect(0f, 0f, right, h, CornerRadius(r)))
            else {
                p.moveTo(0f, r)
                p.arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
                p.lineTo(w, 0f)
                p.lineTo(right, th)
                p.lineTo(right, h - r)
                p.arcTo(Rect(right - 2 * r, h - 2 * r, right, h), 0f, 90f, false)
                p.lineTo(r, h)
                p.arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
                p.close()
            }
        } else {
            val left = tw
            if (!tail) p.addRoundRect(RoundRect(left, 0f, w, h, CornerRadius(r)))
            else {
                p.moveTo(0f, 0f)
                p.lineTo(w - r, 0f)
                p.arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
                p.lineTo(w, h - r)
                p.arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                p.lineTo(left + r, h)
                p.arcTo(Rect(left, h - 2 * r, left + 2 * r, h), 90f, 90f, false)
                p.lineTo(left, th)
                p.close()
            }
        }
        return Outline.Generic(p)
    }
}

private val TAIL = 8.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    room: String, m: Msg, mine: Boolean, first: Boolean, c: ChatColors,
    pending: Boolean, filesTick: Int,
    quoted: Msg?, hasQuote: Boolean, quoteName: (Msg) -> String, pfp: String?,
    selected: Boolean, selecting: Boolean, reacting: Boolean,
    onTap: () -> Unit, onLongPress: () -> Unit, onReply: () -> Unit, onQuote: () -> Unit,
    onReact: (String) -> Unit, onMoreEmoji: () -> Unit, onDismissReact: () -> Unit, onShowReactions: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val trigger = with(density) { 64.dp.toPx() }
    val swipe = remember(m.id) { Animatable(0f) }
    val canSwipe = !selecting && m.kind != "deleted"
    val maxW = (LocalConfiguration.current.screenWidthDp * 0.82f).dp
    val f = Chat.file(m)
    val have = remember(m.id, filesTick) { f.exists() }
    val jumbo = m.kind == "text" && !hasQuote && jumboEmoji(m.text)

    Box(
        Modifier.fillMaxWidth()
            .background(if (selected) c.select else Color.Transparent)
            .padding(top = if (first) 6.dp else 1.dp, bottom = if (m.rx.isNotEmpty()) 14.dp else 1.dp)
            .pointerInput(m.id, canSwipe) {
                if (!canSwipe) return@pointerInput
                var buzzed = false
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (swipe.value >= trigger) onReply()
                        buzzed = false
                        scope.launch { swipe.animateTo(0f) }
                    },
                    onDragCancel = { buzzed = false; scope.launch { swipe.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    val v = (swipe.value + amount).coerceIn(0f, trigger * 1.3f)
                    if (v >= trigger && !buzzed) { buzzed = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    scope.launch { swipe.snapTo(v) }
                }
            }
            .combinedClickable(onClick = onTap, onLongClick = onLongPress),
    ) {
        if (swipe.value > 4f) {
            Box(
                Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(32.dp).clip(CircleShape)
                    .background(c.chip.copy(alpha = (swipe.value / trigger).coerceIn(0f, 1f))),
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.reply, null, tint = c.icon.copy(alpha = (swipe.value / trigger).coerceIn(0f, 1f)), modifier = Modifier.size(18.dp)) }
        }
        Column(
            Modifier.fillMaxWidth().offset { IntOffset(swipe.value.roundToInt(), 0) }.padding(horizontal = 6.dp),
            horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        ) {
            Box {
                val shape = BubbleShape(mine, first, with(density) { TAIL.toPx() }, with(density) { 8.dp.toPx() })
                Box(
                    Modifier.widthIn(max = maxW)
                        .then(if (jumbo) Modifier else Modifier.background(if (mine) c.mine else c.theirs, shape))
                        .padding(start = if (mine) 3.dp else TAIL + 3.dp, end = if (mine) TAIL + 3.dp else 3.dp, top = 3.dp, bottom = 3.dp),
                ) {
                    Column(if (hasQuote) Modifier.width(IntrinsicSize.Max) else Modifier) {
                        if (hasQuote) {
                            if (quoted != null) Quote(quoted, quoteName(quoted), quoted.from == Repo.uid, c, filesTick, onQuote)
                            else Quote(null, "", false, c, filesTick) {}
                            Spacer(Modifier.height(2.dp))
                        }
                        when {
                            m.kind == "deleted" -> TextBody(
                                if (mine) "You deleted this message" else "This message was deleted", m, mine, pending, c,
                                italic = true, icon = Ic.block,
                            )
                            jumbo -> Column(horizontalAlignment = Alignment.End) {
                                Text(m.text, fontSize = 44.sp, lineHeight = 52.sp)
                                Surface(color = c.chip, shape = RoundedCornerShape(10.dp)) {
                                    Box(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) { Meta(m, mine, pending, c) }
                                }
                            }
                            m.once -> OnceBody(room, m, mine, have, pending, c)
                            m.kind == "photo" -> PhotoBody(m, mine, have, f, pending, c, filesTick)
                            m.kind == "voice" -> VoiceBody(room, m, mine, have, f, pending, c, pfp)
                            else -> TextBody(m.text, m, mine, pending, c)
                        }
                    }
                }
                if (reacting) ReactionBar(mine, c, m.rx[Repo.uid], onReact, onMoreEmoji, onDismissReact)
            }
            if (m.rx.isNotEmpty()) {
                val counts = m.rx.values.groupingBy { it }.eachCount()
                Surface(
                    color = c.chip, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, c.bg),
                    modifier = Modifier
                        .padding(start = if (mine) 0.dp else TAIL + 10.dp, end = if (mine) TAIL + 10.dp else 0.dp)
                        .offset(y = (-6).dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onShowReactions),
                ) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        counts.keys.forEach { Text(it, fontSize = 14.sp) }
                        if (m.rx.size > 1) Text(" ${m.rx.size}", color = c.chipText, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** 👍 ❤️ 😂 😮 😢 🙏 ➕ above a long-pressed message. */
@Composable
private fun ReactionBar(mine: Boolean, c: ChatColors, current: String?, onReact: (String) -> Unit, onMore: () -> Unit, onDismiss: () -> Unit) {
    val y = with(LocalDensity.current) { (-58).dp.roundToPx() }
    Popup(
        alignment = if (mine) Alignment.TopEnd else Alignment.TopStart,
        offset = IntOffset(0, y),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(shape = RoundedCornerShape(28.dp), color = c.chip, shadowElevation = 6.dp) {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                QUICK_REACTIONS.forEach { e ->
                    Box(
                        Modifier.size(42.dp).clip(CircleShape)
                            .background(if (e == current) c.icon.copy(alpha = 0.25f) else Color.Transparent)
                            .clickable { onReact(e) },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 26.sp) }
                }
                Box(
                    Modifier.padding(start = 2.dp).size(36.dp).clip(CircleShape).background(c.icon.copy(alpha = 0.18f)).clickable(onClick = onMore),
                    contentAlignment = Alignment.Center,
                ) { Text("+", color = c.icon, fontSize = 22.sp) }
            }
        }
    }
}

/** Time and ticks: 🕓 not sent yet · ✓ sent · ✓✓ delivered · blue ✓✓ seen. */
@Composable
private fun Meta(m: Msg, mine: Boolean, pending: Boolean, c: ChatColors, color: Color = c.meta) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(time(m.ts), color = color, fontSize = 11.sp)
        if (mine && m.kind != "deleted") {
            Spacer(Modifier.width(3.dp))
            when {
                pending -> Icon(Ic.clock, "Sending", tint = color, modifier = Modifier.size(13.dp))
                m.seen > 0 -> Icon(Ic.ticks, "Seen", tint = c.blue, modifier = Modifier.size(16.dp))
                m.del > 0 -> Icon(Ic.ticks, "Delivered", tint = color, modifier = Modifier.size(16.dp))
                else -> Icon(Ic.tick, "Sent", tint = color, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Text with the time tucked into the last line, the way WhatsApp does it. */
@Composable
private fun TextBody(
    text: String, m: Msg, mine: Boolean, pending: Boolean, c: ChatColors,
    italic: Boolean = false, icon: ImageVector? = null,
) {
    Box(Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = c.meta, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(
                buildAnnotatedString {
                    append(text)
                    // Invisible copy of the time so the last line leaves room for it.
                    withStyle(SpanStyle(color = Color.Transparent, fontSize = 11.sp)) {
                        append("\u00A0\u00A0\u00A0" + time(m.ts) + if (mine && m.kind != "deleted") "\u00A0\u00A0\u00A0\u00A0\u00A0\u00A0" else "")
                    }
                },
                color = if (italic) c.meta else c.text,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            )
        }
        Box(Modifier.align(Alignment.BottomEnd).offset(y = 2.dp)) { Meta(m, mine, pending, c) }
    }
}

/** The quoted message at the top of a reply (and above the input box while replying). */
@Composable
private fun Quote(q: Msg?, name: String, fromMe: Boolean, c: ChatColors, filesTick: Int, onClick: () -> Unit) {
    val col = if (fromMe) c.youName else c.themName
    val thumb = remember(q?.id, filesTick) {
        if (q != null && q.kind == "photo" && !q.once) Chat.file(q).takeIf { it.exists() }?.let { loadImage(it, 150) } else null
    }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(7.dp)).background(c.quote).clickable(onClick = onClick),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(col))
        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp)) {
            if (q != null) {
                Text(name, color = col, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(Chat.preview(q), color = c.meta, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                Text("Message unavailable", color = c.meta, fontSize = 13.5.sp, fontStyle = FontStyle.Italic)
            }
        }
        if (thumb != null) Image(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.width(52.dp).fillMaxHeight())
    }
}

@Composable
private fun PhotoBody(m: Msg, mine: Boolean, have: Boolean, f: File, pending: Boolean, c: ChatColors, filesTick: Int) {
    val img = remember(m.id, filesTick) { if (have) loadImage(f, 800) else null }
    Column(Modifier.width(260.dp)) {
        Box {
            if (img != null) {
                val ratio = (img.width.toFloat() / img.height.coerceAtLeast(1)).coerceIn(0.7f, 1.6f)
                Image(
                    img, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(6.dp)),
                )
            } else {
                Box(
                    Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Ic.image, null, tint = Color.White, modifier = Modifier.size(40.dp))
                        Text(if (m.relay && !mine) "Downloading…" else "Photo isn't on this phone", color = Color.White, fontSize = 13.sp)
                    }
                }
            }
            if (m.text.isBlank()) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 5.dp, vertical = 1.dp),
                ) { Meta(m, mine, pending, c, Color.White) }
            }
        }
        if (m.text.isNotBlank()) TextBody(m.text, m, mine, pending, c)
    }
}

/** View-once photo or voice note: shows only "Photo"/"Voice message" or "Opened". */
@Composable
private fun OnceBody(room: String, m: Msg, mine: Boolean, have: Boolean, pending: Boolean, c: ChatColors) {
    val opened = m.opened > 0
    val label = when {
        opened -> "Opened"
        m.kind == "voice" -> "Voice message"
        else -> "Photo"
    }
    val sub = when {
        opened || mine -> ""
        have -> if (m.kind == "voice") "Tap ▶ to play once" else "Tap to view once"
        m.relay -> "Downloading…"
        else -> "On your other device"
    }
    if (m.kind == "voice" && !mine && !opened && have) {
        VoiceBody(room, m, false, true, Chat.file(m), pending, c, null)
        return
    }
    Row(Modifier.widthIn(min = 200.dp).padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(26.dp).clip(CircleShape)
                .then(if (opened) Modifier.border(1.5.dp, c.meta, CircleShape) else Modifier.background(c.green)),
            contentAlignment = Alignment.Center,
        ) { Text("1", color = if (opened) c.meta else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = if (opened) c.meta else c.text, fontSize = 15.sp)
            if (sub.isNotBlank()) Text(sub, color = c.meta, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.align(Alignment.Bottom)) { Meta(m, mine, pending, c) }
    }
}

@Composable
private fun VoiceBody(room: String, m: Msg, mine: Boolean, have: Boolean, f: File, pending: Boolean, c: ChatColors, pfp: String?) {
    var playing by remember(m.id) { mutableStateOf(Player.isPlaying(m.id)) }
    var pos by remember(m.id) { mutableIntStateOf(Player.position(m.id)) }
    var speed by remember { mutableFloatStateOf(Player.speed) }
    var startedOnce by remember(m.id) { mutableStateOf(false) }
    val dur = m.dur.toInt().coerceAtLeast(1)
    LaunchedEffect(playing) {
        while (playing) {
            pos = Player.position(m.id)
            if (!Player.isPlaying(m.id)) playing = false
            delay(80)
        }
    }
    // A view-once voice note that was started is used up once you leave it.
    DisposableEffect(m.id) { onDispose { if (startedOnce && m.once && !mine) Chat.consume(room, m) } }
    val usable = have && !(m.once && (mine || m.opened > 0))
    val played = m.opened > 0
    val badge = if (played) c.blue else c.green
    val accent = if (mine) c.blue.copy(alpha = if (played) 1f else 0.9f) else c.green

    @Composable
    fun side() {
        Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
            if (playing || pos > 0) {
                Surface(shape = RoundedCornerShape(14.dp), color = c.icon.copy(alpha = 0.5f), modifier = Modifier.clickable { Player.nextSpeed(); speed = Player.speed }) {
                    Text(
                        (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()) + "×",
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            } else if (m.once) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(c.green), contentAlignment = Alignment.Center) {
                    Text("1", color = Color.White, fontWeight = FontWeight.Bold)
                }
            } else {
                ChatAvatar(pfp, 46.dp)
                Icon(Ic.mic, null, tint = badge, modifier = Modifier.align(Alignment.BottomEnd).offset(x = 2.dp).size(18.dp))
            }
        }
    }

    Row(Modifier.width(280.dp).padding(start = 4.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!mine) side()
        IconButton(
            enabled = usable,
            onClick = {
                if (playing) {
                    Player.pause(); playing = false
                } else {
                    playing = Player.play(m.id, f, if (pos >= dur - 150) 0 else pos) {
                        playing = false
                        pos = 0
                        if (m.once && !mine) Chat.consume(room, m)
                    }
                    if (playing) {
                        Chat.markPlayed(room, m)
                        if (m.once) startedOnce = true
                    }
                }
            },
        ) {
            Icon(if (playing) Ic.pause else Ic.play, if (playing) "Pause" else "Play", tint = if (usable) c.icon else c.meta.copy(alpha = 0.5f), modifier = Modifier.size(34.dp))
        }
        Column(Modifier.weight(1f)) {
            if (!have && !mine) {
                Text(if (m.relay) "Downloading…" else "Not on this phone", color = c.meta, fontSize = 13.sp, modifier = Modifier.height(30.dp).padding(top = 6.dp))
            } else {
                Waveform(m.wave, m.id, pos.toFloat() / dur, accent, c.meta.copy(alpha = 0.45f), usable) { frac ->
                    pos = (frac * dur).toInt()
                    Player.seek(m.id, pos)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(mmss((if (playing || pos > 0) pos else dur).toLong()), color = c.meta, fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Meta(m, mine, pending, c)
            }
        }
        if (mine) side()
    }
}

@Composable
private fun Waveform(wave: String, id: String, progress: Float, active: Color, idle: Color, enabled: Boolean, onSeek: (Float) -> Unit) {
    val bars = remember(wave, id) {
        if (wave.length >= 8) wave.map { (it - '0').coerceIn(0, 9) }
        else List(40) { i -> ((id.hashCode() * 31 + i * 7919).let { abs(it) } % 8) + 1 }
    }
    Canvas(
        Modifier.fillMaxWidth().height(30.dp)
            .pointerInput(enabled) { if (enabled) detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(enabled) {
                if (enabled) detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onSeek((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        val n = bars.size
        val gap = size.width / n
        val p = progress.coerceIn(0f, 1f)
        bars.forEachIndexed { i, b ->
            val h = size.height * (0.15f + 0.75f * b / 9f)
            val x = i * gap + gap / 2
            drawLine(
                if ((i + 0.5f) / n <= p) active else idle,
                Offset(x, (size.height - h) / 2), Offset(x, (size.height + h) / 2),
                strokeWidth = gap * 0.55f, cap = StrokeCap.Round,
            )
        }
        drawCircle(active, radius = 6.dp.toPx(), center = Offset((p * size.width).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()), size.height / 2))
    }
}

/** Red blinking mic and timer while recording. */
@Composable
private fun RecordingRow(recStart: Long, c: ChatColors, trailing: @Composable RowScope.() -> Unit) {
    var t by remember { mutableLongStateOf(0L) }
    var blink by remember { mutableStateOf(true) }
    LaunchedEffect(recStart) {
        var i = 0
        while (true) { t = System.currentTimeMillis() - recStart; if (i++ % 3 == 0) blink = !blink; delay(170) }
    }
    Row(Modifier.fillMaxWidth().height(50.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.mic, null, tint = c.red.copy(alpha = if (blink) 1f else 0.3f), modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(mmss(t), color = c.text, fontSize = 17.sp)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** The "1" circle that turns view once on. */
@Composable
private fun OnceToggle(on: Boolean, c: ChatColors, light: Boolean, onClick: () -> Unit) {
    val line = if (light) Color.White else c.icon
    Box(
        Modifier.size(30.dp).clip(CircleShape)
            .then(if (on) Modifier.background(c.green) else Modifier.border(1.5.dp, line, CircleShape))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text("1", color = if (on) Color.White else line, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun EmojiPanel(c: ChatColors, onPick: (String) -> Unit, onBackspace: () -> Unit) {
    Column(Modifier.fillMaxWidth().height(300.dp).background(c.panel)) {
        LazyVerticalGrid(GridCells.Adaptive(46.dp), Modifier.weight(1f).padding(horizontal = 4.dp)) {
            items(EMOJIS) { e ->
                Box(Modifier.size(46.dp).clip(CircleShape).clickable { onPick(e) }, contentAlignment = Alignment.Center) {
                    Text(e, fontSize = 28.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onBackspace) { Icon(Ic.backspace, "Backspace", tint = c.icon) }
        }
    }
}

/** Full-screen preview before sending a photo: caption, view once, send. */
@Composable
private fun PhotoSend(bytes: ByteArray, to: String, c: ChatColors, onCancel: () -> Unit, onSend: (String, Boolean) -> Unit) {
    val ctx = LocalContext.current
    val img = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    var caption by remember(bytes) { mutableStateOf("") }
    var once by remember(bytes) { mutableStateOf(false) }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp)) {
                IconButton(onClick = onCancel) { Icon(Ic.close, "Cancel", tint = Color.White) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFF1F2C34), shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f)) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            caption, { caption = it },
                            modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                            textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
                            cursorBrush = SolidColor(c.green),
                            maxLines = 4,
                            enabled = !once,
                            decorationBox = { inner ->
                                Box {
                                    if (caption.isEmpty()) Text(if (once) "View once photo" else "Add a caption…", color = Color(0xFF8696A0), fontSize = 17.sp)
                                    inner()
                                }
                            },
                        )
                        OnceToggle(once, c, light = true) {
                            once = !once
                            if (once) caption = ""
                            Toast.makeText(ctx, if (once) "Photo set to view once" else "View once off", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(c.green).clickable { onSend(caption, once) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.send, "Send", tint = Color.White) }
            }
            Text(
                "› $to", color = Color.White, fontSize = 14.sp,
                modifier = Modifier.padding(start = 16.dp, bottom = 10.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1F2C34)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
