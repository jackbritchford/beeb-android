// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.CancellationException

/** Immutable pre-normalised index; called only on the search worker, never the UI thread. */
object CatalogueSearch {
    enum class Order { BEST_MATCH, TITLE_ASC, TITLE_DESC }
    private val marks=Regex("\\p{M}+")
    private val whitespace=Regex("\\s+")
    fun normal(s: String)=marks.replace(Normalizer.normalize(s,Normalizer.Form.NFD),"").lowercase(Locale.ROOT)
    private val apostrophes = Regex("['‘’ʼ]")
    data class Entry(val programme: Programme, val title: String, val searchTitle: String, val searchable: String)
    private fun checkCancelled() { if(Thread.currentThread().isInterrupted)throw CancellationException() }
    fun index(items: List<Programme>): List<Entry> = items.map { programme ->
        checkCancelled()
        val title = normal(programme.title)
        val searchTitle = title.replace(apostrophes, "")
        Entry(programme, title, searchTitle, searchTitle + " " + normal(programme.summary).replace(apostrophes, ""))
    }
    fun search(index: List<Entry>, query: String, order: Order = Order.BEST_MATCH, uhdOnly: Boolean = false, channel: String = ""): List<Programme> {
        val needle=normal(query.trim()).replace(apostrophes, "").trim();if(needle.isEmpty() && channel.isEmpty())return emptyList()
        val words = if (needle.isEmpty()) emptyList() else needle.split(whitespace)
        val matches = index.filter {
            checkCancelled()
            (!uhdOnly || it.programme.uhd) && (channel.isEmpty() || it.programme.channel == channel) && words.all(it.searchable::contains)
        }
        val comparator = when (order) {
            Order.BEST_MATCH -> compareBy<Entry> {
                when {
                    it.searchTitle == needle -> 0
                    it.searchTitle.startsWith(needle) -> 1
                    it.searchTitle.contains(needle) -> 2
                    else -> 3
                }
            }.thenBy { it.title }
            Order.TITLE_ASC -> compareBy { it.title }
            Order.TITLE_DESC -> compareByDescending { it.title }
        }
        return matches.sortedWith(comparator).map { checkCancelled(); it.programme }
    }
}
