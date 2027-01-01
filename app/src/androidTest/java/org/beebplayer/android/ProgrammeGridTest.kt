// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ProgrammeGridTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val screen = MainActivity::class.java
    private val reset = screen.getDeclaredMethod("reset", String::class.java).apply { isAccessible = true }
    private val grid = screen.getDeclaredMethod("grid", List::class.java, Function1::class.java).apply { isAccessible = true }
    private val content = screen.getDeclaredField("content").apply { isAccessible = true }

    @Test fun cardsKeepTheirShapeAndFocusAcrossRows() {
        val context = ins.targetContext
        val intent = Intent(context, screen).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            for (episodes in listOf(false, true)) {
                val items = List(13) {
                    Programme("id-$it", "Programme $it with a long title for testing text wrapping",
                        version = if (episodes) "version-$it" else "", uhd = it in 1..2, hdr = it == 2)
                }
                var columns = 0
                scenario.onActivity {
                    reset.invoke(it, "Programmes")
                    val select: (Programme) -> Unit = {}
                    grid.invoke(it, items, select)
                }
                ins.waitForIdleSync()
                scenario.onActivity { activity ->
                    val rows = content.get(activity) as LinearLayout
                    val first = rows.getChildAt(0) as ViewGroup
                    columns = first.childCount
                    val config = activity.resources.configuration
                    if (config.screenWidthDp == 960 && config.fontScale == 1f) {
                        assertEquals(if (episodes) 4 else 5, columns)
                    }
                    val firstCard = first.getChildAt(0) as ViewGroup
                    val expectedCaptionHeight = firstCard.height - firstCard.getChildAt(0).height
                    val expectedWidth = firstCard.width
                    assertTrue(expectedWidth > 0)
                    var count = 0
                    for (i in 0 until rows.childCount) {
                        val row = rows.getChildAt(i) as ViewGroup
                        for (j in 0 until row.childCount) {
                            val card = row.getChildAt(j) as? ViewGroup ?: continue
                            val art = card.getChildAt(0)
                            val item = items[count]
                            val image = if (item.uhd) {
                                val frame = art as android.widget.FrameLayout
                                val badge = frame.getChildAt(1) as TextView
                                val quality = if (item.hdr) "4K HDR" else "4K"
                                assertEquals(quality, badge.text.toString())
                                assertEquals("$quality available", androidx.core.view.ViewCompat.getStateDescription(card))
                                assertTrue(badge.left >= 0 && badge.top >= 0 && badge.right <= frame.width && badge.bottom <= frame.height)
                                assertFalse(badge.isFocusable)
                                frame.getChildAt(0) as ImageView
                            } else art as ImageView
                            assertEquals("Badge must fit on the artwork", 2, card.childCount)
                            assertEquals(expectedCaptionHeight, card.height - image.height)
                            assertEquals(expectedWidth.toDouble(), card.width.toDouble(), 1.0)
                            assertEquals(image.width * 9.0 / 16, image.height.toDouble(), 0.51)
                            assertTrue((card.getChildAt(1) as TextView).lineCount <= 2)
                            assertTrue(card.contentDescription.startsWith(items[count++].title))
                        }
                    }
                    assertEquals(items.size, count)
                    firstCard.requestFocus()
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                ins.waitForIdleSync()
                scenario.onActivity {
                    assertTrue(it.currentFocus!!.contentDescription.startsWith(items[columns].title))
                }
            }
        }
    }
}
