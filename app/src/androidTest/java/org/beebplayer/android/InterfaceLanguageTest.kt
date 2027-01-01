// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class InterfaceLanguageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun resourcesFor(tags: String) = context.createConfigurationContext(Configuration().apply {
        setLocales(LocaleList.forLanguageTags(tags))
    }).resources

    @Test fun welshUsesEnglishFallbackForMissingTranslation() {
        val welsh = resourcesFor("cy-GB")
        assertEquals("Gosodiadau", welsh.getString(R.string.settings))
        assertEquals("Settings", resourcesFor("en-GB").getString(R.string.settings))
        assertEquals(
            "No file picker is available. Keep the original TwinVine configuration on your computer.",
            welsh.getString(R.string.file_picker)
        )
    }

    @Test fun searchKeepsQueryAndCountAcrossPluralCategories() {
        val welsh = resourcesFor("cy-GB,en-GB")
        for (count in listOf(0, 1, 2, 3, 6, 12)) {
            assertEquals("Canlyniadau ar gyfer “BBC” · $count",
                welsh.getQuantityString(R.plurals.results, count, count, "BBC"))
        }
        val english = resourcesFor("en-GB")
        assertEquals("1 result for “BBC”", english.getQuantityString(R.plurals.results, 1, 1, "BBC"))
        assertEquals("2 results for “BBC”", english.getQuantityString(R.plurals.results, 2, 2, "BBC"))
    }
}
