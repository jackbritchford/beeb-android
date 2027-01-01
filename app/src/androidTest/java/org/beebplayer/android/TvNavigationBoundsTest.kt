// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class TvNavigationBoundsTest {
    @Test fun everyTabCanBeReachedAndReadWithinTheTvSafeArea() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            val names = listOf("Home", "Browse", "Search", "Live", "Saved", "Settings")
            scenario.onActivity { activity ->
                val tabs = MainActivity::class.java.getDeclaredField("tabViews").apply { isAccessible = true }.get(activity) as Map<*, *>
                assertTrue((tabs["Home"] as View).requestFocus())
            }
            fun verify(name: String) {
                val until = SystemClock.uptimeMillis() + 4000
                var info = ""
                do {
                    var visible = false
                    scenario.onActivity { activity ->
                        val host = activity.findViewById<ViewGroup>(android.R.id.content)
                        val frame = Rect().also { host.getGlobalVisibleRect(it) }
                        val target = activity.currentFocus
                        val rect = Rect()
                        if (target?.contentDescription == name && target.getGlobalVisibleRect(rect)) {
                            val insetsX = frame.width() / 20
                            val insetsY = frame.height() / 20
                            frame.inset(insetsX, insetsY)
                            // Focus animation may scale a tab slightly beyond its logical bounds.
                            val allowance = (2 * activity.resources.displayMetrics.density).toInt()
                            frame.inset(-allowance, -allowance)
                            val label = (target as ViewGroup).getChildAt(0) as android.widget.TextView
                            val textLayout = label.layout
                            val fits = textLayout != null && textLayout.lineCount == 1 && textLayout.getEllipsisCount(0) == 0 &&
                                textLayout.getLineWidth(0) <= label.width + 1
                            visible = fits && frame.contains(rect) && rect.width() >= target.width - 1 && rect.height() >= target.height - 1
                        }
                        info = "focus=${target?.contentDescription} visible=$rect safe=$frame"
                    }
                    if (visible) return
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < until)
                fail("Tab $name was clipped or unreachable. $info")
            }
            verify(names.first())
            for (name in names.drop(1)) {
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                verify(name)
            }
            for (name in names.dropLast(1).asReversed()) {
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
                verify(name)
            }
        }
    }
}
