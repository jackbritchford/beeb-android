// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.provider.MediaStore
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SavedTransferTest {
    @Test fun malformedFilesAreRejectedAndOnlyBookmarkIdsAndTitlesAreImported() {
        val original = Programme("m0000001", "One", image = "should not be transferred")
        val encoded = SavedListFile.encode(listOf(original, original))
        assertEquals(listOf(Programme(original.id, original.title)), SavedListFile.read(encoded.inputStream()))
        val invalid = JSONObject(String(encoded, Charsets.UTF_8))
        invalid.getJSONArray("programmes").getJSONObject(1).put("id", "not an episode ID")
        assertTrue(runCatching { SavedListFile.read(invalid.toString().byteInputStream()) }.isFailure)
        assertTrue(runCatching { SavedListFile.read(ByteArray(4 * 1024 * 1024 + 1).inputStream()) }.isFailure)
        assertTrue(runCatching { SavedListFile.read("""{"format":"other","programmes":[]}""".byteInputStream()) }.isFailure)
    }

    @Test fun tvFolderRoundTripKeepsExistingBookmarksAndRestoresLocalArtwork() = roundTrip(false)

    @androidx.test.filters.SdkSuppress(minSdkVersion = 29)
    @Test fun returnedDocumentUriRoundTripsWithTheAndroidContentResolver() = roundTrip(true)

    private fun roundTrip(useDocument: Boolean) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val prefs = context.getSharedPreferences("BeebLocal", 0)
        val previous = prefs.getString("saved", null)
        val file = File(context.getExternalFilesDir("transfer"), SavedListFile.NAME)
        val previousFile = if (file.exists()) file.readBytes() else null
        val document = if (useDocument && android.os.Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "beeb-instrumentation-${java.util.UUID.randomUUID()}.json")
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
            }
            checkNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        } else null
        val picker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (document == null || intent.action !in listOf(Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT)) return null
                return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(document))
            }
        }
        val store = LocalStore(context)
        val known = CatalogueIndex(context, BbcApi(context)).search("Vigil").first { it.title == "Vigil" }
        val existing = Programme("b0000001", "Existing programme")
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun press(key: Int) { ins.sendKeyDownUpSync(key); ins.waitForIdleSync() }
        fun awaitLabel(text: String) {
            val end = SystemClock.uptimeMillis() + 6000
            do {
                fun hasLabel(node: AccessibilityNodeInfo): Boolean =
                    node.text?.toString().equals(text, ignoreCase = true) ||
                        (0 until node.childCount).any { index -> node.getChild(index)?.let(::hasLabel) == true }
                if (ins.uiAutomation.rootInActiveWindow?.let(::hasLabel) == true) return
                SystemClock.sleep(50)
            } while (SystemClock.uptimeMillis() < end)
            fail("Transfer dialog did not show $text")
        }
        fun choose(option: Int) {
            awaitLabel("Transfer saved programmes")
            repeat(4) { press(KeyEvent.KEYCODE_DPAD_UP) }
            repeat(option) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            press(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        fun confirm(label: String) {
            awaitLabel(label)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        try {
            if (document != null) ins.addMonitor(picker)
            prefs.edit().remove("saved").apply()
            store.toggle(existing)
            store.toggle(known)
            val intent = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                fun open() {
                    val deadline = SystemClock.uptimeMillis() + 6000
                    var focused = false
                    do {
                        scenario.onActivity { activity ->
                            focused = activity.hasWindowFocus() && views(activity.window.decorView).filterIsInstance<TextView>()
                                .first { it.text == "Transfer saved programmes…" }.requestFocus()
                        }
                        if (!focused) SystemClock.sleep(50)
                    } while (!focused && SystemClock.uptimeMillis() < deadline)
                    assertTrue("Settings did not regain focus", focused)
                    press(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                open()
                choose(if (useDocument) 0 else 2)
                if (!useDocument) confirm("Export")
                awaitLabel("OK"); press(KeyEvent.KEYCODE_BACK)
                val json = JSONObject(if (document == null) file.readText() else context.contentResolver.openInputStream(document)!!.bufferedReader().use { it.readText() })
                assertEquals(setOf("id", "title"), json.getJSONArray("programmes").getJSONObject(0).keys().asSequence().toSet())
                store.toggle(known)
                open()
                choose(if (useDocument) 1 else 3)
                awaitLabel("Cancel"); press(KeyEvent.KEYCODE_BACK)
                assertEquals(listOf(existing), store.saved())
                open()
                choose(if (useDocument) 1 else 3)
                confirm("Import")
                awaitLabel("OK"); press(KeyEvent.KEYCODE_BACK)
                assertEquals(listOf(existing, known), store.saved())
            }
        } finally {
            prefs.edit().putString("saved", previous).apply()
            if (document == null) {
                if (previousFile == null) file.delete() else file.writeBytes(previousFile)
            } else {
                ins.removeMonitor(picker)
                context.contentResolver.delete(document, null, null)
            }
        }
    }
}
