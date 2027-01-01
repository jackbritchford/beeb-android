// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class NationsBrowseTest {
    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    @Test fun nationsShareTheGenreDirectoryAndPageByNationId() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val body = when (url.encodedPath) {
                "/ibl/v1/categories" -> {
                    reads.incrementAndGet()
                    """{"categories":[{"kind":"genre","id":"drama","title":"Drama"},{"kind":"national","id":"northern-ireland","title":"Northern Ireland"},{"kind":"national","id":"scotland","title":"Scotland"},{"kind":"national","id":"wales","title":"Wales"},{"kind":"other","id":"unused","title":"Unused"}]}"""
                }
                "/ibl/v1/categories/northern-ireland/programmes" -> {
                    val page = url.queryParameter("page")?.toInt() ?: 0
                    """{"category_programmes":{"count":31,"per_page":30,"page":$page,"elements":[{"id":"b0000001","title":"National programme $page"}]}}"""
                }
                else -> "{}"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                .message("Fixture").body(body.toResponseBody()).build()
        }.build()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                val api = MainActivity::class.java.getDeclaredField("api").apply { isAccessible = true }.get(activity)
                BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
                views(activity.window.decorView).single { it.contentDescription == "Browse" }.performClick()
            }
            fun awaitLabels(check: (List<TextView>) -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 6000
                do {
                    var ready = false
                    scenario.onActivity { activity ->
                        ready = check(views(activity.window.decorView).filterIsInstance<TextView>()
                            .filter { it.isShown && it.isLaidOut }.toList())
                    }
                    if (ready) return
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < deadline)
                fail("National collections did not reach the expected page")
            }
            awaitLabels { labels ->
                val titles = labels.map { it.text.toString() }
                titles.containsAll(listOf("Drama", "Nations", "Northern Ireland", "Scotland", "Wales")) &&
                    "Unused" !in titles && labels.single { it.text == "Northern Ireland" }.requestFocus()
            }
            assertEquals(1, reads.get())
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitLabels { labels -> labels.any { it.text == "Northern Ireland" } &&
                labels.any { it.text == "National programme 1" } && labels.first { it.text == "Next ›" }.requestFocus() }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitLabels { labels -> labels.any { it.text == "Northern Ireland" } && labels.any { it.text == "National programme 2" } }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitLabels { labels -> labels.any { it.text == "Nations" } }
        }
    }
}
