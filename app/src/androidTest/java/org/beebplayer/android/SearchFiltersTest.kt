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
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFiltersTest {
    private val ins = InstrumentationRegistry.getInstrumentation()

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) {
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) }
    } else emptyList()

    private fun await(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            ins.runOnMainSync { ready = condition() }
            if (ready) return
            Thread.sleep(80)
        }
        error("Timed out waiting for $description")
    }

    @Test fun remoteSortAndFilterSearchResults() {
        val context = ins.targetContext
        val activity = ins.startActivitySync(Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun labels() = views(activity.window.decorView).filterIsInstance<TextView>()
        fun titles() = labels().filterNot { it is EditText }.map { it.text.toString() }
            .filter { it.startsWith("Programme ") }
        fun key(code: Int) = ins.sendKeyDownUpSync(code)
        try {
            ins.runOnMainSync {
                val catalogue = MainActivity::class.java.getDeclaredMethod("getCatalogue")
                    .apply { isAccessible = true }.invoke(activity)
                val items = (10..29).map { Programme("$it", "Programme $it", uhd = it == 28) }
                CatalogueIndex::class.java.getDeclaredField("items").apply { isAccessible = true }.set(catalogue, items)
                CatalogueIndex::class.java.getDeclaredField("updated").apply { isAccessible = true }
                    .setLong(catalogue, System.currentTimeMillis())
                views(activity.window.decorView).single { it.contentDescription == "Search" }.requestFocus()
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            await("one press from Search to the text field") { activity.currentFocus is EditText }
            ins.runOnMainSync {
                labels().filterIsInstance<EditText>().single().setText("P")
            }
            await("first nine of twenty results") { titles() == (10..18).map { "Programme $it" } }
            key(KeyEvent.KEYCODE_DPAD_UP)
            await("sort control above the input") { (activity.currentFocus as? TextView)?.text == "Sort: Best match" }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("sort choices") { !activity.hasWindowFocus() }
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("reverse title order") { titles() == (29 downTo 21).map { "Programme $it" } }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("remote focus on filter") { (activity.currentFocus as? TextView)?.text == "4K only: Off" }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("one UHD result") { titles() == listOf("Programme 28") }
            ins.runOnMainSync { labels().filterIsInstance<EditText>().single().setText("Programme 12") }
            await("empty filtered state") {
                titles().isEmpty() && labels().any { it.text.startsWith("No 4K results") }
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            await("matching SD result after toggling off") {
                titles() == listOf("Programme 12") && labels().any { it.text.startsWith("1 result for") }
            }
            ins.runOnMainSync {
                assertEquals("Programme 12", labels().filterIsInstance<EditText>().single().text.toString())
            }
        } finally {
            ins.runOnMainSync { activity.finish() }
        }
    }
}
