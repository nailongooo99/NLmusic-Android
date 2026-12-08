package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache

/** SAF album artwork is read from the user's granted URI, without broad storage permissions. */
internal object LocalArtwork {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun load(context: Context, uri: String, thumbnailPx: Int = 360): Bitmap? {
        if (!uri.startsWith("content://")) return null
        val key = "$thumbnailPx:$uri"
        synchronized(cache) { (cache.get(key) ?: if (thumbnailPx < 360) cache.get("360:$uri") else null)?.let { return it } }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri))
            val bytes = retriever.embeddedPicture ?: return null
            if (bytes.size > 4 * 1024 * 1024) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) return null
            var downscale = 1
            while (options.outWidth / downscale > thumbnailPx || options.outHeight / downscale > thumbnailPx)
                downscale *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = downscale
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also {
                synchronized(cache) { cache.put(key, it) }
            }
        } catch (_: Exception) { null }
        finally { runCatching { retriever.release() } }
    }
}
