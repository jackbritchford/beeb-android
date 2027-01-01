// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class TvAccessibilityStateTest {
    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    @Test fun movingFocusDoesNotSelectATabUntilItOpens() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun MainActivity.tab(name: String) = views(window.decorView).single { it.contentDescription == name }
            scenario.onActivity { activity ->
                assertTrue(activity.tab("Saved").requestFocus())
                assertTrue(activity.tab("Settings").createAccessibilityNodeInfo().isSelected)
                assertFalse(activity.tab("Saved").createAccessibilityNodeInfo().isSelected)
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            ins.waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue(activity.tab("Saved").createAccessibilityNodeInfo().isSelected)
                assertFalse(activity.tab("Settings").createAccessibilityNodeInfo().isSelected)
                val title = views(activity.window.decorView).filterIsInstance<TextView>().single { it.text == "Saved programmes" }
                assertTrue(androidx.core.view.ViewCompat.isAccessibilityHeading(title))
            }
        }
    }

    @Test fun accessibilityClickChangesOnlyTheRewindSwitchAndRemoteCanToggleItBack() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val store = LocalStore(context)
        val previous = store.autoCaptions()
        val title = "Captions on 10-second rewind"
        val systemSettings = "Android caption appearance settings"
        fun MainActivity.labels() = views(window.decorView).filterIsInstance<TextView>()
        try {
            store.autoCaptions(true)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val control = activity.labels().single { it.text.startsWith(title) }
                    val neighbour = activity.labels().single { it.text == systemSettings }
                    assertTrue(neighbour.requestFocus())
                    assertTrue(control.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                    assertFalse(store.autoCaptions())
                    assertEquals(systemSettings, neighbour.text.toString())
                    val state = control.createAccessibilityNodeInfo()
                    assertTrue(state.isCheckable)
                    assertFalse(state.isChecked)
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val control = activity.labels().single { it.text == title }
                    assertFalse(control.createAccessibilityNodeInfo().isChecked)
                    assertTrue(control.requestFocus())
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
                scenario.onActivity { activity ->
                    val control = activity.labels().single { it.text == title }
                    assertTrue(store.autoCaptions())
                    assertTrue(control.hasFocus())
                    assertTrue(control.createAccessibilityNodeInfo().isChecked)
                }
            }
        } finally {
            store.autoCaptions(previous)
        }
    }
}
