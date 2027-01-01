// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFallbackTest {
    private fun View.labels(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }

    @Test fun freshHomeSurvivesUnwritableCacheAndOfflineKeepsLastUsableFeed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "home-test").toFile()
        val cache = File(root, "cache")
        val api = BbcApi(object : ContextWrapper(context) {
            override fun getCacheDir() = cache
        })
        var title = "Today"
        var offline = false
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (offline) throw IOException("Fixture offline")
            val state = """{"bundles":[{"id":"editorial","entities":[{"episode":{"id":"m0000001","title":{"default":"$title"}}}]}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("Fixture").body("window.__IPLAYER_REDUX_STATE__ = $state;".toResponseBody()).build()
        }.build()
        BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
        try {
            cache.writeText("A regular file prevents this fixture from caching recommendations")
            assertEquals("Today", api.home().features.single().headline)
            check(cache.delete() && cache.mkdir())
            title = "Tomorrow"
            assertEquals("Tomorrow", api.home().features.single().headline)
            offline = true
            assertEquals("Tomorrow", api.home().features.single().headline)
            File(cache, "home-v1.json").writeText("Interrupted old cache")
            val failure = runCatching { api.home() }.exceptionOrNull()
            assertEquals("Fixture offline", failure?.message)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun feedFailureStillShowsLocalEpisodeAndRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val original = prefs.getString("history", null)
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        try {
            LocalStore(context).update(Programme("fixture1", "Fixture", "Episode 1"), null, 10000, 60000)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                val load = MainActivity::class.java.getDeclaredMethod("loadHome", Function0::class.java)
                load.isAccessible = true
                val fail: () -> Home = { throw IOException("Fixture offline") }
                scenario.onActivity { load.invoke(it, fail) }
                val deadline = SystemClock.uptimeMillis() + 4000
                var labels = emptyList<String>()
                do {
                    scenario.onActivity { labels = it.window.decorView.labels() }
                    if ("Refresh Home" in labels) break
                    Thread.sleep(50)
                } while (SystemClock.uptimeMillis() < deadline)
                assertTrue(labels.containsAll(listOf("Continue Watching", "Home recommendations are unavailable.", "Refresh Home")))
                assertTrue(labels.any { "Episode 1" in it })
            }
        } finally {
            prefs.edit().putString("history", original).apply()
        }
    }
}
