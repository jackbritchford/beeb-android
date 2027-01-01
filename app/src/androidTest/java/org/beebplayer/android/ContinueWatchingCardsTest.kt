// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ContinueWatchingCardsTest {
    @Test fun homeDistinguishesShowsWithTheSameEpisodeLabelAndShowsResumeProgress() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val before = prefs.getString("history", null)
        val store = LocalStore(context)
        val resumed = Programme("b1234567", "First fixture", "Episode 1")
        val finished = Programme("b7654321", "Second fixture", "Episode 1")
        fun children(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(children(view.getChildAt(i)))
        }
        try {
            store.update(resumed, null, 15000, 60000)
            store.update(finished, finished.copy(id = "m7654321", subtitle = "Episode 2"), 60000, 60000, true)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    MainActivity::class.java.getDeclaredField("homeFeed").apply { isAccessible = true }
                        .set(activity, Home(emptyList(), emptyList()))
                    MainActivity::class.java.getDeclaredMethod("renderHome").apply { isAccessible = true }.invoke(activity)
                    fun card(title: String) = children(activity.window.decorView).first {
                        it.isFocusable && it.contentDescription?.startsWith(title) == true
                    }
                    val first = card(resumed.title)
                    assertTrue(children(first).filterIsInstance<TextView>().any { it.text == resumed.title })
                    assertEquals(25, children(first).filterIsInstance<ProgressBar>().single().progress)
                    assertTrue(first.contentDescription.endsWith("25% watched"))
                    val next = card(finished.title)
                    assertTrue(children(next).filterIsInstance<TextView>().any { it.text == finished.title })
                    assertTrue(children(next).filterIsInstance<ProgressBar>().none())
                }
            }
        } finally {
            prefs.edit().putString("history", before).apply()
        }
    }
}
