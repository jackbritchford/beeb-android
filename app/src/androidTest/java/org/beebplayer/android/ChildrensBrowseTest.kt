// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildrensBrowseTest {
    @Test fun remoteOpensBothChildrensCollectionsAndReturnsToBrowse() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java)
            .setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun select() {
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                ins.waitForIdleSync()
            }
            scenario.onActivity { activity ->
                views(activity.window.decorView).first { it.contentDescription == "Browse" }.requestFocus()
            }
            select()
            for (collection in listOf("CBeebies", "CBBC")) {
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<TextView>().single { it.text == collection }.requestFocus()
                }
                select()
                scenario.onActivity { activity ->
                    val labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
                    assertTrue(collection in labels && "Children’s programmes" !in labels)
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                ins.waitForIdleSync()
                scenario.onActivity { activity ->
                    assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "Children’s programmes" })
                }
            }
        }
    }
}
