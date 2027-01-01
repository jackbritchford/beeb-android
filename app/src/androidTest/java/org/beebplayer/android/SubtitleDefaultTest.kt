// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.CaptioningManager
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SubtitleDefaultTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val context = ins.targetContext

    private fun await(label: String, check: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < end) {
            var ready = false
            ins.runOnMainSync { ready = check() }
            if (ready) return
            SystemClock.sleep(60)
        }
        fail("Timed out waiting for $label")
    }

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun selectNextOption(current: String, expected: SubtitleDefault) {
        val launch = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(launch).use { screen ->
            lateinit var activity: MainActivity
            screen.onActivity { activity = it }
            lateinit var row: TextView
            await("subtitle preference") {
                row = views(activity.window.decorView).filterIsInstance<TextView>().single {
                    it.text == "Subtitles at start · $current"
                }
                activity.hasWindowFocus() && row.isLaidOut && row.requestFocus()
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("subtitle picker") { !activity.hasWindowFocus() }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("saved preference and focus") {
                activity.hasWindowFocus() && row.hasFocus() && row.text == "Subtitles at start · ${expected.label}"
            }
            assertEquals(expected, LocalStore(context).subtitleDefault())
        }
    }

    @Test fun remoteChoiceControlsDecodedCuesAndRespectsManualOverrides() {
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "subtitle-start").toFile()
        val video = directory.resolve("clip.mp4")
        val track = directory.resolve("track.ttml")
        val prefs = context.getSharedPreferences("BeebLocal", Context.MODE_PRIVATE)
        val previous = prefs.getString("subtitleDefault", null)
        val manager = context.getSystemService(CaptioningManager::class.java)
        val systemEnabled = manager.isEnabled
        val prepare = PlaybackActivity::class.java.getDeclaredMethod("prepare", Stream::class.java)
            .apply { isAccessible = true }
        fun playback(enabled: Boolean, override: Boolean = false) {
            val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
            ActivityScenario.launch<PlaybackActivity>(intent).use { screen ->
                lateinit var player: Player
                val stream = Stream(video.toURI().toString(), caption = track.toURI().toString())
                screen.onActivity { activity ->
                    player = requireNotNull(views(activity.window.decorView).filterIsInstance<PlayerView>().single().player)
                    prepare.invoke(activity, stream)
                }
                fun checkTrack(expected: Boolean) {
                    await("playing clip with subtitles enabled=$expected") {
                        check(player.playerError == null) { player.playerError.toString() }
                        val tracks = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                        player.isPlaying && player.currentPosition > 450 && tracks.isNotEmpty() &&
                            tracks.any { it.isSelected } == expected &&
                            player.currentCues.cues.any { it.text.toString() == "Timed subtitle" } == expected
                    }
                }
                checkTrack(enabled)
                if (override) {
                    screen.onActivity {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                    }
                    checkTrack(false)
                    screen.onActivity { prepare.invoke(it, stream) }
                    checkTrack(false)
                }
            }
        }
        try {
            ins.context.assets.open("fixtures/black-screen-60s.mp4").use { source ->
                video.outputStream().use { source.copyTo(it) }
            }
            track.writeText("""<tt xmlns="http://www.w3.org/ns/ttml"><body><div>
                <p begin="00:00:00.100" end="00:00:40.000">Timed subtitle</p></div></body></tt>""")
            prefs.edit().remove("subtitleDefault").apply()
            playback(systemEnabled)
            selectNextOption("Follow Android", SubtitleDefault.ON)
            playback(true, override = true)
            playback(true)
            selectNextOption("On when available", SubtitleDefault.OFF)
            playback(false)
            assertEquals(systemEnabled, manager.isEnabled)
        } finally {
            prefs.edit().putString("subtitleDefault", previous).apply()
            directory.deleteRecursively()
        }
    }
}
