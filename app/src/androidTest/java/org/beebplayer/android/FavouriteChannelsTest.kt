// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class FavouriteChannelsTest {
    private val ins = InstrumentationRegistry.getInstrumentation()

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun await(label: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 6000
        while (SystemClock.uptimeMillis() < deadline) {
            if (check()) return
            SystemClock.sleep(50)
        }
        fail("Timed out waiting for $label")
    }

    @Test fun pinCancelReopenTuneAndUnpin() {
        val store = LocalStore(ins.targetContext)
        val original = store.favouriteChannels()
        val starts = LinkedBlockingQueue<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.component?.className != PlaybackActivity::class.java.name) return null
                starts.add(intent)
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val body = if (chain.request().url.encodedPath.endsWith("/broadcasts")) {
                """{"broadcasts":{"elements":[]}}"""
            } else {
                """{"channels":[{"id":"one","title":"One","has_schedule":true},
                    {"id":"two","title":"Two","has_schedule":true},{"id":"three","title":"Three","has_schedule":true}]}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture").body(body.toResponseBody()).build()
        }.build()
        fun press(key: Int) = ins.sendKeyDownUpSync(key)
        fun dialogAction(text: String) {
            await(text) {
                val root = ins.uiAutomation.rootInActiveWindow ?: return@await false
                root.findAccessibilityNodeInfosByText(text).firstOrNull {
                    it.text.toString().equals(text, true) && it.isClickable
                }?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }
        try {
            ins.addMonitor(monitor)
            store.favouriteChannels(emptySet())
            val launch = Intent(ins.targetContext, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(launch).use { screen ->
                fun openLive() {
                    screen.onActivity { activity ->
                        val api = MainActivity::class.java.getDeclaredField("api").apply { isAccessible = true }.get(activity)
                        BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
                        views(activity.window.decorView).single { it.contentDescription == "Live" }.performClick()
                    }
                }
                fun expectOrder(vararg labels: String) {
                    await(labels.joinToString()) {
                        var matched = false
                        screen.onActivity { activity ->
                            val names = views(activity.window.decorView).filterIsInstance<TextView>()
                                .map { it.text.toString() }.filter { it in labels }.toList()
                            matched = activity.hasWindowFocus() && names == labels.toList()
                        }
                        matched
                    }
                }
                fun toggleSecond(action: String) {
                    screen.onActivity {
                        assertTrue(views(it.window.decorView).filterIsInstance<TextView>()
                            .single { view -> view.text == "Favourites" }.requestFocus())
                    }
                    press(KeyEvent.KEYCODE_DPAD_CENTER)
                    await("channel picker") {
                        ins.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Show these channels first")
                            ?.isNotEmpty() == true
                    }
                    press(KeyEvent.KEYCODE_DPAD_DOWN)
                    press(KeyEvent.KEYCODE_DPAD_CENTER)
                    dialogAction(action)
                }
                openLive()
                expectOrder("One", "Two", "Three")
                toggleSecond("Cancel")
                expectOrder("One", "Two", "Three")
                assertTrue(store.favouriteChannels().isEmpty())
                toggleSecond("Save")
                expectOrder("★ Two", "One", "Three")
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                val player = starts.poll(4, TimeUnit.SECONDS)
                assertEquals("two", player?.getStringExtra("channel"))
                assertFalse(player?.getStringExtra("title").orEmpty().contains("★"))
                screen.recreate()
                openLive()
                expectOrder("★ Two", "One", "Three")
                toggleSecond("Save")
                expectOrder("One", "Two", "Three")
                assertTrue(store.favouriteChannels().isEmpty())
            }
        } finally {
            store.favouriteChannels(original)
            ins.removeMonitor(monitor)
            client.connectionPool.evictAll()
        }
    }
}
