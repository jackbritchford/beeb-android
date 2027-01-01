// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.accessibility.CaptioningManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleSizeTest {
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
