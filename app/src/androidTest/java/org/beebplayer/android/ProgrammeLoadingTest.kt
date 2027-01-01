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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ProgrammeLoadingTest {
    @Test fun programmeFailuresKeepTheirCauseAndOnlyMissingSeriesUseEpisodeLookup() {
        val api = BbcApi(InstrumentationRegistry.getInstrumentation().targetContext)
        val show = Programme("b0000001", "Fixture")
        val paths = mutableListOf<String>()
        var status = 404
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            paths.add(path)
            val programme = path.contains("/programmes/")
            if (programme && status == 0) throw IOException("Fixture offline")
            val body = if (programme) "{}" else
                """{"episodes":[{"id":"b0000001","title":"Standalone","versions":[{"id":"m0000001"}]}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (programme) status else 200).message("Fixture").body(body.toResponseBody()).build()
        }.build()
        BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
        assertEquals("Standalone", api.episodes(show).single().title)
        assertEquals(listOf("/ibl/v1/programmes/b0000001/episodes", "/ibl/v1/episodes/b0000001"), paths)
        for (failure in listOf(429, 503, 403, 0)) {
            status = failure
            paths.clear()
            val error = runCatching { api.episodes(show) }.exceptionOrNull()
            val expected = if (status == 0) "Fixture offline" else "HTTP $status"
            assertTrue("Expected $expected, got $error after $paths", error?.message?.contains(expected) == true)
            assertEquals(listOf("/ibl/v1/programmes/b0000001/episodes"), paths)
        }
    }

    @Test fun bookmarkIsUsableBeforeLookupCompletesAndSurvivesRetry() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val previous = prefs.getString("saved", null)
        val gate = CountDownLatch(1)
        val calls = AtomicInteger()
        val show = Programme("b0000001", "Offline fixture", summary = "Known synopsis")
        val episode = Programme("m0000001", show.title, "Episode one", showId = show.id)
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        try {
            prefs.edit().remove("saved").apply()
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun awaitView(predicate: (View) -> Boolean, focus: Boolean = false) {
                    val deadline = SystemClock.uptimeMillis() + 5000
                    do {
                        var found = false
                        scenario.onActivity { activity ->
                            val view = views(activity.window.decorView).firstOrNull(predicate)
                            found = view != null && view.isShown && view.isLaidOut && (!focus || view.requestFocus())
                        }
                        if (found) return
                        SystemClock.sleep(50)
                    } while (SystemClock.uptimeMillis() < deadline)
                    fail("Programme details did not become available")
                }
                scenario.onActivity { activity ->
                    activity.openShow(show) {
                        if (calls.incrementAndGet() == 1) {
                            check(gate.await(10, TimeUnit.SECONDS))
                            throw IOException("Fixture offline")
                        }
                        listOf(episode)
                    }
                    val all = views(activity.window.decorView)
                    assertTrue(all.filterIsInstance<TextView>().any { it.text == show.summary })
                }
                awaitView({ it.contentDescription == "Save programme" }, focus = true)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertTrue("OK on bookmark should save the programme; focused view: ${activity.currentFocus?.contentDescription}", LocalStore(context).isSaved(show))
                }
                gate.countDown()
                awaitView({ it is TextView && it.text == "Retry" }, focus = true)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                awaitView({ it.contentDescription == "Offline fixture Episode one" })
                awaitView({ it.contentDescription == "Remove saved programme" })
                assertEquals(2, calls.get())
            }
        } finally {
            gate.countDown()
            prefs.edit().putString("saved", previous).apply()
        }
    }
}
