package com.kishan.together

import android.content.SharedPreferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

internal val homeWidgetOrder = listOf("rooms", "offline", "setup", "partner", "myStatus", "shortcuts")
internal val partnerWidgetOrder = listOf("message", "tags", "photo", "name", "presence", "lastSeen", "paused")

/** A larger photo still fits within the viewport. The longest edge is the requested size. */
internal const val MIN_AVATAR_SIZE = 64f
internal const val MAX_AVATAR_SIZE = 420f
enum class ProfileShape(val label: String, val widthScale: Float, val heightScale: Float) {
    CIRCLE("Circle", 1f, 1f),
    SQUARE("Square", 1f, 1f),
    ROUNDED("Rounded square", 1f, 1f),
    PORTRAIT("Portrait", .74f, 1f),
    LANDSCAPE("Rectangle", 1f, .66f);
    fun outline(): Shape = when (this) {
        CIRCLE -> CircleShape
        SQUARE -> RoundedCornerShape(0.dp)
        ROUNDED -> RoundedCornerShape(20.dp)
        PORTRAIT, LANDSCAPE -> RoundedCornerShape(12.dp)
    }
}

internal fun restoreOrder(saved: String?, defaults: List<String>): List<String> =
    (saved.orEmpty().split(",").filter { it in defaults } + defaults).distinct()

/** Drop relative to the original row edges, so large cards do not block rearranging small rows. */
internal fun widgetDropTarget(
    order: List<String>, id: String, bounds: Map<String, Rect>, deltaY: Float, edgePx: Float,
): String {
    val original = bounds[id] ?: return id
    val index = order.indexOf(id)
    if (index < 0) return id
    return if (deltaY > 0f) {
        order.drop(index + 1).lastOrNull { target ->
            val r = bounds[target] ?: return@lastOrNull false
            original.bottom + deltaY > r.top + minOf(r.height / 2f, edgePx)
        } ?: id
    } else if (deltaY < 0f) {
        order.take(index).firstOrNull { target ->
            val r = bounds[target] ?: return@firstOrNull false
            original.top + deltaY < r.bottom - minOf(r.height / 2f, edgePx)
        } ?: id
    } else id
}

internal val actionOrder = listOf("chat", "preview", "talk", "profile", "active", "status", "setup", "history")

internal fun moveAction(order: List<String>, id: String, target: String): List<String> {
    if (id == target || id !in order || target !in order) return order
    return order.toMutableList().apply {
        val at = indexOf(target)
        remove(id)
        add(at, id)
    }
}

internal fun dropTarget(index: Int, columns: Int, count: Int, deltaX: Float, deltaY: Float): Int {
    require(columns > 0 && count > 0)
    val col = (index % columns + deltaX.roundToInt()).coerceIn(0, columns - 1)
    val row = (index / columns + deltaY.roundToInt()).coerceIn(0, (count - 1) / columns)
    return (row * columns + col).coerceIn(0, count - 1)
}

