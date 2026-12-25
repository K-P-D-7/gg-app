package com.kishan.together

import android.content.SharedPreferences
import androidx.compose.foundation.Image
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
    var size by mutableFloatStateOf(prefs.getFloat("size", 132f).coerceIn(64f, 180f))
        private set
    var x by mutableFloatStateOf(prefs.getFloat("x", .5f).coerceIn(0f, 1f))
        private set
    var y by mutableFloatStateOf(prefs.getFloat("y", .5f).coerceIn(0f, 1f))
        private set
    var order by mutableStateOf(
        (prefs.getString("order", "").orEmpty().split(",").filter { it in actionOrder } + actionOrder).distinct()
    )
        private set
    fun resize(value: Float) { size = value.coerceIn(64f, 180f); savePosition() }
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
    BoxWithConstraints(Modifier.fillMaxWidth().height(208.dp)
        .then(if (editing) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)) else Modifier)) {
        val diameter = minOf(layout.size.dp, maxWidth, maxHeight)
        val dx = maxWidth - diameter
        val dy = maxHeight - diameter
        val density = LocalDensity.current
        val px = with(density) { dx.toPx().coerceAtLeast(1f) }
        val py = with(density) { dy.toPx().coerceAtLeast(1f) }
        Box(Modifier.offset { IntOffset((layout.x * px).roundToInt(), (layout.y * py).roundToInt()) }
            .size(diameter)
            .then(if (editing) Modifier.pointerInput(layout, px, py) {
                detectDragGestures(onDragEnd = layout::savePosition, onDragCancel = layout::savePosition) { change, amount ->
                    change.consume(); layout.move(amount.x / px, amount.y / py)
                }
            } else Modifier)) {
            Avatar(photo, ring, diameter) { if (!editing) onClick() }
        }
        if (editing) Text("Drag photo", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

@Composable
fun LayoutControls(layout: HomeLayout) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Profile picture size", modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                TextButton(onClick = { layout.reset() }) { Text("Reset") }
            }
            Slider(value = layout.size, onValueChange = layout::resize, valueRange = 64f..180f)
            Text("Drag the picture to position it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            .pointerInput(action.id, cols, strideX, strideY) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragging = action.id; delta = Offset.Zero },
                                    onDragCancel = { dragging = null; delta = Offset.Zero },
                                    onDragEnd = {
                                        val target = dropTarget(latestIndex, cols, latestSorted.size, delta.x / strideX, delta.y / strideY)
                                        layout.moveShortcut(action.id, latestSorted[target].id)
                                        dragging = null; delta = Offset.Zero
                                    }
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
