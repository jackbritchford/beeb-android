// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.fail
import org.junit.Test

class SearchReturnTest {
    @Test fun backRestoresAResultFromTheSecondBatch() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val target = CatalogueIndex(context, BbcApi(context)).search("planet")[13]
        val activity = ins.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun waitFor(condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 8000
            do {
                var ready = false
                ins.runOnMainSync { ready = condition() }
                if (ready) return
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < deadline)
            fail("Search result navigation timed out")
        }
        fun press(key: Int = KeyEvent.KEYCODE_DPAD_CENTER) {
            ins.sendKeyDownUpSync(key)
            ins.waitForIdleSync()
        }
        val root = activity.window.decorView
        try {
            ins.runOnMainSync { views(root).first { it.contentDescription == "Search" }.requestFocus() }
            press()
            ins.runOnMainSync { views(root).filterIsInstance<EditText>().single().setText("planet") }
            waitFor { views(root).filterIsInstance<TextView>().firstOrNull { it.text == "More results  ›" }?.requestFocus() == true }
            press()
            ins.runOnMainSync { root.findViewWithTag<View>(target.id).requestFocus() }
            press()
            waitFor { views(root).filterIsInstance<EditText>().none() }
            press(KeyEvent.KEYCODE_BACK)
            waitFor { activity.currentFocus?.tag == target.id && views(root).filterIsInstance<EditText>().singleOrNull()?.text.toString() == "planet" }
        } finally {
            ins.runOnMainSync { activity.finish() }
        }
    }
}
