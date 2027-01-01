// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class EpisodeListDeviceTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val show = Programme("b0000001", "Series fixture")

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(views(view.getChildAt(index)))
    }

    private fun fixtureClient(): OkHttpClient {
        val rows = JSONArray()
        for (number in 1..33) {
            val series = if (number <= 31) 1 else 2
            val position = if (series == 1) number else number - 31
            val version = JSONObject().put("id", "v%07d".format(Locale.ROOT, number)).put("kind", "original")
            rows.put(JSONObject().put("id", "m%07d".format(Locale.ROOT, number)).put("tleo_id", show.id)
                .put("title", show.title).put("subtitle", "Series $series: Episode $position")
                .put("slice_id", "collection$series").put("parent_position", position)
                .put("release_date_time", LocalDate.of(2020, 1, 1).plusDays(number.toLong()).toString())
                .put("versions", JSONArray().put(version)))
        }
        val response = JSONObject().put("programme_episodes", JSONObject().put("page", 1)
            .put("per_page", 200).put("count", rows.length()).put("elements", rows)).toString()
        return OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val found = request.url.encodedPath == "/ibl/v1/programmes/${show.id}/episodes"
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (found) 200 else 404)
                .message("Fixture").body((if (found) response else "{}").toResponseBody("application/json".toMediaType())).build()
        }.build()
    }

    @Test fun groupedAndFlatListsKeepRemoteFocusWhenTurningEpisodePages() {
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val saved = prefs.getString("saved", null)
        val previousOrder = LocalStore(context).latestEpisodesFirst()
        val client = fixtureClient()
        try {
            prefs.edit().putString("saved", JSONArray().put(show.json()).toString()).apply()
            LocalStore(context).latestEpisodesFirst(false)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    val api = MainActivity::class.java.getDeclaredField("api").apply { isAccessible = true }.get(activity)
                    BbcApi::class.java.getDeclaredField("http").apply { isAccessible = true }.set(api, client)
                }
                fun awaitScreen(description: String, check: (MainActivity) -> Boolean) {
                    val deadline = SystemClock.uptimeMillis() + 7000
                    do {
                        var ready = false
                        scenario.onActivity { ready = it.hasWindowFocus() && check(it) }
                        if (ready) return
                        SystemClock.sleep(40)
                    } while (SystemClock.uptimeMillis() < deadline)
                    fail(description)
                }
                fun select(label: String) {
                    awaitScreen("Missing remote control $label") { activity ->
                        views(activity.window.decorView).lastOrNull {
                            it.isShown && it.isLaidOut && it.isFocusable &&
                                (it.contentDescription?.toString()?.trim() == label || (it as? TextView)?.text == label)
                        }?.requestFocus() == true
                    }
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                fun openSaved() { select("Saved"); select(show.title) }
                fun cards(activity: MainActivity) = views(activity.window.decorView).mapNotNull { it.contentDescription }
                    .filter { it.startsWith("Series fixture Series") }.map { it.toString() }.toList()
                openSaved()
                awaitScreen("Default grouped series missing") { activity ->
                    cards(activity).size == 30 && views(activity.window.decorView).any { it.tag == "Series 2" }
                }
                select("More episodes ›")
                awaitScreen("Page two lost focus in the grouped layout") {
                    it.currentFocus?.contentDescription == "Series fixture Series 1: Episode 31"
                }
                fun reopenFromSaved() {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    awaitScreen("Return to Saved") { activity ->
                        views(activity.window.decorView).any { it.contentDescription?.toString()?.trim() == show.title }
                    }
                    select(show.title)
                }
                reopenFromSaved()
                awaitScreen("Reopening a programme lost its grouped page") {
                    it.currentFocus?.contentDescription == "Series fixture Series 1: Episode 31"
                }
                select("Series 2")
                awaitScreen("Second series missing") { cards(it).size == 2 }
                select("Series fixture Series 2: Episode 2")
                val deadline = SystemClock.uptimeMillis() + 3000
                while (SystemClock.uptimeMillis() < deadline) {
                    var dialog = false
                    scenario.onActivity { dialog = !it.hasWindowFocus() }
                    if (dialog) break
                    SystemClock.sleep(40)
                }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                awaitScreen("Close episode details") { cards(it).size == 2 }
                reopenFromSaved()
                awaitScreen("Reopening lost the second series or focused episode") {
                    it.currentFocus?.contentDescription == "Series fixture Series 2: Episode 2" &&
                        views(it.window.decorView).single { view -> view.tag == "Series 2" }.isSelected
                }
                select("Settings")
                select("Grouped by series")
                assertTrue(LocalStore(context).latestEpisodesFirst())
                openSaved()
                awaitScreen("Flat layout should show newest episode first and remove series tabs") {
                    cards(it).firstOrNull() == "Series fixture Series 2: Episode 2" &&
                        views(it.window.decorView).none { view -> view.tag == "Series 1" }
                }
                select("More episodes ›")
                awaitScreen("Flat page two lost focus or release order") {
                    cards(it).size == 3 && it.currentFocus?.contentDescription == "Series fixture Series 1: Episode 3"
                }
                reopenFromSaved()
                awaitScreen("Reopening lost the flat page") {
                    cards(it).size == 3 && it.currentFocus?.contentDescription == "Series fixture Series 1: Episode 3"
                }
            }
        } finally {
            prefs.edit().putString("saved", saved).apply()
            LocalStore(context).latestEpisodesFirst(previousOrder)
            client.connectionPool.evictAll()
        }
    }
}
