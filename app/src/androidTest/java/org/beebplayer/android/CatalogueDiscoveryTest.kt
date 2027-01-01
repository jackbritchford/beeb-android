// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.UUID

class CatalogueDiscoveryTest {
    @Test fun sparseHistoryEntryPreservesIndexedArtworkAndSynopsisAfterReload() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, UUID.randomUUID().toString())
        check(directory.mkdir())
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = directory
        }
        try {
            val api = BbcApi(context)
            val index = CatalogueIndex(context, api)
            val show = Programme("b1234567", "Discovery fixture", image = "fixture.jpg", summary = "Programme synopsis")
            val episode = show.copy(id = "m1234567", uhd = true)
            index.discover(show, listOf(episode))
            index.discover(Programme(show.id, show.title), listOf(episode.copy(hdr = true)))

            val expected = show.copy(uhd = true, hdr = true)
            assertEquals(expected, index.search(show.title).single { it.id == show.id })
            val reloaded = CatalogueIndex(context, api)
            assertEquals(expected, reloaded.allUhd().single { it.id == show.id })
        } finally {
            directory.deleteRecursively()
        }
    }
}
