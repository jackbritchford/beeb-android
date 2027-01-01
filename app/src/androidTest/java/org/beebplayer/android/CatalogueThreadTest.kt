// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.StrictMode
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.Executor

@SdkSuppress(minSdkVersion = 28)
class CatalogueThreadTest {
    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    @Test fun opening4kKeepsCatalogueReadsOffTheUiThread() = checkScreen(search = false)
    @Test fun openingSearchKeepsCatalogueReadsOffTheUiThread() = checkScreen(search = true)

    @Test fun switchingScreensReceivesTheExistingRefreshResult() = checkRefreshHandoff(failRefresh = false)
    @Test fun switchingScreensShowsTheSavedCatalogueIfRefreshFails() = checkRefreshHandoff(failRefresh = true)

    private fun checkRefreshHandoff(failRefresh: Boolean) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = AtomicInteger()
        val oldUpdates = AtomicInteger()
        val newUpdates = AtomicInteger()
        val fetch = {
            requests.incrementAndGet()
            started.countDown()
            check(release.await(8, TimeUnit.SECONDS))
            if (failRefresh) throw java.io.IOException("Fixture offline")
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            lateinit var old: TextView
            lateinit var current: TextView
            try {
                scenario.onActivity { activity ->
                    old = TextView(activity)
                    activity.setContentView(old)
                    activity.refreshCatalogue(old, true, fetch) { oldUpdates.incrementAndGet() }
                }
                assertTrue(started.await(5, TimeUnit.SECONDS))
                scenario.onActivity { activity ->
                    current = TextView(activity)
                    activity.setContentView(current)
                    activity.refreshCatalogue(current, false, fetch) { newUpdates.incrementAndGet() }
                    assertFalse(old.isAttachedToWindow)
                    assertEquals("Updating programme catalogue…", current.text.toString())
                }
                release.countDown()
                val deadline = SystemClock.uptimeMillis() + 5000
                var message = ""
                do {
                    scenario.onActivity { message = current.text.toString() }
                    if (message != "Updating programme catalogue…") break
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < deadline)
                val expected = if (failRefresh) "Using the saved catalogue. Refresh is unavailable right now." else "Catalogue updated"
                assertEquals(expected, message)
                assertEquals(1, requests.get())
                assertEquals(0, oldUpdates.get())
                assertEquals(if (failRefresh) 0 else 1, newUpdates.get())
            } finally {
                release.countDown()
            }
        }
    }

    private fun checkScreen(search: Boolean) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        val reads = ConcurrentLinkedQueue<String>()
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            lateinit var previous: StrictMode.ThreadPolicy
            try {
                scenario.onActivity { activity ->
                    previous = StrictMode.getThreadPolicy()
                    StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(previous).detectDiskReads()
                        .penaltyListener(Executor { it.run() }) { violation ->
                            violation.stackTrace.firstOrNull { it.className == CatalogueIndex::class.java.name }
                                ?.let { reads.add(it.toString()) }
                        }.build())
                    val root = activity.window.decorView
                    if (search) {
                        views(root).single { it.contentDescription == "Search" }.performClick()
                        views(root).filterIsInstance<EditText>().single().setText("Vigil")
                    } else {
                        views(root).single { it.contentDescription == "Browse" }.performClick()
                        views(root).filterIsInstance<TextView>().single { it.text == "4K UHD   ›" }.performClick()
                    }
                }
                var loaded = false
                val deadline = SystemClock.uptimeMillis() + 8000
                do {
                    scenario.onActivity { activity ->
                        val labels = views(activity.window.decorView).filterIsInstance<TextView>().filterNot { it is EditText }
                        loaded = if (search) labels.any { it.text == "Vigil" }
                            else labels.any { it.text.toString().matches(Regex("[1-9][0-9]* programmes")) }
                    }
                    if (!loaded) SystemClock.sleep(40)
                } while (!loaded && SystemClock.uptimeMillis() < deadline)
                assertTrue("Expected matching catalogue results", loaded)
                ins.waitForIdleSync()
                assertTrue("Catalogue read on UI thread: ${reads.distinct()}", reads.isEmpty())
            } finally {
                scenario.onActivity { StrictMode.setThreadPolicy(previous) }
            }
        }
    }
}
