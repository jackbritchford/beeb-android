// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ArtworkCache(directory: File, builder: OkHttpClient.Builder = OkHttpClient.Builder()) : Closeable {
    private val cache = Cache(directory, 32L * 1024 * 1024)
    private val client = builder.cache(cache).connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    fun bitmap(url: String): Bitmap? {
        val request = Request.Builder().url(url).build()
        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) return response.bitmap()
                if (response.code != 429 && response.code !in 500..599) return null
            }
        } catch (_: IOException) {
            // Treat a network interruption like temporary image-service unavailability.
        }
        val saved = request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build()
        return client.newCall(saved).execute().use { response ->
            if (response.isSuccessful) response.bitmap() else null
        }
    }

    private fun Response.bitmap(): Bitmap? = body?.byteStream()?.use(BitmapFactory::decodeStream)

    override fun close() = cache.close()
}
