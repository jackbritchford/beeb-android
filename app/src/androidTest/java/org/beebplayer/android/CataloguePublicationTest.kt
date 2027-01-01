// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CataloguePublicationTest {
    private val first = Programme("b0000001", "First discovery", image = "fixture-first", uhd = true, hdr = true)
    private val second = Programme("b0000002", "Second discovery", image = "fixture-second", uhd = true)

    private fun withCache(test: (Context) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, UUID.randomUUID().toString())
        check(directory.mkdir())
        try {
            test(object : ContextWrapper(target) { override fun getFilesDir() = directory })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun twoOpenIndexesKeepBothDiscoveriesOnDisk() = withCache { context ->
        val api = BbcApi(context)
        val older = CatalogueIndex(context, api)
        val newer = CatalogueIndex(context, api)
        older.discover(first, listOf(first))
        newer.discover(second, listOf(second))
        val stored = CatalogueIndex(context, api).allUhd().filter { it.id in setOf(first.id, second.id) }
        assertEquals(setOf(first, second), stored.toSet())
    }

    @Test fun incompleteRefreshLeavesTheLastCompleteFileUntouched() = withCache { context ->
        val api = BbcApi(context)
        val index = CatalogueIndex(context, api)
        index.discover(first, listOf(first))
        val file = File(context.filesDir, "catalogue-v1.json")
        val previous = file.readBytes()
        val failure = runCatching {
            index.refresh { _, number ->
                JSONObject().put("elements", JSONArray().put(JSONObject().put("id", second.id).put("title", second.title)))
                    .put("count", 2).put("page", number).put("per_page", 200)
            }
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertArrayEquals(previous, file.readBytes())
        assertEquals(first, CatalogueIndex(context, api).allUhd().single { it.id == first.id })
    }

    @Test fun slowCatalogueRefreshAllowsDiscoveryAndPublishesItWithTheNewSnapshot() = withCache { context ->
        val api = BbcApi(context)
        val index = CatalogueIndex(context, api)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val refresh = workers.submit {
                index.refresh { letter, number ->
                    val entries = JSONArray()
                    if (letter == "0-9") {
                        started.countDown()
                        check(release.await(10, TimeUnit.SECONDS))
                        entries.put(JSONObject().put("id", second.id).put("title", second.title))
                    }
                    JSONObject().put("elements", entries).put("count", entries.length())
                        .put("page", number).put("per_page", 200)
                }
            }
            assertTrue(started.await(4, TimeUnit.SECONDS))
            val discovery = workers.submit { index.discover(first, listOf(first)) }
            discovery.get(3, TimeUnit.SECONDS)
            assertTrue(index.allUhd().any { it == first })
            release.countDown()
            refresh.get(5, TimeUnit.SECONDS)
            val disk = CatalogueIndex(context, api)
            assertEquals(first, disk.allUhd().single { it.id == first.id })
            assertTrue(disk.search(second.title).any { it.id == second.id })
        } finally {
            release.countDown()
            workers.shutdownNow()
            workers.awaitTermination(5, TimeUnit.SECONDS)
        }
    }
}
