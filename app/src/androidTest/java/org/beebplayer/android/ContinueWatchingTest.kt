// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Dialog
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueWatchingTest {
    private fun find(view: View, description: String): View? {
        if (view.contentDescription?.toString() == description) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) find(view.getChildAt(i), description)?.let { return it }
        }
        return null
    }

    @Test fun upNextDoesNotQueueItself() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", Context.MODE_PRIVATE)
        val original = prefs.getString("history", null)
        val first = Programme("m0000001", "Fixture", subtitle = "One", showId = "m0000000")
        val second = first.copy(id = "m0000002", subtitle = "Two")
        val record = Progress(first, second, 60_000, 60_000, true, 1)
        val activity = ins.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        var playback: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name) return null
                playback = intent
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        ins.addMonitor(monitor)
        try {
            ins.runOnMainSync {
                prefs.edit().putString("history", JSONArray().put(record.json()).toString()).apply()
                MainActivity::class.java.getDeclaredField("homeFeed").apply { isAccessible = true }
                    .set(activity, Home(emptyList(), emptyList()))
                MainActivity::class.java.getDeclaredMethod("renderHome").apply { isAccessible = true }.invoke(activity)
                val card = requireNotNull(find(activity.window.decorView, "Fixture Up next · Two"))
                card.performClick()
                val panel = MainActivity::class.java.getDeclaredField("episodePanel")
                    .apply { isAccessible = true }.get(activity) as Dialog
                requireNotNull(find(panel.window!!.decorView, "Play")).performClick()
            }
            val launch = requireNotNull(playback)
            assertEquals(second.id, JSONObject(launch.getStringExtra("episode")!!).getString("id"))
            assertNull(launch.getStringExtra("next"))
        } finally {
            ins.removeMonitor(monitor)
            prefs.edit().putString("history", original).apply()
            ins.runOnMainSync { activity.finish() }
        }
    }
}
