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

    @Test fun queryOrderAndFilterSurviveActivityRecreation() {
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity {
                activity = it
                views(it.window.decorView).single { v -> v.contentDescription == "Search" }.performClick()
                val field = views(it.window.decorView).filterIsInstance<EditText>().single()
                field.setText("Planet")
                views(it.window.decorView).filterIsInstance<TextView>().single { v -> v.text == "Sort: Best match" }.performClick()
            }
            await("sort dialog") { !activity.hasWindowFocus() }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("title order") { views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "Sort: A–Z" } }
            scenario.onActivity {
                val filter = views(it.window.decorView).filterIsInstance<TextView>().single { v -> v.text == "4K only: Off" }
                filter.requestFocus()
                filter.performClick()
            }
            scenario.recreate()
            scenario.onActivity { activity = it }
            await("restored filtered Planet results") {
                val labels = views(activity.window.decorView).filterIsInstance<TextView>()
                labels.filterIsInstance<EditText>().singleOrNull()?.text.toString() == "Planet" &&
                    labels.any { it.text == "Sort: A–Z" } && (activity.currentFocus as? TextView)?.text == "4K only: On" &&
                    labels.any { it !is EditText && it.text.toString().contains("for “Planet”") }
            }
        }
    }

    @Test fun channelSelectionWorksWithOrWithoutAQueryAndCombinesWith4k() {
        val context = ins.targetContext
        val indexFile = android.util.AtomicFile(context.filesDir.resolve("catalogue-v1.json"))
        val previous = runCatching { indexFile.readFully() }.getOrNull()
        fun write(bytes: ByteArray) {
            val output = indexFile.startWrite()
            try { output.write(bytes); indexFile.finishWrite(output) }
            catch (error: Exception) { indexFile.failWrite(output); throw error }
        }
        val programmes = listOf(
            Programme("m0000001", "Planet coast", channel = "BBC One"),
            Programme("m0000002", "Planet’s mountains", channel = "BBC Two", uhd = true),
            Programme("m0000003", "Planet's rivers", channel = "BBC Two"),
            Programme("m0000004", "City", channel = "BBC Two")
        )
        try {
            write(org.json.JSONObject().put("updated", System.currentTimeMillis()).put("shows",
                org.json.JSONArray(programmes.map { it.json() })).toString().toByteArray())
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                lateinit var activity: MainActivity
                scenario.onActivity {
                    activity = it
                    views(it.window.decorView).single { v -> v.contentDescription == "Search" }.performClick()
                }
                fun select(label: String) {
                    await(label) {
                        activity.hasWindowFocus() && views(activity.window.decorView).filterIsInstance<TextView>()
                            .any { it.text == label && it.isLaidOut && it.requestFocus() }
                    }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                fun resultTitles() = views(activity.window.decorView).filter { it.isFocusable }
                    .mapNotNull { it.contentDescription?.toString()?.trim() }.filter { name -> programmes.any { it.title == name } }
                select("Channel: All")
                await("channel picker") { !activity.hasWindowFocus() }
                repeat(2) { ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN) }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("BBC Two programmes before typing") { resultTitles() == listOf("City", "Planet's rivers", "Planet’s mountains") }
                scenario.onActivity { views(it.window.decorView).filterIsInstance<EditText>().single().setText("Planets") }
                await("two matching channel programmes") { resultTitles() == listOf("Planet's rivers", "Planet’s mountains") }
                select("4K only: Off")
                await("channel and UHD together") { resultTitles() == listOf("Planet’s mountains") }
                scenario.recreate()
                scenario.onActivity { activity = it }
                await("restored channel selection") {
                    resultTitles() == listOf("Planet’s mountains") &&
                        views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "Channel: BBC Two" }
                }
            }
        } finally {
            if (previous == null) indexFile.delete() else write(previous)
        }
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
