// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.accessibility.CaptioningManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleSizeTest {
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun largerSizePaintsTallerGlyphsInThePlaybackSubtitleView() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = LocalStore(context)
        val previous = store.subtitleSize()
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "subtitle-size").toFile()
        val video = directory.resolve("fixture.mp4")
        val track = directory.resolve("captions.ttml")
        val caption = "Preview subtitle"
        val prepare = PlaybackActivity::class.java.getDeclaredMethod("prepare", Stream::class.java)
            .apply { isAccessible = true }
        fun renderedHeight(percent: Int): Int {
            store.subtitleSize(percent)
            val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
            ActivityScenario.launch<PlaybackActivity>(intent).use { screen ->
                lateinit var player: androidx.media3.common.Player
                lateinit var subtitles: androidx.media3.ui.SubtitleView
                screen.onActivity { activity ->
                    prepare.invoke(activity, Stream(video.toURI().toString(), caption = track.toURI().toString()))
                    val view = generateSequence(activity.debugControls().play as android.view.View) { it.parent as? android.view.View }
                        .filterIsInstance<androidx.media3.ui.PlayerView>().first()
                    player = requireNotNull(view.player)
                    subtitles = requireNotNull(view.subtitleView)
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false)
                        .setPreferredTextLanguage("en").build()
                }
                var height = 0
                val deadline = android.os.SystemClock.uptimeMillis() + 18000
                do {
                    screen.onActivity {
                        check(player.playerError == null) { "Local playback failed: ${player.playerError}" }
                        if (player.isPlaying && player.currentCues.cues.any { cue -> cue.text.toString() == caption }) {
                            val bitmap = android.graphics.Bitmap.createBitmap(subtitles.width, subtitles.height,
                                android.graphics.Bitmap.Config.ARGB_8888)
                            try {
                                subtitles.draw(android.graphics.Canvas(bitmap))
                                val row = IntArray(bitmap.width)
                                height = (0 until bitmap.height).count { y ->
                                    bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
                                    row.any { pixel -> android.graphics.Color.alpha(pixel) > 128 && android.graphics.Color.red(pixel) > 128 }
                                }
                            } finally { bitmap.recycle() }
                        }
                    }
                    if (height > 0) return height
                    android.os.SystemClock.sleep(60)
                } while (android.os.SystemClock.uptimeMillis() < deadline)
                throw AssertionError("No decoded and rendered timed caption during playback at $percent%")
            }
        }
        try {
            instrumentation.context.assets.open("fixtures/black-screen-60s.mp4").use { source ->
                video.outputStream().use { source.copyTo(it) }
            }
            track.writeText("""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
                <body><div><p begin="00:00:00.200" end="00:00:20.000" tts:fontSize="16px">$caption</p></div></body></tt>""")
            val small = renderedHeight(75)
            val large = renderedHeight(200)
            android.util.Log.i("BeebSubtitleTest", "Rendered glyph rows at 75% and 200%: $small, $large")
            org.junit.Assert.assertTrue("Rendered rows: $small and $large", small > 0 && large > small * 2)
        } finally {
            store.subtitleSize(previous)
            directory.deleteRecursively()
        }
    }

    @Test fun explicitSizeSurvivesRecreationAndResetFollowsAndroid() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalStore(context)
        val previous = store.subtitleSize()
        val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
        try {
            store.subtitleSize(150)
            ActivityScenario.launch<PlaybackActivity>(intent).use { screen ->
                screen.recreate()
                screen.onActivity {
                    assertEquals(1.5, it.debugSnapshot().getDouble("captionFontScale"), .001)
                }
                store.subtitleSize(0)
                screen.recreate()
                screen.onActivity {
                    val scale = (it.getSystemService(android.content.Context.CAPTIONING_SERVICE) as CaptioningManager).fontScale
                    assertEquals(scale.toDouble(), it.debugSnapshot().getDouble("captionFontScale"), .001)
                }
            }
        } finally {
            store.subtitleSize(previous)
        }
    }
}
