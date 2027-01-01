// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class PlaybackEditionTest {
    @Test fun remotePreferenceSelectsTheMatchingEditionForListingsAndPlayback() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val store = LocalStore(context)
        val original = store.preferredEdition()
        val show = Programme("b0000001", "Edition fixture")
        var includeAccessible = true
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            val versions = if (includeAccessible) """,{"id":"m0000003","kind":"audio-described"},{"id":"m0000004","kind":"signed"}""" else ""
            val episode = """{"id":"m0000001","title":"Edition fixture","versions":[{"id":"m0000002","kind":"original"}$versions]}"""
            val data = when {
                path.contains("/programmes/") -> """{"programme_episodes":{"page":1,"per_page":200,"count":1,"elements":[$episode]}}"""
                path.contains("/ibl/v1/episodes/") -> """{"episodes":[$episode]}"""
                path.contains("/mediaselector/") -> {
                    val id = path.substringAfter("/vpid/").substringBefore('/')
                    """<mediaSelection><media kind="video"><connection transferFormat="hls" href="https://fixture.invalid/$id/master"/></media></mediaSelection>"""
                }
                path.endsWith("/master") -> "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1920x1080\nmedia"
                path.endsWith("/media") -> "#EXTM3U\n#EXT-X-ENDLIST"
                else -> error("Unexpected fixture request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(data.toResponseBody()).build()
        }.build()
        val api = BbcApi(context, client)
        fun verify(edition: PlaybackEdition, id: String) {
            val p = api.episodes(show).single()
            assertEquals(edition, p.edition)
            assertEquals(id, p.version)
            assertEquals(edition, Programme.restore(p.json()).edition)
            val stream = api.stream(p, false)
            assertEquals(id, stream.version)
            assertEquals("https://fixture.invalid/$id/media", stream.url)
        }
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun press(key: Int) { ins.sendKeyDownUpSync(key); ins.waitForIdleSync() }
        try {
            store.preferredEdition(PlaybackEdition.STANDARD)
            verify(PlaybackEdition.STANDARD, "m0000002")
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<TextView>().single { it.text == "Preferred edition: Standard" }.requestFocus()
                }
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                press(KeyEvent.KEYCODE_DPAD_DOWN)
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(PlaybackEdition.DESCRIBED, LocalStore(context).preferredEdition())
            }
            verify(PlaybackEdition.DESCRIBED, "m0000003")
            store.preferredEdition(PlaybackEdition.SIGNED)
            verify(PlaybackEdition.SIGNED, "m0000004")
            includeAccessible = false
            verify(PlaybackEdition.STANDARD, "m0000002")
        } finally {
            store.preferredEdition(original)
        }
    }
}
