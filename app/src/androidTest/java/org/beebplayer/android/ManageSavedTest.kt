// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ManageSavedTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) {
        (0 until v.childCount).flatMap { views(v.getChildAt(it)) }
    } else emptyList()

    private fun key(code: Int) {
        ins.sendKeyDownUpSync(code)
        ins.waitForIdleSync()
    }

    @Test fun backFromUnavailableShowRestoresSavedPosition() {
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val original = prefs.getString("saved", null)
        // Invalid IDs guarantee that the lookup fails before any BBC request.
        val items = List(30) { Programme("fixture-$it", "Show $it") }
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        try {
            prefs.edit().putString("saved", JSONArray(items.map { it.json() }).toString()).apply()
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { screen ->
                    views(screen.window.decorView).single { it.contentDescription == "Saved" }.performClick()
                }
                ins.waitForIdleSync()
                scenario.onActivity { screen ->
                    views(screen.window.decorView).single { it.contentDescription == "Show 24 " }.requestFocus()
                }
                ins.waitForIdleSync()
                var offset = 0
                scenario.onActivity {
                    offset = views(it.window.decorView).filterIsInstance<ScrollView>().single().scrollY
                    assertTrue(offset > 0)
                }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                scenario.onActivity {
                    assertTrue(views(it.window.decorView).filterIsInstance<TextView>().any { v -> v.text == "Show 24" })
                }
                key(KeyEvent.KEYCODE_BACK)
                scenario.onActivity {
                    assertEquals("Show 24 ", it.currentFocus?.contentDescription)
                    assertEquals(offset, views(it.window.decorView).filterIsInstance<ScrollView>().single().scrollY)
                }
            }
        } finally {
            prefs.edit().putString("saved", original).apply()
        }
    }

    @Test fun removeUnavailableShowLocallyAndKeepFocus() {
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val original = prefs.getString("saved", null)
        val items = listOf(Programme("fixture-one", "One"), Programme("fixture-two", "Two"))
        val store = LocalStore(context)
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        try {
            prefs.edit().putString("saved", JSONArray(items.map { it.json() }).toString()).apply()
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun focusRemove() {
                    scenario.onActivity { screen ->
                        val labels = views(screen.window.decorView).filterIsInstance<TextView>()
                        val remove = labels.singleOrNull { it.text.toString() == "Remove…" }
                        checkNotNull(remove) { "Expected Remove, found ${labels.map { it.text }}" }
                        remove.requestFocus()
                    }
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                fun awaitFocus(expected: String) {
                    val until = SystemClock.uptimeMillis() + 4000
                    var actual: String? = null
                    do {
                        scenario.onActivity { actual = if (it.hasWindowFocus()) it.currentFocus?.contentDescription?.toString()?.trim() else null }
                        if (actual == expected) return
                        Thread.sleep(80)
                    } while (SystemClock.uptimeMillis() < until)
                    assertEquals(expected, actual)
                }
                fun openConfirmation() {
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                    val deadline = SystemClock.uptimeMillis() + 4000
                    while (SystemClock.uptimeMillis() < deadline) {
                        val root = ins.uiAutomation.rootInActiveWindow
                        if (root?.findAccessibilityNodeInfosByViewId("android:id/button1")?.isNotEmpty() == true) return
                        Thread.sleep(80)
                    }
                    error("Removal confirmation did not appear")
                }
                fun removeSelected() {
                    openConfirmation()
                    key(KeyEvent.KEYCODE_DPAD_RIGHT)
                    key(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                scenario.onActivity { screen ->
                    views(screen.window.decorView).single { it.contentDescription == "Saved" }.performClick()
                }
                focusRemove()
                awaitFocus("One")
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                openConfirmation()
                key(KeyEvent.KEYCODE_BACK)
                awaitFocus("Two")
                assertEquals(items, store.saved())
                key(KeyEvent.KEYCODE_BACK)
                focusRemove()
                awaitFocus("One")
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                removeSelected()
                awaitFocus("One")
                assertEquals(listOf(items.first()), LocalStore(context).saved())
                store.removeSaved(items.last().id)
                assertEquals(listOf(items.first()), store.saved())
                focusRemove()
                awaitFocus("One")
                removeSelected()
                awaitFocus("Saved")
                assertTrue(store.saved().isEmpty())
            }
        } finally {
            prefs.edit().putString("saved", original).apply()
        }
    }
}
