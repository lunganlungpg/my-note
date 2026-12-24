package com.example.ai

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/** JPEG as base64, scaled down so the longer side is at most [maxDim]. */
fun Bitmap.toBase64Jpeg(maxDim: Int = 1280, quality: Int = 86): String {
    val scale = minOf(1f, maxDim.toFloat() / maxOf(width, height, 1))
    val sized = if (scale < 0.99f) {
        Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
    } else {
        this
    }
    val out = ByteArrayOutputStream()
    sized.compress(Bitmap.CompressFormat.JPEG, quality, out)
    if (sized !== this) sized.recycle()
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

/** Loads a photo at a sensible size and the right way up. Camera photos are often stored sideways and 12+ megapixels. */
fun ContentResolver.loadPhoto(uri: Uri, maxDim: Int = 1600): Bitmap? = runCatching {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
    val longest = maxOf(size.outWidth, size.outHeight)
    if (longest <= 0) return null
    var sample = 1
    while (longest / (sample * 2) >= maxDim) sample *= 2
    val decoded = openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null

    val turn = Matrix()
    val orientation = runCatching {
        openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
    }.getOrNull()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> turn.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> turn.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> turn.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> turn.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> turn.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { turn.postRotate(90f); turn.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { turn.postRotate(270f); turn.postScale(-1f, 1f) }
    }
    val scale = maxDim.toFloat() / maxOf(decoded.width, decoded.height)
    if (scale < 1f) turn.postScale(scale, scale)
    if (turn.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, turn, true).also {
        if (it !== decoded) decoded.recycle()
    }
}.getOrNull()
