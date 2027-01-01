// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class RegionSelectionTest {
    @Test fun existingWelshRegionOpensBbcTwoWalesFromAnOlderLauncherCard() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val previous = prefs.getString("bbcOneRegion", null)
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
            prefs.edit().putString("bbcOneRegion", "bbc_one_wales").apply()
            ActivityScenario.launch<MainActivity>(LiveHomeChannels.link(context, "bbc_two_england")).use {
                assertEquals("bbc_two_wales_digital", starts.poll(5, TimeUnit.SECONDS)?.getStringExtra("channel"))
            }
        } finally {
            ins.removeMonitor(monitor)
            prefs.edit().putString("bbcOneRegion", previous).apply()
        }
    }

    @Test fun remoteSelectsYorkshireAtTheEndOfTheRegionListAndRetainsIt() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val store = LocalStore(context)
        val previous = store.liveTvRegion()
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun press(key: Int) {
            ins.sendKeyDownUpSync(key)
            ins.waitForIdleSync()
        }
        try {
            store.liveTvRegion(LiveTvRegion.DEFAULT)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<TextView>().single { it.text == "Live TV region · BBC default" }.requestFocus()
                }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                repeat(LiveTvRegion.YORKSHIRE.ordinal) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(LiveTvRegion.YORKSHIRE, LocalStore(context).liveTvRegion())
                scenario.recreate()
                scenario.onActivity { activity ->
                    assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text == "Live TV region · Yorkshire" })
                }
            }
        } finally {
            store.liveTvRegion(previous)
        }
    }
}
