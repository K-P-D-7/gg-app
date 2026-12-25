package com.kishan.together

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File

const val MAX_VOICE_MS = 2 * 60_000

/** Shrinks a picked photo to at most 1600 px on its long side, as JPEG. */
fun compressPhoto(ctx: Context, uri: Uri): ByteArray? = runCatching {
    val max = 1600
    val bmp = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = maxOf(info.size.width, info.size.height)
            if (long > max) d.setTargetSize(info.size.width * max / long, info.size.height * max / long)
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > max * 2) sample *= 2
        ctx.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
        }.let { b ->
            val long = maxOf(b.width, b.height)
            if (long > max) Bitmap.createScaledBitmap(b, (b.width * max / long).coerceAtLeast(1), (b.height * max / long).coerceAtLeast(1), true) else b
        }
    }
    ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
}.getOrNull()

/** Records a voice note (AAC in .m4a, small enough to send quickly). */
class Recorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private val out = File(ctx.cacheDir, "voice.m4a")
    private var startedAt = 0L

    fun start(onMax: () -> Unit): Boolean = runCatching {
        out.delete()
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setAudioEncodingBitRate(32_000)
        r.setAudioSamplingRate(22_050)
        r.setMaxDuration(MAX_VOICE_MS)
        r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onMax() }
        r.setOutputFile(out.absolutePath)
        r.prepare()
        r.start()
        rec = r
        startedAt = System.currentTimeMillis()
    }.isSuccess

    /** Stops and returns (bytes, duration ms), or null if nothing usable was recorded. */
    fun stop(): Pair<ByteArray, Long>? {
        val r = rec ?: return null
        rec = null
        val dur = System.currentTimeMillis() - startedAt
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        if (!ok || dur < 700 || !out.exists()) { out.delete(); return null }
        return runCatching { out.readBytes() to dur.coerceAtMost(MAX_VOICE_MS.toLong()) }.getOrNull().also { out.delete() }
    }

    /** Loudness since the last call (0..32767), used to draw the voice note's waveform. */
    fun amp() = runCatching { rec?.maxAmplitude ?: 0 }.getOrDefault(0)

    fun cancel() {
        rec?.let { runCatching { it.stop() }; it.release() }
        rec = null
        out.delete()
    }
}

/** Plays one voice note at a time; it can be paused, sped up and moved to any point. */
object Player {
    private var mp: MediaPlayer? = null
    var playingId: String? = null
        private set
    private var paused = false
    var speed = 1f
        private set

    fun isPlaying(id: String) = playingId == id && !paused

    /** Starts (or resumes) [id] from [from] ms. */
    fun play(id: String, f: File, from: Int, onDone: () -> Unit): Boolean {
        val cur = mp
        if (playingId == id && cur != null) {
            paused = false
            runCatching { if (from > 0) cur.seekTo(from); cur.start() }
            applySpeed()
            return true
        }
        stop()
        return runCatching {
            mp = MediaPlayer().apply {
                setDataSource(f.absolutePath)
                setOnCompletionListener { stop(); onDone() }
                prepare()
                if (from > 0) seekTo(from)
                start()
            }
            playingId = id
            paused = false
            applySpeed()
        }.isSuccess
    }

    fun pause() {
        runCatching { mp?.pause() }
        paused = true
    }

    fun seek(id: String, ms: Int) {
        if (playingId == id) runCatching { mp?.seekTo(ms) }
    }

    /** 1x → 1.5x → 2x → 1x. */
    fun nextSpeed() {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        applySpeed()
    }

    // Changing speed on a paused player would start it, so only apply while playing.
    private fun applySpeed() {
        val p = mp ?: return
        if (!paused) runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) }
    }

    fun position(id: String) = if (playingId == id) runCatching { mp?.currentPosition ?: 0 }.getOrDefault(0) else 0

    fun stop() {
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null
        playingId = null
        paused = false
    }
}
