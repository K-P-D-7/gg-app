package com.kishan.together

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream

private const val SIZE = 640

/** Store a bounded JPEG, preserving its aspect ratio for larger rectangular profile pictures. */
fun encodePhoto(ctx: Context, uri: Uri): String? = runCatching {
    val src = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = (maxOf(info.size.width, info.size.height) / SIZE).coerceAtLeast(1)
            if (s > 1) d.setTargetSampleSize(s)
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIZE) sample *= 2
        ctx.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
        }
    }
    val scale = (SIZE.toFloat() / maxOf(src.width, src.height)).coerceAtMost(1f)
    val out = Bitmap.createScaledBitmap(src, (src.width * scale).toInt().coerceAtLeast(1),
        (src.height * scale).toInt().coerceAtLeast(1), true)
    val bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
    Base64.encodeToString(bytes, Base64.NO_WRAP)
}.getOrNull()

fun decodePhoto(b64: String): ImageBitmap? = runCatching {
    val b = Base64.decode(b64, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(b, 0, b.size).asImageBitmap()
}.getOrNull()
