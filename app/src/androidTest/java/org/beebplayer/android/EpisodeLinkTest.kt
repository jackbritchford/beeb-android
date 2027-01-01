// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class EpisodeLinkTest {
    private fun view(address: String) = Intent(Intent.ACTION_VIEW, Uri.parse(address))

    @Test fun externalEpisodeLinksResolveToBeebAndAcceptOnlyEpisodeIds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = view("beeb://episode/m0000001").setPackage(context.packageName)
        assertEquals(MainActivity::class.java.name, intent.resolveActivity(context.packageManager)?.className)
        assertEquals(EpisodeLink("m0000001", false), EpisodeLink.parse(intent))
        assertEquals(EpisodeLink("m0000001", true), EpisodeLink.parse(view("beeb://episode/m0000001?restart=1")))
        for (address in listOf("beeb://episode/", "beeb://episode/not-an-id", "beeb://episode/m0000001/trailer",
            "beeb://episode/m0000001?stream=other", "beeb://live/bbc_one", "https://episode/m0000001")) {
            assertNull(address, EpisodeLink.parse(view(address)))
        }
    }

    private fun capturePlayback(starts: LinkedBlockingQueue<Intent>): Instrumentation.ActivityMonitor {
        return object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name) return null
                starts.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
    }

    @Test fun liveGuideLinksLaunchTheRequestedChannel() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = capturePlayback(starts)
        val intent = view("beeb://live/bbc_one_london").setPackage(ins.targetContext.packageName)
        assertEquals(MainActivity::class.java.name, intent.resolveActivity(ins.targetContext.packageManager)?.className)
        ins.addMonitor(monitor)
        try {
            ActivityScenario.launch<MainActivity>(intent).use {
                assertEquals("bbc_one_london", starts.poll(8, TimeUnit.SECONDS)?.getStringExtra("channel"))
            }
        } finally {
            ins.removeMonitor(monitor)
        }
    }

    @Test fun resolvedEpisodeUsesNormalPlayerForResumeAndRestart() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = capturePlayback(starts)
        val episode = Programme("m0000001", "Guide fixture", version = "m0000002")
        ins.addMonitor(monitor)
        try {
            val intent = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                for (restart in listOf(false, true)) {
                    scenario.onActivity { activity ->
                        activity.openLinkedEpisode(EpisodeLink(episode.id, restart)) { id ->
                            check(id == episode.id)
                            episode
                        }
                    }
                    val playback = checkNotNull(starts.poll(8, TimeUnit.SECONDS)) { "Missing player handoff" }
                    assertEquals(episode, Programme.restore(JSONObject(playback.getStringExtra("episode")!!)))
                    assertEquals(restart, playback.getBooleanExtra("restart", !restart))
                }
            }
        } finally {
            ins.removeMonitor(monitor)
        }
    }
}
