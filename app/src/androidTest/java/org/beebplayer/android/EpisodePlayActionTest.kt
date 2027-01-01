// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Dialog
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class EpisodePlayActionTest {
    @Test fun episodePanelFitsTheTvAndLeavesRoomToReadTheSynopsis() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        val entry = Programme("testsize", "Archive programme", "An extended episode title",
            summary = "A long description for testing the available reading space. ".repeat(60), duration = "90 min")
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            lateinit var dialog: Dialog
            scenario.onActivity { activity ->
                MainActivity::class.java.getDeclaredMethod("episode", Programme::class.java, Programme::class.java)
                    .apply { isAccessible = true }.invoke(activity, entry, null)
                dialog = MainActivity::class.java.getDeclaredField("episodePanel").apply { isAccessible = true }
                    .get(activity) as Dialog
            }
            val deadline = SystemClock.uptimeMillis() + 5000
            var ready = false
            while (!ready && SystemClock.uptimeMillis() < deadline) {
                scenario.onActivity { ready = dialog.window!!.decorView.isLaidOut && dialog.currentFocus?.hasWindowFocus() == true }
                if (!ready) SystemClock.sleep(40)
            }
            assertTrue("Episode panel never finished layout", ready)
            scenario.onActivity { activity ->
                val bounds = android.graphics.Rect()
                activity.window.decorView.getWindowVisibleDisplayFrame(bounds)
                val window = dialog.window!!
                assertTrue("Panel height ${window.attributes.height} exceeds safe height ${bounds.height()}",
                    window.attributes.height <= bounds.height() * .95)
                val play = dialog.currentFocus as Button
                assertEquals("Play", play.text)
                val playBounds = android.graphics.Rect()
                assertTrue(play.getGlobalVisibleRect(playBounds))
                assertEquals(play.height, playBounds.height())
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            ins.waitForIdleSync()
            scenario.onActivity {
                val description = dialog.currentFocus as android.widget.ScrollView
                assertTrue("Synopsis needs a visible reading area", description.height >= 48 * it.resources.displayMetrics.density)
                assertTrue(description.canScrollVertically(1))
                description.fullScroll(android.view.View.FOCUS_DOWN)
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        }
    }

    @Test fun remoteCanPlayResumeAndStartOver() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val episode = Programme("testplay", "Playback control test")
        val store = LocalStore(ins.targetContext)
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name) return null
                starts.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        val open = MainActivity::class.java.getDeclaredMethod("episode", Programme::class.java, Programme::class.java).apply { isAccessible = true }
        val panel = MainActivity::class.java.getDeclaredField("episodePanel").apply { isAccessible = true }
        ins.addMonitor(monitor)
        try {
            store.remove(episode.showId)
            val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun awaitFocus(label: String) {
                    val deadline = SystemClock.uptimeMillis() + 5000
                    do {
                        var ready = false
                        scenario.onActivity {
                            val dialog = panel.get(it) as Dialog
                            val button = dialog.currentFocus as? Button
                            ready = button != null && button.isLaidOut && button.hasWindowFocus() && button.text == label
                        }
                        if (ready) return
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < deadline)
                    fail("The episode panel did not focus $label")
                }
                for (action in listOf("Play", "Resume", "Start over")) {
                    if (action == "Resume") store.update(episode, null, 20_000, 600_000)
                    scenario.onActivity { open.invoke(it, episode, null) }
                    awaitFocus(if (action == "Play") "Play" else "Resume")
                    if (action == "Start over") {
                        ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                        awaitFocus("Start over")
                    }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                    val player = checkNotNull(starts.poll(5, TimeUnit.SECONDS)) { "Missing handoff for $action" }
                    assertEquals(episode.id, JSONObject(player.getStringExtra("episode")!!).getString("id"))
                    assertEquals(action == "Start over", player.getBooleanExtra("restart", true))
                }
            }
        } finally {
            store.remove(episode.showId)
            ins.removeMonitor(monitor)
        }
    }
}
