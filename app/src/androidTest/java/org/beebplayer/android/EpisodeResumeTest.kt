// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Dialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class EpisodeResumeTest {
    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    @Test fun earlierPositionsAreBoundedAndEvictWithTheirContinueWatchingSeries() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val oldHistory = prefs.getString("history", null)
        val oldPositions = prefs.getString("earlierEpisodePositions", null)
        val store = LocalStore(context)
        try {
            prefs.edit().remove("history").remove("earlierEpisodePositions").apply()
            val episodes = (0..82).map { Programme("episode$it", "Fixture", showId = "series") }
            episodes.forEach { store.update(it, null, 10000, 60000) }
            assertEquals(0L, store.resume(episodes[1]))
            assertEquals(10000L, store.resume(episodes[2]))
            assertEquals(10000L, store.resume(episodes.last()))
            repeat(40) { index -> store.update(Programme("other$index", "Other $index"), null, 10000, 60000) }
            assertEquals(40, store.history().size)
            assertEquals(0L, store.resume(episodes[2]))
            assertEquals(0L, store.resume(episodes.last()))
        } finally {
            prefs.edit().putString("history", oldHistory).putString("earlierEpisodePositions", oldPositions).apply()
        }
    }

    @Test fun returningToEarlierEpisodesRestoresResumeAndClearingTheSeriesRemovesIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val oldHistory = prefs.getString("history", null)
        val oldPositions = prefs.getString("earlierEpisodePositions", null)
        val first = Programme("m0000001", "Fixture", "Episode one", showId = "b0000001")
        val second = first.copy(id = "m0000002", subtitle = "Episode two")
        val third = first.copy(id = "m0000003", subtitle = "Episode three")
        val other = Programme("m0000004", "Another programme", showId = "b0000002")
        val store = LocalStore(context)
        try {
            val legacy = Progress(first, second, 23000, 60000, false, 1)
            prefs.edit().putString("history", JSONArray().put(legacy.json()).toString()).remove("earlierEpisodePositions").apply()
            store.update(other, null, 8000, 60000)
            store.update(second, third, 12000, 60000)
            store.update(third, null, 9000, 60000)
            val reopened = LocalStore(context)
            assertEquals(23000L, reopened.resume(first))
            assertEquals(12000L, reopened.resume(second))
            assertEquals(listOf(third.id), reopened.history().filter { it.episode.showId == first.showId }.map { it.episode.id })

            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    MainActivity::class.java.getDeclaredMethod("episode", Programme::class.java, Programme::class.java)
                        .apply { isAccessible = true }.invoke(activity, first, second)
                    val dialog = MainActivity::class.java.getDeclaredField("episodePanel").apply { isAccessible = true }.get(activity) as Dialog
                    assertTrue(views(dialog.window!!.decorView).any {
                        it.isFocusable && (it.contentDescription == "Resume" || (it as? android.widget.TextView)?.text == "Resume")
                    })
                    dialog.dismiss()
                }
            }
            reopened.update(first, second, 60000, 60000, true)
            assertEquals(0L, reopened.resume(first))
            assertEquals(9000L, reopened.resume(third))
            reopened.remove(first.showId)
            assertEquals(0L, reopened.resume(second))
            assertEquals(0L, reopened.resume(third))
            assertEquals(8000L, reopened.resume(other))
        } finally {
            prefs.edit().putString("history", oldHistory).putString("earlierEpisodePositions", oldPositions).apply()
        }
    }
}
