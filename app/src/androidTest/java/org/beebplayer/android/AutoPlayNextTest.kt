// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.util.Base64
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class AutoPlayNextTest {
    @Test fun localVideoEndStartsNextEpisodeOnlyWhenEnabled() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val history = prefs.getString("history", null)
        val previous = prefs.getBoolean("autoPlayNext", false)
        val episode = Programme("m0000001", "Series", "Episode one")
        val next = episode.copy(id = "m0000002", subtitle = "Episode two")
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name || intent.hasExtra("testNoPlayback")) return null
                starts.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        val clip = ins.context.assets.open("fixtures/black-screen-60s.mp4").use { Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) }
        ins.addMonitor(monitor)
        try {
            prefs.edit().remove("autoPlayNext").apply()
            for (enabled in listOf(false, true)) {
                if (enabled) LocalStore(context).autoPlayNext(true)
                val intent = Intent(context, PlaybackActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("testNoPlayback", true).putExtra("episode", episode.json().toString()).putExtra("next", next.json().toString())
                val activity = ins.startActivitySync(intent) as PlaybackActivity
                try {
                    val ready = CountDownLatch(1)
                    val ended = CountDownLatch(1)
                    ins.runOnMainSync {
                        val player = generateSequence(activity.debugControls().play as View) { it.parent as? View }
                            .filterIsInstance<PlayerView>().first().player!!
                        player.addListener(object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY && ready.count > 0) {
                                    ready.countDown()
                                    player.seekTo(player.duration - 400)
                                }
                                if (playbackState == Player.STATE_ENDED) ended.countDown()
                            }
                        })
                        player.setMediaItem(MediaItem.fromUri("data:video/mp4;base64,$clip"))
                        player.prepare()
                        player.play()
                    }
                    assertTrue("Local clip never became ready", ready.await(15, TimeUnit.SECONDS))
                    assertTrue("Local clip never ended", ended.await(10, TimeUnit.SECONDS))
                    ins.waitForIdleSync()
                    if (enabled) {
                        val handoff = checkNotNull(starts.poll(2, TimeUnit.SECONDS))
                        assertEquals(next.id, JSONObject(handoff.getStringExtra("episode")!!).getString("id"))
                        assertTrue(handoff.getBooleanExtra("restart", false))
                    } else assertTrue(starts.isEmpty())
                } finally {
                    ins.runOnMainSync { if (!activity.isFinishing) activity.finish() }
                    ins.waitForIdleSync()
                }
            }
        } finally {
            ins.removeMonitor(monitor)
            prefs.edit().putBoolean("autoPlayNext", previous).putString("history", history).apply()
        }
    }
}
