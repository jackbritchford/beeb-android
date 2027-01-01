// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeListingTest {
    private val episodes = listOf(
        Programme("a", "Show", series = "Series 2", date = "2023-02-01T10:00:00Z"),
        Programme("b", "Show", series = "Series 2", date = "2024-02-30"),
        Programme("c", "Show", series = "Series 10", date = "2024-02-29"),
        Programme("d", "Show", series = "Christmas"),
        Programme("e", "Show", series = "Christmas", date = "2024-02-29")
    )

    @Test fun groupedPreservesNamedCollectionsAndGaps() {
        val groups = episodeGroups(episodes, false)
        assertEquals(listOf("Series 2", "Series 10", "Christmas"), groups.keys.toList())
        assertEquals(episodes, groups.values.flatten())
    }

    @Test fun flatKeepsTiesAndUnknownDatesStableWithoutChangingPlayback() {
        val flat = episodeGroups(episodes, true).values.single()
        assertEquals("ceabd", flat.joinToString("") { it.id })
        assertEquals("abcde", episodes.joinToString("") { it.id })
        assertEquals(emptyMap<String, List<Programme>>(), episodeGroups(emptyList(), true))
    }

    @Test fun sortsAcrossPageBoundaries() {
        val longRun = List(61) { Programme(it.toString(), "Show") } + episodes.last()
        assertEquals("e", episodeGroups(longRun, true).values.single().first().id)
    }
}
