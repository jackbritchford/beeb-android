// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/** Full title index shared with the tvOS port. Refreshes are transactional and never replace it with an incomplete crawl. */
class CatalogueIndex(context: Context, private val api: BbcApi) {
    private val file = AtomicFile(context.filesDir.resolve("catalogue-v1.json"))
    @Volatile private var items: List<Programme>
    @Volatile private var updated: Long
    private var observedWrite = 0L
    private val knownUhd = mutableSetOf<String>()

    init {
        val seed = context.assets.open("catalogue-seed.json").bufferedReader().use { JSONObject(it.readText()) }
        val snapshot = synchronized(writeLock) {
            observedWrite = writeNumber
            readSnapshot() ?: seed
        }
        items = snapshot.list("shows").map(Programme::restore)
        updated = snapshot.optLong("updated")
        seed.list("shows").filter { it.optBoolean("uhd") }.forEach { knownUhd.add(it.text("id")) }
        items.filter { it.uhd }.forEach { knownUhd.add(it.id) }
    }

    private fun readSnapshot() = runCatching {
        file.openRead().bufferedReader().use { JSONObject(it.readText()) }
            .also { require(it.list("shows").isNotEmpty()) }
    }.getOrNull()

    fun needsRefresh() = System.currentTimeMillis()-updated > 24*60*60_000L
    fun allUhd() = items.filter { it.uhd }.sortedBy { normal(it.title) }
    @Volatile private var searchSource: List<Programme>? = null
    @Volatile private var searchEntries = emptyList<CatalogueSearch.Entry>()
    private val searchLock = Any()
    private fun indexed(): List<CatalogueSearch.Entry> = synchronized(searchLock) {
        val current=items
        if(searchSource !== current) {
            val next=CatalogueSearch.index(current)
            searchEntries=next; searchSource=current
        }
        searchEntries
    }
    fun search(query: String): List<Programme> = CatalogueSearch.search(indexed(), query)
    // Called under writeLock before changing a snapshot. Other activities can hold an older index.
    private fun readNewerWrites() {
        if (observedWrite == writeNumber) return
        val snapshot = readSnapshot()
        check(snapshot != null || !file.baseFile.exists()) { "Could not read the updated catalogue." }
        snapshot?.let { latest ->
            items = latest.list("shows").map(Programme::restore)
            updated = latest.optLong("updated")
            items.filter { it.uhd }.forEach { knownUhd.add(it.id) }
        }
        observedWrite = writeNumber
    }

    fun discover(show: Programme, episodes: List<Programme>) {
        if (episodes.none { it.uhd }) return
        synchronized(writeLock) {
            readNewerWrites()
            val existing = items.firstOrNull { it.id == show.id }
            val discovered = show.copy(
                image = show.image.ifBlank { existing?.image.orEmpty() },
                summary = show.summary.ifBlank { existing?.summary.orEmpty() },
                uhd = true,
                hdr = episodes.any { it.hdr }
            )
            if (discovered == existing) return
            val next = if (existing == null) items + discovered else items.map { if (it.id == show.id) discovered else it }
            publish(next, updated)
        }
    }

    fun refresh() = refresh { letter, page ->
        JSONObject(api.get("https://ibl.api.bbc.co.uk/ibl/v1/atoz/$letter/programmes?page=$page&per_page=200"))
            .getJSONObject("atoz_programmes")
    }

    internal fun refresh(fetchPage: (String, Int) -> JSONObject) {
        val requestedAt = synchronized(writeLock) {
            readNewerWrites()
            updated
        }
        synchronized(refreshLock) {
            val before = synchronized(writeLock) {
                readNewerWrites()
                if (updated != requestedAt) return
                items
            }
            val fetched = fetchCatalogue(fetchPage)
            mergeRefresh(fetched, before)
        }
    }

    private fun fetchCatalogue(fetchPage: (String, Int) -> JSONObject): LinkedHashMap<String, Programme> {
        val result=linkedMapOf<String,Programme>()
        for(letter in listOf("0-9")+('a'..'z').map(Char::toString)) {
            var number=1; var total: Int?=null; val seen=mutableSetOf<String>()
            while(true) {
                check(number<=100) { "Catalogue paging limit reached" }
                val page = fetchPage(letter, number)
                val count=page.getInt("count"); val per=page.getInt("per_page")
                check(page.getInt("page")==number && per in 1..200 && (total==null || total==count)) { "BBC catalogue changed; saved catalogue retained" }
                total=count
                val entries=page.list("elements").map(Programme::show)
                check(entries.size<=per)
                val fresh=entries.filter { seen.add(it.id) }
                fresh.forEach { result[it.id] = it }
                if(number*per>=count) { check(seen.size==count) { "Incomplete BBC catalogue; saved catalogue retained" }; break }
                check(fresh.isNotEmpty()) { "BBC catalogue stopped early" }; number++
            }
        }
        check(result.isNotEmpty()) { "Empty catalogue; saved catalogue retained" }
        return result
    }

    private fun mergeRefresh(result: LinkedHashMap<String, Programme>, before: List<Programme>) {
        synchronized(writeLock) {
            readNewerWrites()
            val previous = items.associateBy { it.id }
            result.replaceAll { id, fetched ->
                val cached = previous[id]
                fetched.copy(
                    uhd = fetched.uhd || id in knownUhd,
                    hdr = fetched.hdr || cached?.hdr == true,
                    image = fetched.image.ifBlank { cached?.image.orEmpty() },
                    summary = fetched.summary.ifBlank { cached?.summary.orEmpty() }
                )
            }
            // A detail page can find a programme that the A–Z service has not indexed yet.
            if (before !== items) {
                val startingItems = before.associateBy { it.id }
                for (discovered in items) {
                    if (discovered.uhd && discovered != startingItems[discovered.id]) {
                        result.putIfAbsent(discovered.id, discovered)
                    }
                }
            }
            publish(result.values.toList(), System.currentTimeMillis())
        }
    }

    private fun publish(next: List<Programme>, time: Long) {
        save(next, time)
        items = next
        updated = time
        next.filter { it.uhd }.forEach { knownUhd.add(it.id) }
        observedWrite = ++writeNumber
    }

    private fun save(shows: List<Programme>, time: Long) {
        val bytes=JSONObject().put("updated",time).put("shows",JSONArray(shows.map { it.json() })).toString().toByteArray()
        val out=file.startWrite()
        try { out.write(bytes); file.finishWrite(out) } catch(e: Exception) { file.failWrite(out); throw e }
    }
    companion object {
        // The app has one catalogue file. Network paging never holds the file's write lock.
        private val writeLock = Any()
        private var writeNumber = 0L
        private val refreshLock = Any()
        fun normal(s: String) = CatalogueSearch.normal(s)
    }
}
