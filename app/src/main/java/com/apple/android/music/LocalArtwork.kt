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

    private val misses = LruCache<String,Long>(256)

    fun cached(uri:String,thumbnailPx:Int):Bitmap? = synchronized(cache) {
        cache.get("$thumbnailPx:$uri") ?: if(thumbnailPx<360)cache.get("360:$uri") else null
    }

    fun load(context: Context, uri: String, thumbnailPx: Int = 360): Bitmap? {
        if (!uri.startsWith("content://")) return null
        val key = "$thumbnailPx:$uri"
        cached(uri,thumbnailPx)?.let { return it }
        if((misses.get(uri)?:0L)>android.os.SystemClock.elapsedRealtime())return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri))
            val bytes = retriever.embeddedPicture ?: run {
                misses.put(uri,android.os.SystemClock.elapsedRealtime()+120_000L)
                return null
            }
            if (bytes.size > 4 * 1024 * 1024) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth !in 1..32768 || options.outHeight !in 1..32768) return null
            var downscale = 1
            while (options.outWidth / downscale > thumbnailPx || options.outHeight / downscale > thumbnailPx)
                downscale *= 2
            options.inJustDecodeBounds = false
            options.inSampleSize = downscale
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also {
                synchronized(cache) { cache.put(key, it) }
            }
        } catch (_: Exception) { null }
        catch (_: OutOfMemoryError) { cache.evictAll(); null }
        finally { runCatching { retriever.release() } }
    }
}
