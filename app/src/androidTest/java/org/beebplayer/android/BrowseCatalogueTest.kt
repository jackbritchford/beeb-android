// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class BrowseCatalogueTest {
    @Test fun filmAndUhdFiltersCombineAcrossPagesWithRemoteNavigation() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        val films = (1..32).map { number ->
            Programme("film$number", "Film $number", uhd = number > 1, genres = setOf("films"))
        }
        val sport = Programme("sport", "Match", uhd = true, genres = setOf("sport"))
        androidx.test.core.app.ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun focus(label: String, select: Boolean = false) {
                val deadline = SystemClock.uptimeMillis() + 8000
                fun descendants(view: View): Sequence<View> = sequence {
                    yield(view)
                    if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
                }
                do {
                    var found = false
                    scenario.onActivity { activity ->
                        val view = descendants(activity.window.decorView).filterIsInstance<TextView>()
                            .firstOrNull { it.isShown && it.isLaidOut && it.text.toString() == label }
                        found = activity.hasWindowFocus() && view != null && (!select || view.requestFocus())
                    }
                    if (found) {
                        if (select) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                        return
                    }
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < deadline)
                fail("Missing catalogue item: $label")
            }
            scenario.onActivity { it.showProgrammeCatalogue(films + sport, false, false) }
            focus("Genre: All", true)
            val deadline = SystemClock.uptimeMillis() + 5000
            while (ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("All genres")?.isEmpty() != false) {
                if (SystemClock.uptimeMillis() >= deadline) fail("Genre picker did not open")
                SystemClock.sleep(40)
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            focus("Genre: Films")
            focus("32 programmes · Page 1 of 2")
            focus("4K only: Off", true)
            focus("31 programmes · Page 1 of 2")
            focus("Next ›", true)
            focus("31 programmes · Page 2 of 2")
            focus("Film 32")
        }
    }

    @Test fun sortAndFilterApplyAcrossPagesAndBackRestoresTheSelectedCard() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val titles = CatalogueIndex(context, BbcApi(context)).byTitle()
        val expected = titles.asReversed().filter { it.uhd }
        val activity = ins.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun descendants(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
        }
        fun views() = descendants(activity.window.decorView)
        fun waitFor(check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 8000
            do {
                var ready = false
                ins.runOnMainSync { ready = check() }
                if (ready) return
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            fail("Timed out waiting for the catalogue")
        }
        fun press(key: Int = KeyEvent.KEYCODE_DPAD_CENTER) {
            ins.sendKeyDownUpSync(key)
            ins.waitForIdleSync()
        }
        fun select(label: String) {
            ins.runOnMainSync {
                views().first { (it as? TextView)?.text == label || it.contentDescription == label }.requestFocus()
            }
            press()
        }
        fun firstCard(expectedShow: Programme): Boolean = views().firstOrNull {
            it.isFocusable && it.contentDescription?.endsWith(" ") == true
        }?.contentDescription == expectedShow.title + " " + expectedShow.subtitle
        try {
            select("Browse")
            select("All programmes   ›")
            waitFor { firstCard(titles.first()) && (activity.currentFocus as? TextView)?.text == "Title A–Z" }
            press()
            waitFor { firstCard(titles.last()) && (activity.currentFocus as? TextView)?.text == "Title Z–A" }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            press()
            waitFor { firstCard(expected.first()) }
            select("Next ›")
            waitFor { firstCard(expected[30]) }
            ins.runOnMainSync { assertEquals(expected[30].title + " " + expected[30].subtitle, activity.currentFocus?.contentDescription) }
            press()
            press(KeyEvent.KEYCODE_BACK)
            waitFor { firstCard(expected[30]) && activity.currentFocus?.contentDescription == expected[30].title + " " + expected[30].subtitle }
        } finally {
            ins.runOnMainSync { activity.finish() }
        }
    }
}
