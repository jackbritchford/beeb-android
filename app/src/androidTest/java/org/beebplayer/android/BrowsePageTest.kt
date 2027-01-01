// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class BrowsePageTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val screen = MainActivity::class.java
    private val reset = screen.getDeclaredMethod("reset", String::class.java).apply { isAccessible = true }
    private val show = screen.getDeclaredMethod("showPage", String::class.java, Boolean::class.javaPrimitiveType,
        Page::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType).apply { isAccessible = true }

    private fun View.descendants(): List<View> = if (this is ViewGroup) {
        (0 until childCount).flatMap { getChildAt(it).descendants() } + this
    } else listOf(this)

    private fun MainActivity.views() = window.decorView.descendants()

    private fun MainActivity.letterRail(): HorizontalScrollView {
        val letter = views().filterIsInstance<TextView>().single { it.isFocusable && it.text == "Z" }
        return generateSequence(letter.parent) { it.parent }.filterIsInstance<HorizontalScrollView>().first()
    }

    @Test fun backRestoresLetterAndCategoryWithoutRefetchingTheDirectory() {
        val reads = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val result = when (path) {
                "/ibl/v1/categories" -> {
                    reads.incrementAndGet()
                    """{"categories":[{"kind":"genre","id":"science","title":"Science"}]}"""
                }
                "/ibl/v1/atoz/z/programmes", "/ibl/v1/categories/science/programmes" -> {
                    val key = if (path.contains("/atoz/")) "atoz_programmes" else "category_programmes"
                    """{"$key":{"elements":[],"count":0,"per_page":30,"page":1}}"""
                }
                else -> "{}"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(result.toResponseBody()).build()
        }.build()
        val intent = Intent(ins.targetContext, screen).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            scenario.onActivity {
                val api = screen.getDeclaredField("api").apply { isAccessible = true }.get(it)
                BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
                val tabs = screen.getDeclaredField("tabViews").apply { isAccessible = true }.get(it) as Map<*, *>
                (tabs["Browse"] as View).performClick()
            }
            fun awaitView(description: String, done: (MainActivity) -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 6000
                do {
                    var ready = false
                    scenario.onActivity { ready = done(it) }
                    if (ready) return
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < deadline)
                fail(description)
            }
            for (title in listOf("Z", "Science")) {
                awaitView("Browse did not load") { activity ->
                    val tiles = activity.views().filterIsInstance<TextView>()
                    tiles.any { it.text == "Science" && it.isLaidOut } &&
                        tiles.single { it.text == title }.requestFocus()
                }
                var oldOffset = 0
                awaitView("The letter rail did not scroll to Z") {
                    oldOffset = it.letterRail().scrollX
                    title != "Z" || oldOffset > 0
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                awaitView("Selected page failed to load") { activity ->
                    activity.views().filterIsInstance<TextView>().any { it.text.contains("No programmes") }
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                awaitView("Back lost the selected Browse choice $title") { activity ->
                    (activity.currentFocus as? TextView)?.text == title &&
                        activity.letterRail().scrollX == oldOffset
                }
            }
            assertEquals(1, reads.get())
        }
    }

    @Test fun remoteReturnsToSameCardAndScrollPositionOnDeepPage() {
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("live-home", 0)
        val previous = prefs.all["updated"] as? Long
        prefs.edit().putLong("updated", System.currentTimeMillis()).apply()
        // Invalid fixture IDs stop episode lookup locally before any HTTP request.
        val items = List(30) { Programme("fixture-$it", "Programme $it") }
        val intent = Intent(context, screen).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        try {
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity {
                    reset.invoke(it, "D")
                    show.invoke(it, "d", false, Page(items, 3, 9), 0, 0)
                }
                ins.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertEquals("Programme 0 ", activity.currentFocus?.contentDescription)
                    val buttons = activity.views().filterIsInstance<Button>().map { it.text.toString() }
                    assertEquals(listOf("‹ Previous", "Next ›", "‹ Previous", "Next ›"), buttons)
                    activity.views().single { it.contentDescription == "Programme 24 " }.requestFocus()
                }
                ins.waitForIdleSync()
                var offset = 0
                scenario.onActivity {
                    offset = it.views().filterIsInstance<ScrollView>().single().scrollY
                    assertTrue(offset > 0)
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
                scenario.onActivity {
                    assertTrue(it.views().filterIsInstance<TextView>().any { v -> v.text == "Programme 24" })
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                ins.waitForIdleSync()
                scenario.onActivity {
                    assertEquals("Programme 24 ", it.currentFocus?.contentDescription)
                    assertEquals(offset, it.views().filterIsInstance<ScrollView>().single().scrollY)
                    reset.invoke(it, "D")
                    show.invoke(it, "d", false, Page(emptyList(), 2, 2), 0, 0)
                }
                ins.waitForIdleSync()
                scenario.onActivity {
                    assertEquals("‹ Previous", (it.currentFocus as Button).text.toString())
                    assertEquals(1, it.views().filterIsInstance<Button>().size)
                }
            }
        } finally {
            val edit = prefs.edit()
            if (previous == null) edit.remove("updated") else edit.putLong("updated", previous)
            edit.apply()
        }
    }
}
