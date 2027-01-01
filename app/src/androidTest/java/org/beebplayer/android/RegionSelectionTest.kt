// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class RegionSelectionTest {
    @Test fun remoteSelectsYorkshireAtTheEndOfTheRegionListAndRetainsIt() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val store = LocalStore(context)
        val previous = store.bbcOneRegion()
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun press(key: Int) {
            ins.sendKeyDownUpSync(key)
            ins.waitForIdleSync()
        }
        try {
            store.bbcOneRegion(BbcOneRegion.DEFAULT)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<TextView>().single { it.text == "BBC One region · BBC default" }.requestFocus()
                }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                repeat(BbcOneRegion.YORKSHIRE.ordinal) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(BbcOneRegion.YORKSHIRE, LocalStore(context).bbcOneRegion())
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "BBC One region · Yorkshire" })
                }
            }
        } finally {
            store.bbcOneRegion(previous)
        }
    }
}
