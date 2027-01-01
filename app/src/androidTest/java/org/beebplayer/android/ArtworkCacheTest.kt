// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class ArtworkCacheTest {
    @Test fun cacheableImageSurvivesRestartOfflineAndNoStoreImageDoesNot() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, UUID.randomUUID().toString())
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val server = MockWebServer()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.start()
        val cached = server.url("/artwork.png").toString()
        val transient = server.url("/transient.png").toString()
        val withdrawn = server.url("/withdrawn.png").toString()
        val png = Buffer()
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.MAGENTA)
            compress(Bitmap.CompressFormat.PNG, 100, png.outputStream())
            recycle()
        }
        fun builder() = OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
        try {
            try {
                for (policy in listOf("max-age=0", "no-store", "max-age=0")) {
                    server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setHeader("Cache-Control", policy).setBody(png.clone()))
                }
                ArtworkCache(directory, builder()).use { cache ->
                    assertEquals(Color.MAGENTA, cache.bitmap(cached)?.getPixel(0, 0))
                    assertEquals(Color.MAGENTA, cache.bitmap(transient)?.getPixel(0, 0))
                    assertEquals(Color.MAGENTA, cache.bitmap(withdrawn)?.getPixel(0, 0))
                    for (code in listOf(503, 429)) {
                        server.enqueue(MockResponse().setResponseCode(code).setHeader("Retry-After", "30"))
                        assertEquals("HTTP $code should reuse the stored artwork", Color.MAGENTA, cache.bitmap(cached)?.getPixel(0, 0))
                    }
                    server.enqueue(MockResponse().setResponseCode(503))
                    assertNull(cache.bitmap(transient))
                    server.enqueue(MockResponse().setResponseCode(403))
                    assertNull(cache.bitmap(withdrawn))
                    assertEquals(7, server.requestCount)
                }
            } finally {
                server.shutdown()
            }
            ArtworkCache(directory, builder()).use { cold ->
                assertEquals(Color.MAGENTA, cold.bitmap(cached)?.getPixel(0, 0))
                assertNull(cold.bitmap(transient))
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
