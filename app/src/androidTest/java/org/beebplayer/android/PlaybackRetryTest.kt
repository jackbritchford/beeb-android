// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView

class PlaybackRetryTest {
    private val ins = InstrumentationRegistry.getInstrumentation()

    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8000
        do {
            if (condition()) return
            SystemClock.sleep(40)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Timed out waiting for $description")
    }

    private fun player(activity: PlaybackActivity): Player =
        checkNotNull(generateSequence<View>(activity.debugControls().play) { it.parent as? View }
            .filterIsInstance<PlayerView>().first().player)

    private fun retryFocused() = ins.uiAutomation.rootInActiveWindow
        ?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.text?.toString().equals("Retry", ignoreCase = true)

    @Test fun remoteRetryResolvesAgainAndPlaysFromTheSavedPosition() {
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val before = prefs.getString("history", null)
        val episode = Programme("m0000001", "Retry fixture", showId = "retryfixture")
        val next = episode.copy(id = "m0000002")
        val clip = File.createTempFile("retry-test", ".mp4", context.cacheDir)
        val requests = AtomicInteger()
        val retryStarted = CountDownLatch(1)
        val finishLookup = CountDownLatch(1)
        try {
            ins.context.assets.open("fixtures/black-screen-60s.mp4").use { source ->
                clip.outputStream().use { source.copyTo(it) }
            }
            LocalStore(context).update(episode, next, 18000, 60000)
            val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
                .putExtra("episode", episode.json().toString()).putExtra("next", next.json().toString())
            ActivityScenario.launch<PlaybackActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    activity.resolve(false) { allowUhd ->
                        check(!allowUhd)
                        if (requests.incrementAndGet() == 1) throw IOException("Fixture offline")
                        retryStarted.countDown()
                        check(finishLookup.await(8, TimeUnit.SECONDS))
                        Stream(clip.toURI().toString())
                    }
                }
                waitFor("Retry focus", ::retryFocused)
                assertEquals(1, requests.get())
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                assertTrue(retryStarted.await(5, TimeUnit.SECONDS))
                scenario.moveToState(Lifecycle.State.STARTED)
                finishLookup.countDown()
                waitFor("the local stream to prepare in the background") {
                    var ready = false
                    scenario.onActivity {
                        val player = player(it)
                        ready = player.playbackState == Player.STATE_READY
                        if (ready) assertFalse("A retry must wait for the viewer to return", player.playWhenReady)
                    }
                    ready
                }
                scenario.moveToState(Lifecycle.State.RESUMED)
                waitFor("resumed local playback") {
                    var playing = false
                    scenario.onActivity {
                        val state = it.debugSnapshot()
                        playing = state.getBoolean("playing") && state.getLong("positionMs") >= 18000
                    }
                    playing
                }
                assertEquals(2, requests.get())
            }
        } finally {
            finishLookup.countDown()
            prefs.edit().putString("history", before).apply()
            clip.delete()
        }
    }

    @Test fun recreationKeepsTheViewersPlayOrPauseChoice() {
        val context = ins.targetContext
        val clip = File.createTempFile("recreate", ".mp4", context.cacheDir)
        try {
            ins.context.assets.open("fixtures/black-screen-60s.mp4").use { source ->
                clip.outputStream().use { source.copyTo(it) }
            }
            val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
            ActivityScenario.launch<PlaybackActivity>(intent).use { scenario ->
                fun prepareAndCheck(playing: Boolean) {
                    scenario.onActivity { activity -> activity.resolve(false) { Stream(clip.toURI().toString()) } }
                    waitFor("a prepared local stream") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val player = player(activity)
                            ready = activity.hasWindowFocus() && player.playbackState == Player.STATE_READY
                            if (ready) assertEquals("Play/pause after recreation", playing, player.playWhenReady)
                        }
                        ready
                    }
                }
                prepareAndCheck(true)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_MEDIA_PAUSE)
                waitFor("remote pause") {
                    var paused = false
                    scenario.onActivity { paused = !it.debugSnapshot().getBoolean("playing") }
                    paused
                }
                scenario.recreate()
                prepareAndCheck(false)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_MEDIA_PLAY)
                waitFor("remote play") {
                    var playing = false
                    scenario.onActivity { playing = it.debugSnapshot().getBoolean("playing") }
                    playing
                }
                scenario.recreate()
                prepareAndCheck(true)
            }
        } finally {
            clip.delete()
        }
    }

    @Test fun terminalMediaFailureOffersRetryAndBackLeavesThePlayer() {
        val context = ins.targetContext
        val broken = File.createTempFile("broken-media", ".mp4", context.cacheDir)
        try {
            broken.writeText("Local invalid media fixture")
            val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
            ActivityScenario.launch<PlaybackActivity>(intent).use { scenario ->
                scenario.onActivity { it.resolve(false) { Stream(broken.toURI().toString()) } }
                waitFor("media error dialog", ::retryFocused)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                waitFor("player to close") { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
            }
        } finally {
            broken.delete()
        }
    }
}
