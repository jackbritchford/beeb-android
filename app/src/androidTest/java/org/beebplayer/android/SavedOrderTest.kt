// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class SavedOrderTest {
    @Test fun selectingTitleOrderPersistsAndKeepsBookmarkInsertionOrder() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val original = prefs.getString("saved", null)
        val previousSort = prefs.getBoolean("savedByTitle", false)
        val a = Programme("b0000001", "Écho")
        val z = Programme("b0000002", "Zulu")
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun press(key: Int) {
            ins.sendKeyDownUpSync(key)
            ins.waitForIdleSync()
        }
        try {
            prefs.edit().remove("saved").remove("savedByTitle").apply()
            LocalStore(context).apply { toggle(a); toggle(z) }
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    views(activity.window.decorView).first { it.contentDescription == "Saved" }.requestFocus()
                }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                fun assertTitles(first: Programme, second: Programme) = scenario.onActivity { activity ->
                    val descriptions = views(activity.window.decorView).map { it.contentDescription?.toString() }
                        .filter { it == "Écho " || it == "Zulu " }.toList()
                    assertEquals(listOf(first.title + " ", second.title + " "), descriptions)
                }
                assertTitles(z, a)
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<Button>().single { it.text == "Sort: Recently saved" }.requestFocus()
                }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                press(KeyEvent.KEYCODE_DPAD_DOWN)
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                assertTitles(a, z)
                assertTrue(LocalStore(context).savedByTitle())
                assertEquals(listOf(z, a), LocalStore(context).saved())
                assertEquals(listOf(a, z), LocalStore(context).savedForDisplay())
            }
        } finally {
            prefs.edit().putString("saved", original).putBoolean("savedByTitle", previousSort).apply()
        }
    }
}
