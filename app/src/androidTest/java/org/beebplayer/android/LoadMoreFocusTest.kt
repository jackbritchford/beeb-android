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
        }
    }

    @Test fun searchMovesFocusToTenthResult() = checkFocus(true)
    @Test fun uhdMovesFocusToThirtyFirstProgramme() = checkFocus(false)
}
