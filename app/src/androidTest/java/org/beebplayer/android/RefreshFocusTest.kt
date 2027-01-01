// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class RefreshFocusTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val activityClass = MainActivity::class.java

    private fun withScreen(test: (MainActivity) -> Unit) {
        // Launch a local screen and suppress the independent launcher-row refresh.
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("live-home", 0)
        val updated = prefs.all["updated"] as? Long
        prefs.edit().putLong("updated", System.currentTimeMillis()).apply()
        try {
            val intent = Intent(context, activityClass).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val activity = ins.startActivitySync(intent) as MainActivity
            try {
                ins.waitForIdleSync()
                test(activity)
            } finally {
                ins.runOnMainSync { activity.finish() }
            }
        } finally {
            val edit = prefs.edit()
            if (updated == null) edit.remove("updated") else edit.putLong("updated", updated)
            edit.apply()
        }
    }

    private fun content(activity: MainActivity) =
        activityClass.getDeclaredField("content").apply { isAccessible = true }.get(activity) as ViewGroup

    @Test fun scheduleUpdatesPreserveFocusedViewAndLineupChangesFollowChannel() = withScreen { activity ->
        val show = activityClass.getDeclaredMethod("showChannels", List::class.java).apply { isAccessible = true }
        val one = Channel("one", "One", "News")
        val two = Channel("two", "Two", "Sport")
        val three = Channel("three", "Three")
        lateinit var original: View
        ins.runOnMainSync {
            show.invoke(activity, listOf(one, two, three))
            val row = content(activity).getChildAt(0) as ViewGroup
            row.getChildAt(0).requestFocus()
            original = row.getChildAt(1)
        }
        ins.waitForIdleSync()
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        ins.runOnMainSync {
            assertSame(original, activity.currentFocus)
            val later = two.copy(title = "Weather")
            show.invoke(activity, listOf(one, later, three))
            assertSame(original, activity.currentFocus)
            assertEquals("Weather Two", original.contentDescription)
            val caption = (original as ViewGroup).getChildAt(1) as android.widget.TextView
            assertEquals("Two\nWeather", caption.text.toString())
            show.invoke(activity, listOf(later, three, one))
            assertEquals("Weather Two", activity.currentFocus?.contentDescription)
            show.invoke(activity, listOf(three, one))
            assertEquals("Three Three", activity.currentFocus?.contentDescription)
        }
    }

    @Test fun periodicGuideUpdatesArriveInPlaceAndStopOnLeavingLive() = withScreen { activity ->
        val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val lateRequest = CountDownLatch(1)
        val now = java.time.Instant.now()
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            val body = if (path.endsWith("/broadcasts")) {
                val id = path.substringBeforeLast("/").substringAfterLast("/")
                val refresh = refreshing.get()
                if (refresh && id == "two") {
                    waiting.countDown()
                    try { release.await(8, TimeUnit.SECONDS) } catch (_: InterruptedException) { }
                }
                if (refresh && id == "three") lateRequest.countDown()
                val title = (if (refresh) "Updated " else "Original ") + id
                """{"broadcasts":{"elements":[{"scheduled_start":"${now.minusSeconds(90)}","scheduled_end":"${now.plusSeconds(600)}","episode":{"title":"$title"}}]}}"""
            } else {
                """{"channels":[{"id":"one","title":"One","has_schedule":true},{"id":"two","title":"Two","has_schedule":true},{"id":"three","title":"Three","has_schedule":true}]}"""
            }
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(body.toResponseBody()).build()
        }.build()
        fun tab(name: String): View {
            val tabs = activityClass.getDeclaredField("tabViews").apply { isAccessible = true }.get(activity) as Map<*, *>
            return tabs[name] as View
        }
        fun card(index: Int): View? = (content(activity).getChildAt(0) as? ViewGroup)?.getChildAt(index)
        fun waitForGuide(check: () -> Boolean) {
            val timeout = android.os.SystemClock.uptimeMillis() + 5000
            do {
                var ready = false
                ins.runOnMainSync { ready = check() }
                if (ready) return
                android.os.SystemClock.sleep(40)
            } while (android.os.SystemClock.uptimeMillis() < timeout)
            fail("Live did not publish available guide information")
        }
        try {
            ins.runOnMainSync {
                val api = activityClass.getDeclaredField("api").apply { isAccessible = true }.get(activity)
                BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
                tab("Live").performClick()
            }
            waitForGuide { card(2)?.contentDescription.toString().contains("Original three") }
            lateinit var chosen: View
            ins.runOnMainSync {
                chosen = checkNotNull(card(1))
                assertTrue(chosen.requestFocus())
                refreshing.set(true)
                val timer = activityClass.getDeclaredField("liveRefresh").apply { isAccessible = true }.get(activity) as Runnable
                timer.run()
            }
            assertTrue(waiting.await(5, TimeUnit.SECONDS))
            waitForGuide { card(0)?.contentDescription.toString().contains("Updated one") }
            ins.runOnMainSync {
                assertSame(chosen, activity.currentFocus)
                assertTrue(chosen.contentDescription.toString().contains("Original two"))
                tab("Saved").performClick()
            }
            release.countDown()
            assertFalse("Guide should stop querying channels after leaving Live", lateRequest.await(700, TimeUnit.MILLISECONDS))
        } finally {
            release.countDown()
        }
    }

    @Test fun lineupCanLaunchWhileAnotherChannelsScheduleIsPending() = withScreen { activity ->
        val first = Channel("one", "One")
        val second = Channel("two", "Two")
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name) return null
                starts.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        ins.addMonitor(monitor)
        try {
            ins.runOnMainSync {
                activity.showLiveLineup(listOf(first, second)) { channel ->
                    if (channel == second) {
                        waiting.countDown()
                        check(release.await(8, TimeUnit.SECONDS))
                    }
                    channel.copy(title = "Now on " + channel.name)
                }
            }
            assertTrue(waiting.await(5, TimeUnit.SECONDS))
            ins.waitForIdleSync()
            ins.runOnMainSync {
                val row = content(activity).getChildAt(0) as ViewGroup
                assertEquals("Now on One One", row.getChildAt(0).contentDescription)
                assertEquals("Two Two", row.getChildAt(1).contentDescription)
                assertTrue(row.getChildAt(1).requestFocus())
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(second.id, starts.poll(5, TimeUnit.SECONDS)?.getStringExtra("channel"))
        } finally {
            release.countDown()
            ins.removeMonitor(monitor)
        }
    }

    @Test fun backReturnsToTheChosenProgrammeInTheSameHomeRow() = withScreen { activity ->
        val programmes = (1..12).map { number -> Programme("b%07d".format(number), "Programme $number") }
        val feed = Home(emptyList(), listOf("First row" to programmes, "Second row" to programmes))
        fun rails() = (0 until content(activity).childCount).map { content(activity).getChildAt(it) }
            .filterIsInstance<android.widget.HorizontalScrollView>()
        fun lastRow() = rails().last().getChildAt(0) as ViewGroup
        ins.runOnMainSync {
            activityClass.getDeclaredField("homeFeed").apply { isAccessible = true }.set(activity, feed)
            activityClass.getDeclaredMethod("home").apply { isAccessible = true }.invoke(activity)
        }
        ins.waitForIdleSync()
        ins.runOnMainSync { assertTrue(lastRow().getChildAt(8).requestFocus()) }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        ins.waitForIdleSync()
        var offset = 0
        ins.runOnMainSync {
            assertSame(lastRow().getChildAt(9), activity.currentFocus)
            rails().last().scrollTo(rails().last().width * 2, 0)
            offset = rails().last().scrollX
            assertTrue(offset > 0)
        }
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        ins.waitForIdleSync()
        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        do {
            var restored = false
            ins.runOnMainSync {
                if (rails().isNotEmpty()) restored = activity.currentFocus === lastRow().getChildAt(9) &&
                    rails().last().scrollX == offset
            }
            if (restored) return@withScreen
            android.os.SystemClock.sleep(50)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        fail("Back lost the selected card or horizontal position in the second Home row")
    }

    @Test fun rotationChangesHeadlineWithoutReplacingHomeRows() = withScreen { activity ->
        ins.runOnMainSync {
            val features = listOf("First", "Second").map { Feature(Programme(it, it), "", it, "") }
            val home = Home(features, listOf("Popular" to features.map { it.show }))
            activityClass.getDeclaredField("homeFeed").apply { isAccessible = true }.set(activity, home)
            activityClass.getDeclaredMethod("renderHome").apply { isAccessible = true }.invoke(activity)
            val panel = content(activity).getChildAt(0)
            val row = content(activity).getChildAt(content(activity).childCount - 2)
            val rotate = activityClass.getDeclaredField("rotate").apply { isAccessible = true }.get(activity) as Runnable
            assertTrue(panel.contentDescription.startsWith("First"))
            rotate.run()
            assertTrue(panel.contentDescription.startsWith("Second"))
            assertSame(row, content(activity).getChildAt(content(activity).childCount - 2))
            panel.requestFocus()
            rotate.run()
            assertTrue(panel.contentDescription.startsWith("Second"))
        }
    }
}
