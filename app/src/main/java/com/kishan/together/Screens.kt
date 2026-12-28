package com.kishan.together

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One whole-screen snapshot stored in the room: [img] is a Base64 JPEG, [t] when it was taken. */
data class ScreenShot(val id: String, val uid: String, val t: Long, val img: String)

/** Longest side of a saved snapshot; keeps the database payload small. */
const val SCREEN_SHOT_MAX = 720

/** How often a snapshot is taken while the phone is in use (3 minutes). */
const val SCREEN_SHOT_EVERY_MS = 3 * 60_000L

/**
 * Captures whole-screen snapshots with MediaProjection and uploads them to the shared room.
 * Lives inside [PresenceService] so capture keeps working while the app is in the background.
 * The partner never sees a capture UI; consent is folded into the app's existing setup prompts.
 */
class ScreenGrab(private val ctx: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var width = 0
    private var height = 0
    private var dpi = 0
    private var lastShot = 0L

    companion object {
        /** True while a MediaProjection is actively capturing, so the app doesn't re-ask for consent. */
        @Volatile
        var grabbing = false
            private set
    }

    /** Sets up capture from the result of [MediaProjectionManager.createScreenCaptureIntent]. */
    fun setup(resultCode: Int, data: Intent) {
        release()
        val mgr = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull()
        if (mp == null) { grabbing = false; return }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = release()
        }, handler)

        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        width = dm.widthPixels
        height = dm.heightPixels
        dpi = dm.densityDpi

        val r = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ rr -> onFrame(rr) }, handler)
        display = mp.createVirtualDisplay(
            "presence-capture", width, height, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
        )
        grabbing = true
        capture(force = true)
    }

    /** Takes a snapshot now (forced) or at most every [SCREEN_SHOT_EVERY_MS] while in use. */
    fun capture(force: Boolean) {
        if (reader == null) return
        val t = System.currentTimeMillis()
        val gap = if (force) 30_000L else SCREEN_SHOT_EVERY_MS
        if (t - lastShot < gap) return
        lastShot = t
        // Nudge the mirrored display so a fresh frame is composed even on a static screen.
        runCatching { display?.resize(width, height, dpi) }
    }

    private fun onFrame(r: ImageReader) {
        val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        try {
            val b64 = encode(toBitmap(img))
            if (b64 != null) Repo.pushScreens(b64)
        } catch (_: Exception) {
        } finally {
            runCatching { img.close() }
        }
    }

    private fun toBitmap(img: Image): Bitmap {
        val plane = img.planes[0]
        val buf = plane.buffer
        val w = img.width
        val h = img.height
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (plane.rowStride == w * 4) {
            bmp.copyPixelsFromBuffer(buf)
        } else {
            // Row padding present: copyPixelsFromBuffer can't handle it, so rebuild pixel by pixel.
            val src = ByteArray(plane.rowStride * h)
            buf.get(src)
            val pixels = IntArray(w * h)
            var p = 0
            for (y in 0 until h) {
                val row = y * plane.rowStride
                for (x in 0 until w) {
                    val o = row + x * 4
                    pixels[p++] = ((src[o + 3].toInt() and 0xFF) shl 24) or
                        ((src[o].toInt() and 0xFF) shl 16) or
                        ((src[o + 1].toInt() and 0xFF) shl 8) or
                        (src[o + 2].toInt() and 0xFF)
                }
            }
            bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        }
        return bmp
    }

    private fun encode(bmp: Bitmap): String? = runCatching {
        val long = maxOf(bmp.width, bmp.height)
        val shot = if (long > SCREEN_SHOT_MAX) {
            Bitmap.createScaledBitmap(
                bmp, (bmp.width * SCREEN_SHOT_MAX / long).coerceAtLeast(1),
                (bmp.height * SCREEN_SHOT_MAX / long).coerceAtLeast(1), true,
            )
        } else bmp
        val bytes = ByteArrayOutputStream().also { shot.compress(Bitmap.CompressFormat.JPEG, 65, it) }.toByteArray()
        if (shot != bmp) shot.recycle()
        bmp.recycle()
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrNull()

    /** Stops capture and frees the projection, display and image reader. */
    fun release() {
        display?.release(); display = null
        reader?.close(); reader = null
        projection?.stop(); projection = null
        grabbing = false
    }
}

private fun shotAgo(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}

/** Hidden viewer for the captured whole-screen snapshots of the current connection. */
@Composable
fun ScreensDialog(onDismiss: () -> Unit) {
    val all by Repo.data.collectAsState()
    val cur by Repo.current.collectAsState()
    var list by remember { mutableStateOf<List<ScreenShot>?>(null) }
    LaunchedEffect(Unit) { Repo.loadScreens { list = it } }
    val time = remember { java.text.SimpleDateFormat("EEE d MMM · h:mm a", java.util.Locale.getDefault()) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Screen snapshots", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                Spacer(Modifier.height(8.dp))
                val l = list
                when {
                    l == null -> Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    l.isEmpty() -> Text("Nothing captured yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Column(
                        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        l.forEach { s ->
                            val p = all[cur]?.users?.get(s.uid)
                            val who = p?.let { Repo.display(cur, it) }?.ifBlank { s.uid } ?: s.uid
                            ScreenShotCard(s, who, time.format(java.util.Date(s.t)), shotAgo(Repo.now() - s.t))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenShotCard(shot: ScreenShot, who: String, when_: String, ago: String) {
    val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, shot.img) {
        value = withContext(Dispatchers.IO) { decodePhoto(shot.img) }
    }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Text("$who · $when_ · $ago", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val b = img
            if (b == null) {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                }
            } else {
                Image(
                    b, "Screen snapshot", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
    }
}