/** Stable local preferences for the home layout. Never shared with a partner. */
class HomeLayout(private val prefs: SharedPreferences) {
    var size by mutableFloatStateOf(prefs.getFloat("size", 132f).coerceIn(MIN_AVATAR_SIZE, MAX_AVATAR_SIZE))
        private set
    var x by mutableFloatStateOf(prefs.getFloat("x", .5f).coerceIn(0f, 1f))
        private set
    var y by mutableFloatStateOf(prefs.getFloat("y", .5f).coerceIn(0f, 1f))
        private set
    var order by mutableStateOf(restoreOrder(prefs.getString("order", null), actionOrder))
        private set
    var homeOrder by mutableStateOf(restoreOrder(prefs.getString("home_order", null), homeWidgetOrder))
        private set
    var partnerOrder by mutableStateOf(restoreOrder(prefs.getString("partner_order", null), partnerWidgetOrder))
        private set
    var shape by mutableStateOf(runCatching { ProfileShape.valueOf(prefs.getString("shape", null) ?: "CIRCLE") }.getOrDefault(ProfileShape.CIRCLE))
        private set
    fun resize(value: Float) { size = value.coerceIn(MIN_AVATAR_SIZE, MAX_AVATAR_SIZE); savePosition() }
    fun setProfileShape(value: ProfileShape) { shape = value; prefs.edit().putString("shape", value.name).apply() }
    fun moveHomeWidget(id: String, target: String) {
        homeOrder = moveAction(homeOrder, id, target)
        prefs.edit().putString("home_order", homeOrder.joinToString(",")).apply()
    }
    fun movePartnerWidget(id: String, target: String) {
        partnerOrder = moveAction(partnerOrder, id, target)
        prefs.edit().putString("partner_order", partnerOrder.joinToString(",")).apply()
    }
    fun move(dx: Float, dy: Float) {
        x = (x + dx).coerceIn(0f, 1f); y = (y + dy).coerceIn(0f, 1f)
    }
    fun savePosition() { prefs.edit().putFloat("size", size).putFloat("x", x).putFloat("y", y).apply() }
    fun moveShortcut(id: String, target: String) {
        if (id == target || id !in order || target !in order) return
        order = moveAction(order, id, target)
        prefs.edit().putString("order", order.joinToString(",")).apply()
    }
    fun reset() {
        size = 132f; x = .5f; y = .5f; order = actionOrder
        homeOrder = homeWidgetOrder; partnerOrder = partnerWidgetOrder; shape = ProfileShape.CIRCLE
        prefs.edit().clear().apply()
    }
}

@Composable
fun rememberHomeLayout(): HomeLayout {
    val ctx = LocalContext.current
    return remember(ctx) { HomeLayout(ctx.getSharedPreferences("home_layout", 0)) }
}

@Composable
fun MovableAvatar(photo: String?, ring: Color, layout: HomeLayout, editing: Boolean, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val shape = layout.shape
        val maxEdge = minOf(MAX_AVATAR_SIZE.dp, maxWidth / shape.widthScale)
        val edge = minOf(layout.size.dp, maxEdge)
        val photoWidth = edge * shape.widthScale
        val photoHeight = edge * shape.heightScale
        // Extra height leaves room for vertical placement even at the largest size.
        val areaHeight = maxOf(208.dp, photoHeight + 56.dp)
        BoxWithConstraints(Modifier.fillMaxWidth().height(areaHeight)
            .then(if (editing) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)) else Modifier)) {
            val dx = (maxWidth - photoWidth).coerceAtLeast(0.dp)
            val dy = (maxHeight - photoHeight).coerceAtLeast(0.dp)
            val density = LocalDensity.current
            val px = with(density) { dx.toPx().coerceAtLeast(1f) }
            val py = with(density) { dy.toPx().coerceAtLeast(1f) }
            Box(Modifier.offset { IntOffset((layout.x * px).roundToInt(), (layout.y * py).roundToInt()) }
                .size(photoWidth, photoHeight)
                .then(if (editing) Modifier.pointerInput(layout, px, py) {
                    detectDragGestures(onDragEnd = layout::savePosition, onDragCancel = layout::savePosition) { change, amount ->
                        change.consume(); layout.move(if (dx > 0.dp) amount.x / px else 0f, if (dy > 0.dp) amount.y / py else 0f)
                    }
                } else Modifier)) {
                ShapedProfilePhoto(photo, ring, photoWidth, photoHeight, shape.outline(), !editing, onClick)
            }
            if (editing) Text("Drag photo", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
        }
    }
}

