// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ArtworkCache(directory: File, builder: OkHttpClient.Builder = OkHttpClient.Builder()) : Closeable {
    private val cache = Cache(directory, 32L * 1024 * 1024)
    private val client = builder.cache(cache).connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    fun bitmap(url: String): Bitmap? {
        val request = Request.Builder().url(url).build()
        return try {
            fetch(request)
        } catch (_: IOException) {
            fetch(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build())
        }
    }

    private fun fetch(request: Request): Bitmap? = client.newCall(request).execute().use { response ->
        if (response.isSuccessful) response.body?.byteStream()?.use(BitmapFactory::decodeStream) else null
    }

    override fun close() = cache.close()
}
