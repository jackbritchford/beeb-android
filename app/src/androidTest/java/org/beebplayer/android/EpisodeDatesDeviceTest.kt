// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class EpisodeDatesDeviceTest {
    private val ins = InstrumentationRegistry.getInstrumentation()

    private fun waitFor(label: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 6000
        do {
            if (check()) return
            SystemClock.sleep(40)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Timed out waiting for $label")
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
    }

    @Test fun remoteChoiceSurvivesRecreationAndChangesEpisodeDetails() {
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val previous = prefs.getString("episodeDates", null)
        prefs.edit().remove("episodeDates").apply()
        try {
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun settingsLabel(label: String, focus: Boolean, expectFocused: Boolean = false) {
                    waitFor(label) {
                        var found = false
                        scenario.onActivity { activity ->
                            val row = views(activity.window.decorView).filterIsInstance<TextView>()
                                .firstOrNull { it.text == label && it.isShown && it.isLaidOut }
                            found = activity.hasWindowFocus() && row != null && (!focus || row.requestFocus()) &&
                                (!expectFocused || row.hasFocus())
                        }
                        found
                    }
                }
                settingsLabel("Episode dates: Release date", true)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor("date choices") {
                    ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Both dates")?.isNotEmpty() == true
                }
                repeat(2) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                settingsLabel("Episode dates: Both dates", focus = false, expectFocused = true)
                scenario.recreate()
                settingsLabel("Episode dates: Both dates", false)
                val episode = Programme("m0000001", "Archive fixture", duration = "30 min", date = "2024-07-19",
                    firstBroadcast = "1997-03-12", uhd = true, hdr = true)
                scenario.onActivity { activity ->
                    MainActivity::class.java.getDeclaredMethod("episode", Programme::class.java, Programme::class.java)
                        .apply { isAccessible = true }.invoke(activity, episode, null)
                }
                waitFor("both dates in episode details") {
                    ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("First broadcast")?.any {
                        val description = it.text.toString()
                        description.contains("30 min") && description.contains("Released 19 Jul 2024") &&
                            description.contains("First broadcast 12 Mar 1997")
                    } == true
                }
                scenario.onActivity { activity ->
                    val panel = MainActivity::class.java.getDeclaredField("episodePanel").apply { isAccessible = true }
                        .get(activity) as android.app.Dialog
                    val meta = views(panel.window!!.decorView).filterIsInstance<TextView>()
                        .single { it.text.contains("First broadcast") }
                    val layout = checkNotNull(meta.layout)
                    assertEquals(meta.text.length, layout.getLineEnd(layout.lineCount - 1))
                    assertEquals(0, layout.getEllipsisCount(layout.lineCount - 1))
                    assertTrue(meta.text.contains("4K HDR available"))
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                settingsLabel("Episode dates: Both dates", false)
            }
        } finally {
            prefs.edit().putString("episodeDates", previous).apply()
        }
    }
}
