// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.fail
import org.junit.Test

class LoadMoreFocusTest {
    private fun checkFocus(search: Boolean) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val catalogue = CatalogueIndex(context, BbcApi(context))
        val target = if (search) catalogue.search("planet")[9] else catalogue.allUhd()[30]
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun views(view: View): Sequence<View> = sequence {
                yield(view)
                if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
            }
            fun waitFor(label: String, predicate: (MainActivity) -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 8000
                do {
                    var ready = false
                    scenario.onActivity { ready = predicate(it) }
                    if (ready) return
                    SystemClock.sleep(50)
                } while (SystemClock.uptimeMillis() < deadline)
                fail("Timed out waiting for $label")
            }
            fun select(label: String) {
                waitFor(label) { activity ->
                    views(activity.window.decorView).firstOrNull { it.contentDescription == label || (it as? TextView)?.text == label }
                        ?.requestFocus() == true
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
            }
            if (search) {
                select("Search")
                scenario.onActivity { views(it.window.decorView).filterIsInstance<EditText>().single().setText("planet") }
                select("More results  ›")
            } else {
                select("Browse")
                select("4K UHD   ›")
                select("Show more programmes  ›")
            }
            waitFor("focus on first newly loaded programme") {
                it.currentFocus?.contentDescription?.toString() == target.title + " " + target.subtitle
            }
            if (!search) {
                val expanded = catalogue.allUhd()
                val next = expanded[31]
                val last = expanded[59]
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                waitFor("second added programme") { it.currentFocus?.contentDescription == next.title + " " + next.subtitle }
                var scrollY = 0
                scenario.onActivity { activity ->
                    val body = MainActivity::class.java.getDeclaredField("body").apply { isAccessible = true }
                        .get(activity) as View
                    scrollY = (body.parent as android.widget.ScrollView).scrollY
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor("selected programme details") { activity ->
                    views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == next.title } &&
                        views(activity.window.decorView).none { (it as? TextView)?.text == "Show more programmes  ›" }
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                waitFor("expanded 4K list, selected card and scroll offset after Back") { activity ->
                    val body = MainActivity::class.java.getDeclaredField("body").apply { isAccessible = true }
                        .get(activity) as View
                    activity.currentFocus?.contentDescription == next.title + " " + next.subtitle &&
                        (body.parent as android.widget.ScrollView).scrollY == scrollY &&
                        views(activity.window.decorView).any { it.contentDescription == last.title + " " + last.subtitle }
                }
            }
        }
    }

    @Test fun searchMovesFocusToTenthResult() = checkFocus(true)
    @Test fun uhdMovesFocusToThirtyFirstProgramme() = checkFocus(false)
}
