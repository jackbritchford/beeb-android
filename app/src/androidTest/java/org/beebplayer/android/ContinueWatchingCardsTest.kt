// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ContinueWatchingCardsTest {
    @Test fun holdingOkRemovesOnlyTheSelectedProgrammeAndRetainsFocus() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val previous = prefs.getString("history", null)
        val store = LocalStore(context)
        val first = Programme("fixture-a", "First fixture")
        val second = Programme("fixture-b", "Second fixture")

        fun holdOk() {
            val start = SystemClock.uptimeMillis()
            val code = KeyEvent.KEYCODE_DPAD_CENTER
            ins.sendKeySync(KeyEvent(start, start, KeyEvent.ACTION_DOWN, code, 0))
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 150L)
            ins.sendKeySync(KeyEvent(start, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
        }
        fun dialogButton(text: String) {
            val end = SystemClock.uptimeMillis() + 5000
            do {
                val item = ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)
                    ?.firstOrNull { it.isClickable && it.text.toString().equals(text, ignoreCase = true) }
                if (item?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
                SystemClock.sleep(40)
            } while (SystemClock.uptimeMillis() < end)
            fail("Missing confirmation button $text")
        }
        try {
            prefs.edit().remove("history").apply()
            store.update(first, null, 20000, 60000)
            store.update(second, null, 20000, 60000)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    MainActivity::class.java.getDeclaredField("homeFeed").apply { isAccessible = true }
                        .set(activity, Home(emptyList(), emptyList()))
                    MainActivity::class.java.getDeclaredMethod("renderHome").apply { isAccessible = true }.invoke(activity)
                }
                fun awaitCard(title: String, select: Boolean = false) {
                    val end = SystemClock.uptimeMillis() + 5000
                    do {
                        var ready = false
                        scenario.onActivity { activity ->
                            val root = activity.window.decorView
                            val view = root.getFocusables(View.FOCUS_FORWARD).firstOrNull { it.contentDescription?.startsWith(title) == true }
                            ready = view != null && view.isLaidOut && view.hasWindowFocus() &&
                                (if (select) view.requestFocus() else view.hasFocus())
                        }
                        if (ready) return
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < end)
                    fail("Expected focus on $title")
                }
                awaitCard(second.title, select = true)
                scenario.onActivity { activity ->
                    val titles = ArrayList<View>()
                    activity.window.decorView.findViewsWithText(titles, "Hold OK to remove a programme", View.FIND_VIEWS_WITH_TEXT)
                    assertTrue(titles.any { it.isShown })
                }
                holdOk()
                dialogButton("Cancel")
                awaitCard(second.title)
                assertEquals(2, store.history().size)
                holdOk()
                dialogButton("Remove")
                awaitCard(first.title)
                assertEquals(listOf(first.id), store.history().map { it.episode.id })
                holdOk()
                dialogButton("Remove")
                awaitCard("Home")
                assertTrue(store.history().isEmpty())
            }
        } finally {
            prefs.edit().putString("history", previous).apply()
        }
    }

    @Test fun homeDistinguishesShowsWithTheSameEpisodeLabelAndShowsResumeProgress() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val before = prefs.getString("history", null)
        val store = LocalStore(context)
        val resumed = Programme("b1234567", "First fixture", "Episode 1")
        val finished = Programme("b7654321", "Second fixture", "Episode 1")
        fun children(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(children(view.getChildAt(i)))
        }
        try {
            store.update(resumed, null, 15000, 60000)
            store.update(finished, finished.copy(id = "m7654321", subtitle = "Episode 2"), 60000, 60000, true)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    MainActivity::class.java.getDeclaredField("homeFeed").apply { isAccessible = true }
                        .set(activity, Home(emptyList(), emptyList()))
                    MainActivity::class.java.getDeclaredMethod("renderHome").apply { isAccessible = true }.invoke(activity)
                    fun card(title: String) = children(activity.window.decorView).first {
                        it.isFocusable && it.contentDescription?.startsWith(title) == true
                    }
                    val first = card(resumed.title)
                    assertTrue(children(first).filterIsInstance<TextView>().any { it.text == resumed.title })
                    assertEquals(25, children(first).filterIsInstance<ProgressBar>().single().progress)
                    assertTrue(first.contentDescription.endsWith("25% watched"))
                    val next = card(finished.title)
                    assertTrue(children(next).filterIsInstance<TextView>().any { it.text == finished.title })
                    assertTrue(children(next).filterIsInstance<ProgressBar>().none())
                }
            }
        } finally {
            prefs.edit().putString("history", before).apply()
        }
    }
}
