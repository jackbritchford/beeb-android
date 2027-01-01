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

class CategoryOrderTest {
    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
    }

    @Test fun channelPickerOpensPagedProgrammesAndRestoresRemoteFocus() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        val reads = java.util.concurrent.atomic.AtomicInteger()
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun awaitScreen(predicate: (MainActivity) -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 5000
                do {
                    var ready = false
                    scenario.onActivity { ready = it.hasWindowFocus() && predicate(it) }
                    if (ready) return
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < deadline)
                fail("Channel browser did not reach the expected focus or page")
            }
            fun MainActivity.labels() = views(window.decorView).filterIsInstance<TextView>()
                .filter { it.isShown && it.isLaidOut }
            fun MainActivity.focusLabel() = (currentFocus as? TextView)?.text?.toString()
            scenario.onActivity { activity ->
                activity.browseChannels({
                    reads.incrementAndGet()
                    listOf(Channel("one", "BBC One"), Channel("s4c", "S4C"))
                }) { id, number -> Page(listOf(Programme("fixture", "$id programme $number")), number, 2) }
            }
            awaitScreen { it.focusLabel() == "BBC One" }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            awaitScreen { it.focusLabel() == "S4C" }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitScreen { activity ->
                val labels = activity.labels().toList()
                labels.any { it.text == "s4c programme 1" } && labels.none { it.text.startsWith("Order:") } &&
                    labels.firstOrNull { it.text == "Next ›" }?.requestFocus() == true
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            awaitScreen { activity -> activity.labels().any { it.text == "s4c programme 2" } }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitScreen { it.focusLabel() == "S4C" }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            awaitScreen { activity -> activity.labels().any { it.text == "Discover" } }
            assertEquals(1, reads.get())
        }
    }

    @Test fun switchingOrderStartsAtPageOneAndPagingKeepsTheSelection() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            fun awaitLabel(label: String, select: Boolean = false) {
                val deadline = SystemClock.uptimeMillis() + 5000
                do {
                    var found = false
                    scenario.onActivity { activity ->
                        val view = views(activity.window.decorView).filterIsInstance<TextView>()
                            .firstOrNull { it.text.toString().trim() == label && it.isShown && it.isLaidOut }
                        found = view != null && (!select || view.requestFocus())
                    }
                    if (found) {
                        if (select) ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                        return
                    }
                    SystemClock.sleep(40)
                } while (SystemClock.uptimeMillis() < deadline)
                fail("Category page did not show $label")
            }
            scenario.onActivity { activity ->
                activity.showProgrammePages("Drama & Soaps", true, 2) { number, recent ->
                    val title = if (recent) "Recent programme $number" else "Alphabetical programme $number"
                    Page(listOf(Programme("fixture", title)), number, 3)
                }
            }
            awaitLabel("Drama & Soaps")
            awaitLabel("Alphabetical programme 2")
            awaitLabel("Order: Title A–Z", select = true)
            awaitLabel("Recent programme 1")
            awaitLabel("Next ›", select = true)
            awaitLabel("Recent programme 2")
            awaitLabel("Order: Most recent", select = true)
            awaitLabel("Alphabetical programme 1")
            awaitLabel("Drama & Soaps")
        }
    }
}
