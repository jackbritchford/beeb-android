// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class RecentSearchesTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val context = ins.targetContext

    private fun isolatedHistory(test: (LocalStore) -> Unit) {
        val prefs = context.getSharedPreferences("BeebLocal", Context.MODE_PRIVATE)
        val previous = prefs.getString("recentSearches", null)
        val store = LocalStore(context)
        try {
            store.clearSearches(keepHistoryEnabled = false)
            test(store)
        } finally {
            prefs.edit().putString("recentSearches", previous).apply()
        }
    }

    @Test fun historyIsOptionalBoundedAndDeduplicated() = isolatedHistory { store ->
        store.rememberSearch("private")
        assertFalse(store.remembersSearches())
        store.clearSearches(keepHistoryEnabled = true)
        repeat(10) { store.rememberSearch("Search $it") }
        store.rememberSearch("  SEARCH 5 ")
        store.rememberSearch(" ")
        assertEquals(listOf("SEARCH 5", "Search 9", "Search 8", "Search 7", "Search 6", "Search 4",
            "Search 3", "Search 2"), LocalStore(context).recentSearches())
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
    } else emptyList()

    private fun await(description: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < deadline) {
            if (check()) return
            SystemClock.sleep(60)
        }
        fail("Timed out waiting for $description")
    }

    private fun activate(text: String) {
        await(text) {
            val root = ins.uiAutomation.rootInActiveWindow ?: return@await false
            root.findAccessibilityNodeInfosByText(text).firstOrNull {
                it.text.toString().equals(text, ignoreCase = true) && it.isClickable
            }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }
    }

    @Test fun remoteRecallsSubmittedQueryAfterRestartAndCanClearIt() = isolatedHistory { store ->
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        fun openSearch(screen: ActivityScenario<MainActivity>) {
            screen.onActivity { activity ->
                views(activity.window.decorView).single { it.contentDescription == "Search" }.performClick()
            }
        }
        fun recent(screen: ActivityScenario<MainActivity>) {
            await("Recent control") {
                var ready = false
                screen.onActivity { activity ->
                    val recent = views(activity.window.decorView).single { it.contentDescription == "Recent searches" }
                    ready = activity.hasWindowFocus() && recent.isLaidOut && recent.requestFocus()
                }
                ready
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        ActivityScenario.launch<MainActivity>(intent).use { screen ->
            openSearch(screen)
            recent(screen)
            activate("Turn on")
            await("opt-in") { store.remembersSearches() }
            screen.onActivity { activity ->
                val field = views(activity.window.decorView).filterIsInstance<EditText>().single()
                field.setText("Planet")
                field.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
                field.setText("unfinished")
            }
            assertEquals(listOf("Planet"), store.recentSearches())
        }
        ActivityScenario.launch<MainActivity>(intent).use { screen ->
            openSearch(screen)
            recent(screen)
            await("history list") {
                ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Planet")?.isNotEmpty() == true
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("recalled search and first result") {
                var ready = false
                screen.onActivity { activity ->
                    val field = views(activity.window.decorView).filterIsInstance<EditText>().single()
                    ready = field.text.toString() == "Planet" &&
                        activity.currentFocus?.contentDescription.toString().contains("Planet", ignoreCase = true)
                }
                ready
            }
            recent(screen)
            activate("Clear all")
            activate("Cancel")
            assertEquals(listOf("Planet"), store.recentSearches())
            recent(screen)
            activate("Clear all")
            activate("Clear")
            await("empty history") { store.recentSearches().isEmpty() }
            assertTrue(store.remembersSearches())
            recent(screen)
            activate("Turn off")
            activate("Turn off")
            await("opt-out") { !store.remembersSearches() }
        }
    }
}
