// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.accessibility.CaptioningManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleSizeTest {
    private data class PaintedCaption(val rows: Int, val lines: Int, val pixels: Int, val withinView: Boolean)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun largerSizePaintsTallerGlyphsInThePlaybackSubtitleView() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val store = LocalStore(context)
        val previous = store.subtitleSize()
        val directory = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "subtitle-size").toFile()
        val video = directory.resolve("fixture.mp4")
        val track = directory.resolve("captions.ttml")
        val prepare = PlaybackActivity::class.java.getDeclaredMethod("prepare", Stream::class.java)
            .apply { isAccessible = true }
        fun render(percent: Int, caption: String): PaintedCaption {
            track.writeText("""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
                <body><div><p begin="00:00:00.200" end="00:00:20.000" tts:fontSize="16px">$caption</p></div></body></tt>""")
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
                var painted: PaintedCaption? = null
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
                                var rows = 0
                                var lines = 0
                                var pixels = 0
                                var previousRowPainted = false
                                var withinView = true
                                for (y in 0 until bitmap.height) {
                                    bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
                                    fun isGlyph(pixel: Int) = android.graphics.Color.alpha(pixel) > 128 &&
                                        android.graphics.Color.red(pixel) > 128
                                    val rowPixels = row.count(::isGlyph)
                                    pixels += rowPixels
                                    val rowPainted = rowPixels > 0
                                    if (rowPainted) {
                                        rows++
                                        if (!previousRowPainted) lines++
                                        if (y == 0 || y == bitmap.height - 1 || isGlyph(row.first()) || isGlyph(row.last())) {
                                            withinView = false
                                        }
                                    }
                                    previousRowPainted = rowPainted
                                }
                                if (rows > 0) painted = PaintedCaption(rows, lines, pixels, withinView)
                            } finally { bitmap.recycle() }
                        }
                    }
                    painted?.let { return it }
                    android.os.SystemClock.sleep(60)
                } while (android.os.SystemClock.uptimeMillis() < deadline)
                throw AssertionError("No decoded and rendered timed caption during playback at $percent%")
            }
        }
        try {
            instrumentation.context.assets.open("fixtures/black-screen-60s.mp4").use { source ->
                video.outputStream().use { source.copyTo(it) }
            }
            val short = "Preview subtitle"
            val small = render(75, short)
            val large = render(200, short)
            android.util.Log.i("BeebSubtitleTest", "Painted captions at 75% and 200%: $small, $large")
            org.junit.Assert.assertTrue("Painted rows: $small and $large", large.rows > small.rows * 2)
            // Repeated words have continuous vertical strokes so each painted band is a line.
            val words = 14
            val longCue = List(words) { "Beeb" }.joinToString(" ")
            val reference = render(200, "Beeb")
            val wrapped = render(200, longCue)
            android.util.Log.i("BeebSubtitleTest", "One word and the wrapped cue: $reference, $wrapped")
            assertEquals(1, reference.lines)
            assertEquals("All words should contribute their glyphs", (reference.pixels * words).toDouble(),
                wrapped.pixels.toDouble(), reference.pixels * words * 0.035)
            org.junit.Assert.assertTrue("Expected multiple fully painted lines: $wrapped", wrapped.lines >= 2 &&
                wrapped.rows >= reference.rows * wrapped.lines - wrapped.lines && wrapped.withinView)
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
