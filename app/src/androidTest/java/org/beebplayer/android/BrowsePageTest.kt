// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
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