@Composable
private fun ShapedProfilePhoto(
    photo: String?, ring: Color, width: Dp, height: Dp, shape: Shape, clickable: Boolean, onClick: () -> Unit,
) {
    val decoded by produceState<ImageBitmap?>(null, photo) {
        value = withContext(Dispatchers.IO) { photo?.takeIf { it.isNotBlank() }?.let(::decodePhoto) }
    }
    Box(Modifier.size(width, height), contentAlignment = Alignment.BottomEnd) {
        val img = decoded
        val body = Modifier.fillMaxSize().clip(shape).border(4.dp, ring, shape)
            .then(if (clickable) Modifier.clickable(onClick = onClick) else Modifier)
        if (img != null) Image(img, "Profile picture", contentScale = ContentScale.Crop, modifier = body.padding(7.dp).clip(shape))
        else Box(body.background(ring))
        if (img != null) Box(Modifier.padding(5.dp).size((minOf(width, height) / 7).coerceIn(24.dp, 42.dp))
            .border(3.dp, MaterialTheme.colorScheme.background, CircleShape)
            .padding(2.dp).clip(CircleShape).background(ring))
    }
}

@Composable
fun LayoutControls(layout: HomeLayout) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Profile photo", modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                TextButton(onClick = { layout.reset() }) { Text("Reset layout") }
            }
            Text("Size · ${layout.size.roundToInt()} dp", fontSize = 13.sp)
            Slider(value = layout.size, onValueChange = layout::resize, valueRange = MIN_AVATAR_SIZE..MAX_AVATAR_SIZE)
            Text("Photo shape", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ProfileShape.entries.forEach { shape ->
                    FilterChip(selected = layout.shape == shape, onClick = { layout.setProfileShape(shape) }, label = { Text(shape.label) })
                }
            }
            Text("Drag the photo to position it. Large sizes fit your screen.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Home widgets have their own drag zones; nested grids and photos use their own gestures. */
internal data class HomeWidget(
    val id: String,
    val title: String,
    val nestedDrag: Boolean = false,
    val content: @Composable () -> Unit,
)

@Composable
internal fun ReorderableWidgets(
    widgets: List<HomeWidget>, order: List<String>, editing: Boolean,
    move: (String, String) -> Unit, gap: Dp = 12.dp,
) {
    val sorted = order.mapNotNull { key -> widgets.firstOrNull { it.id == key } }
    val currentSorted by rememberUpdatedState(sorted.map { it.id })
    val latestMove by rememberUpdatedState(move)
    val bounds = remember { mutableMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var deltaY by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val edge = with(density) { 52.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        sorted.forEachIndexed { index, widget ->
            key(widget.id) {
                val active = dragging == widget.id
                val zone = if (!editing) Modifier else Modifier.pointerInput(widget.id, edge) {
                    detectDragGestures(
                        onDragStart = {
                            dragging = widget.id
                            deltaY = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDrag = { change, amount -> change.consume(); deltaY += amount.y },
                        onDragEnd = {
                            val target = widgetDropTarget(currentSorted, widget.id, bounds, deltaY, edge)
                            latestMove(widget.id, target)
                            dragging = null; deltaY = 0f
                        },
                        onDragCancel = { dragging = null; deltaY = 0f },
                    )
                }
                Box(Modifier.fillMaxWidth()
                    .onGloballyPositioned { coordinates ->
                        val pos = coordinates.positionInRoot()
                        bounds[widget.id] = Rect(pos.x, pos.y, pos.x + coordinates.size.width, pos.y + coordinates.size.height)
                    }.zIndex(if (active) 1f else 0f)) {
                    Column(
                        Modifier.fillMaxWidth().graphicsLayer { translationY = if (active) deltaY else 0f }
                            .then(if (editing) Modifier.border(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)) else Modifier)
                            .then(if (!widget.nestedDrag) zone else Modifier)
                            .then(if (editing) Modifier.padding(5.dp) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (editing) Row(
                            Modifier.fillMaxWidth().then(if (widget.nestedDrag) zone else Modifier)
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                                .padding(start = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("⋮⋮", color = MaterialTheme.colorScheme.primary, fontSize = 21.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 6.dp))
                            Text(widget.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            IconButton(enabled = index > 0, onClick = { latestMove(widget.id, currentSorted[index - 1]) },
                                modifier = Modifier.size(36.dp)) { Icon(Ic.up, "Move ${widget.title} up") }
                            IconButton(enabled = index < sorted.lastIndex, onClick = { latestMove(widget.id, currentSorted[index + 1]) },
                                modifier = Modifier.size(36.dp)) { Icon(Ic.down, "Move ${widget.title} down") }
                        }
                        widget.content()
                    }
                }
            }
        }
    }
}

data class HomeAction(val id: String, val label: String, val symbol: String, val photo: String? = null, val click: () -> Unit)

@Composable
fun ShortcutGrid(actions: List<HomeAction>, layout: HomeLayout, editing: Boolean) {
    val sorted = layout.order.mapNotNull { key -> actions.firstOrNull { it.id == key } }
    var dragging by remember { mutableStateOf<String?>(null) }
    var delta by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = if (maxWidth >= 420.dp) 4 else 3
        val gap = 8.dp
        val cellW = (maxWidth - gap * (cols - 1)) / cols
        val cellH = if (editing) 112.dp else 84.dp
        val strideX = with(density) { (cellW + gap).toPx() }
        val strideY = with(density) { (cellH + gap).toPx() }
        val rows = (sorted.size + cols - 1) / cols
        Box(Modifier.fillMaxWidth().height(cellH * rows + gap * (rows - 1).coerceAtLeast(0))) {
            sorted.forEachIndexed { i, action ->
                key(action.id) {
                    val isDragging = dragging == action.id
                    val latestSorted by rememberUpdatedState(sorted)
                    val latestIndex by rememberUpdatedState(i)
                    val gx = i % cols
                    val gy = i / cols
                    Surface(
                        color = if (isDragging) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = if (isDragging) 8.dp else 0.dp,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.offset {
                            IntOffset((gx * strideX + if (isDragging) delta.x else 0f).roundToInt(),
                                (gy * strideY + if (isDragging) delta.y else 0f).roundToInt())
                        }.width(cellW).height(cellH).zIndex(if (isDragging) 1f else 0f)
                            .pointerInput(action.id, cols, strideX, strideY, editing) {
                                fun start() { dragging = action.id; delta = Offset.Zero }
                                fun cancel() { dragging = null; delta = Offset.Zero }
                                fun drop() {
                                    val target = dropTarget(latestIndex, cols, latestSorted.size, delta.x / strideX, delta.y / strideY)
                                    layout.moveShortcut(action.id, latestSorted[target].id)
                                    cancel()
                                }
                                if (editing) detectDragGestures(
                                    onDragStart = { start() }, onDragCancel = { cancel() }, onDragEnd = { drop() },
                                ) { change, amount -> change.consume(); delta += amount }
                                else detectDragGesturesAfterLongPress(
                                    onDragStart = { start() }, onDragCancel = { cancel() }, onDragEnd = { drop() },
                                ) { change, amount -> change.consume(); delta += amount }
                            }.clip(RoundedCornerShape(16.dp)).clickable(enabled = !editing, onClick = action.click)
                    ) {
                        Column(Modifier.fillMaxSize().padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            val decoded by produceState<ImageBitmap?>(null, action.photo) {
                                value = withContext(Dispatchers.IO) { action.photo?.takeIf { it.isNotBlank() }?.let { decodePhoto(it) } }
                            }
                            val avatar = decoded
                            if (avatar != null) Image(avatar, "Your profile photo", modifier = Modifier.size(30.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                            else Text(action.symbol, fontSize = 23.sp, color = MaterialTheme.colorScheme.primary)
                            Text(action.label, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, fontWeight = FontWeight.Medium)
                            if (editing) Row {
                                IconButton(enabled = i > 0, onClick = { layout.moveShortcut(action.id, sorted[i-1].id) }, modifier = Modifier.size(36.dp)) { Icon(Ic.left, "Move earlier") }
                                IconButton(enabled = i < sorted.lastIndex, onClick = { layout.moveShortcut(action.id, sorted[i+1].id) }, modifier = Modifier.size(36.dp)) { Icon(Ic.left, "Move later", modifier = Modifier.rotate(180f)) }
                            }
                        }
                    }
                }
            }
        }
    }
}
