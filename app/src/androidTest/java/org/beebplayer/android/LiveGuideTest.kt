// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.util.Date
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class LiveGuideTest {
    @Test fun upcomingTimeIsVisibleAndOkTunesTheCurrentChannel() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val start = Instant.parse("2027-01-01T12:30:00Z")
        val channel = Channel("bbc_test", "Test TV", "Current show", next = UpcomingBroadcast("Later show", start))
        val time = android.text.format.DateFormat.getTimeFormat(context).format(Date.from(start))
        val expected = "Next · $time · Later show"
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name) return null
                starts.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        ins.addMonitor(monitor)
        try {
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { it.live { listOf(channel, Channel("off_air", "Off air")) } }
                val deadline = SystemClock.uptimeMillis() + 5000
                var ready = false
                do {
                    scenario.onActivity { activity ->
                        val root = activity.window.decorView
                        val labels = arrayListOf<View>()
                        root.findViewsWithText(labels, expected, View.FIND_VIEWS_WITH_TEXT)
                        if (labels.filterIsInstance<TextView>().none { it.isShown && it.isLaidOut && it.text == expected }) return@onActivity
                        val cards = root.getFocusables(View.FOCUS_FORWARD)
                        assertTrue(cards.any { it.contentDescription == "Off air" })
                        ready = cards.single { it.contentDescription?.contains(expected) == true }.requestFocus()
                    }
                    if (!ready) SystemClock.sleep(40)
                } while (!ready && SystemClock.uptimeMillis() < deadline)
                assertTrue("Live guide should show the next start time and accept focus", ready)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                val tuning = checkNotNull(starts.poll(5, TimeUnit.SECONDS))
                assertEquals(channel.id, tuning.getStringExtra("channel"))
                assertEquals("Current show · Test TV", tuning.getStringExtra("title"))
            }
        } finally {
            ins.removeMonitor(monitor)
        }
    }
}
