// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class WatchedEpisodesTest {
    @Test fun holdingOkChangesOnlyTheChosenMarkAndPreservesProgress() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val previous = prefs.getStringSet("watchedEpisodes", null)?.toSet()
        val history = prefs.getString("history", null)
        val earlier = prefs.getString("earlierEpisodePositions", null)
        val first = Programme("m0000001", "Fixture", "Episode one", showId = "b0000001")
        val second = first.copy(id = "m0000002", subtitle = "Episode two")
        val store = LocalStore(context)
        try {
            prefs.edit().remove("history").remove("earlierEpisodePositions")
                .putStringSet("watchedEpisodes", setOf(first.id)).apply()
            store.update(second, null, 23000, 120000)
            store.update(first, second, 16000, 120000)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { screen ->
                screen.onActivity { it.episodeGrid(listOf(first, second)) { fail("Long press opened playback") } }
                fun await(label: String, check: () -> Boolean) {
                    val end = SystemClock.uptimeMillis() + 5000
                    while (SystemClock.uptimeMillis() < end) {
                        if (check()) return
                        SystemClock.sleep(50)
                    }
                    fail("Timed out waiting for $label")
                }
                lateinit var card: View
                await("second episode") {
                    var ready = false
                    screen.onActivity { activity ->
                        card = activity.window.decorView.getFocusables(View.FOCUS_FORWARD)
                            .single { it.contentDescription?.startsWith("Fixture Episode two") == true }
                        ready = card.isLaidOut && activity.hasWindowFocus() && card.requestFocus()
                    }
                    ready
                }
                fun choose(label: String, expected: Set<String>) {
                    val start = SystemClock.uptimeMillis()
                    val ok = KeyEvent.KEYCODE_DPAD_CENTER
                    ins.sendKeySync(KeyEvent(start, start, KeyEvent.ACTION_DOWN, ok, 0))
                    SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 150L)
                    ins.sendKeySync(KeyEvent(start, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, ok, 0))
                    await(label) {
                        ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label)
                            ?.firstOrNull { it.isClickable && it.text.toString().equals(label, true) }
                            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    }
                    await("restored card focus and mark") {
                        var ready = false
                        screen.onActivity { activity ->
                            val state = androidx.core.view.ViewCompat.getStateDescription(card)
                            ready = activity.hasWindowFocus() && card.hasFocus() &&
                                (state?.contains("Watched") == true) == (second.id in expected)
                        }
                        ready
                    }
                    assertEquals(expected, LocalStore(context).watchedEpisodes())
                    assertEquals(16000L, store.resume(first))
                    assertEquals(23000L, store.resume(second))
                }
                choose("Cancel", setOf(first.id))
                choose("Mark as watched", setOf(first.id, second.id))
                choose("Mark as unwatched", setOf(first.id))
            }
        } finally {
            prefs.edit().putString("history", history).putString("earlierEpisodePositions", earlier)
                .putStringSet("watchedEpisodes", previous).apply()
        }
    }

    @Test fun watchedMarkPreservesExistingCardStateAcrossUpdates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val card = android.widget.LinearLayout(instrumentation.targetContext)
            val label = TextView(card.context).apply { text = "Watched" }
            card.addView(label)
            androidx.core.view.ViewCompat.setStateDescription(card, "4K HDR available")
            val mark = EpisodeWatchedMark(card, label)
            repeat(2) { mark.update(true) }
            assertEquals("4K HDR available, Watched", androidx.core.view.ViewCompat.getStateDescription(card))
            mark.update(false)
            assertEquals("4K HDR available", androidx.core.view.ViewCompat.getStateDescription(card))
            assertEquals(View.GONE, label.visibility)
        }
    }

    @Test fun legacyCompletionSurvivesNewEpisodeAndGridUpdatesOnResume() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val oldHistory = prefs.getString("history", null)
        val oldEarlier = prefs.getString("earlierEpisodePositions", null)
        val oldMarks = prefs.getStringSet("watchedEpisodes", null)?.toSet()
        val store = LocalStore(context)
        val first = Programme("m0000001", "Fixture", "Episode one", showId = "b0000001")
        val second = first.copy(id = "m0000002", subtitle = "Episode two")
        val history = Progress(first, second, 60000, 60000, true, 1)
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        try {
            prefs.edit().putString("history", JSONArray().put(history.json()).toString()).remove("watchedEpisodes").apply()
            store.update(second, null, 10000, 60000)
            assertEquals(setOf(first.id), LocalStore(context).watchedEpisodes())
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun assertMarks(expected: List<Int>) = scenario.onActivity { activity ->
                    val marks = views(activity.window.decorView).filterIsInstance<TextView>().filter { it.text == "Watched" }
                    assertEquals(expected, marks.map { it.visibility }.toList())
                }
                scenario.onActivity { it.episodeGrid(listOf(first, second)) {} }
                assertMarks(listOf(View.VISIBLE, View.GONE))
                scenario.moveToState(Lifecycle.State.CREATED)
                store.update(second, null, 60000, 60000, true)
                scenario.moveToState(Lifecycle.State.RESUMED)
                assertMarks(listOf(View.VISIBLE, View.VISIBLE))
            }
            store.update(second, null, 10000, 60000)
            store.clearWatchedEpisodes()
            assertTrue(LocalStore(context).watchedEpisodes().isEmpty())
            assertEquals(10000L, store.resume(second))
        } finally {
            prefs.edit().putString("history", oldHistory).putString("earlierEpisodePositions", oldEarlier)
                .putStringSet("watchedEpisodes", oldMarks).apply()
        }
    }
}
