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
        fun renderedHeight(percent: Int): Int {
            store.subtitleSize(percent)
            val intent = Intent(context, PlaybackActivity::class.java).putExtra("testNoPlayback", true)
            var height = 0
            ActivityScenario.launch<PlaybackActivity>(intent).use { screen ->
                instrumentation.waitForIdleSync()
                screen.onActivity { activity ->
                    val subtitles = activity.findViewById<androidx.media3.ui.SubtitleView>(
                        androidx.media3.ui.R.id.exo_subtitles)
                    subtitles.setCues(listOf(androidx.media3.common.text.Cue.Builder()
                        .setText("Preview subtitle").build()))
                    val bitmap = android.graphics.Bitmap.createBitmap(subtitles.width, subtitles.height,
                        android.graphics.Bitmap.Config.ARGB_8888)
                    subtitles.draw(android.graphics.Canvas(bitmap))
                    val row = IntArray(bitmap.width)
                    for (y in 0 until bitmap.height) {
                        bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
                        if (row.any { android.graphics.Color.alpha(it) > 128 &&
                                android.graphics.Color.red(it) > 128 }) height++
                    }
                    bitmap.recycle()
                }
            }
            return height
        }
        try {
            val small = renderedHeight(75)
            val large = renderedHeight(200)
            android.util.Log.i("BeebSubtitleTest", "Rendered glyph rows at 75% and 200%: $small, $large")
            org.junit.Assert.assertTrue("Rendered rows: $small and $large", small > 0 && large > small * 2)
        } finally {
            store.subtitleSize(previous)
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
