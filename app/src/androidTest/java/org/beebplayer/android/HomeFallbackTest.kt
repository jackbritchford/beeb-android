// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFallbackTest {
    private fun View.labels(): List<String> = when (this) {
        is TextView -> listOf(text.toString())
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).labels() }
        else -> emptyList()
    }

    @Test fun feedFailureStillShowsLocalEpisodeAndRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val original = prefs.getString("history", null)
        val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        try {
            LocalStore(context).update(Programme("fixture1", "Fixture", "Episode 1"), null, 10000, 60000)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                val load = MainActivity::class.java.getDeclaredMethod("loadHome", Function0::class.java)
                load.isAccessible = true
                val fail: () -> Home = { throw IOException("Fixture offline") }
                scenario.onActivity { load.invoke(it, fail) }
                val deadline = SystemClock.uptimeMillis() + 4000
                var labels = emptyList<String>()
                do {
                    scenario.onActivity { labels = it.window.decorView.labels() }
                    if ("Refresh Home" in labels) break
                    Thread.sleep(50)
                } while (SystemClock.uptimeMillis() < deadline)
                assertTrue(labels.containsAll(listOf("Continue Watching", "Home recommendations are unavailable.", "Refresh Home")))
                assertTrue(labels.any { "Episode 1" in it })
            }
        } finally {
            prefs.edit().putString("history", original).apply()
        }
    }
}
