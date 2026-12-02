package com.kheyr.sms.contacts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri

internal object ContactPhotoThumbnail {
    private const val MAX_TARGET_PIXELS = 384

    fun decode(context: Context, uri: Uri, targetPx: Int): Bitmap? {
        val resolver = context.contentResolver
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, targetPx)
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: java.io.IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    // Both dimensions must fit, including a panoramic or portrait photo with a tiny short edge.
    // Long arithmetic keeps rounding safe even when the bounds came from a malformed image header.
    fun sampleSize(width: Int, height: Int, targetPx: Int): Int {
        val longest = maxOf(width, height).toLong()
        val maxEdge = targetPx.coerceIn(1, MAX_TARGET_PIXELS).toLong() * 2
        var sample = 1
        while (longest > maxEdge * sample) sample *= 2
        return sample
    }
}
