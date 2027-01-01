// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import java.time.LocalDate
import java.time.format.DateTimeParseException

internal fun episodeGroups(episodes: List<Programme>, latestFirst: Boolean): Map<String, List<Programme>> {
    if (!latestFirst || episodes.isEmpty()) return episodes.groupBy { it.series }

    // Sort a display copy only. Up next still follows the programme's playback order.
    val dated = episodes.map { episode ->
        val date = try {
            LocalDate.parse(episode.date.take(10))
        } catch (_: DateTimeParseException) {
            null
        }
        episode to date
    }
    return mapOf("Episodes" to dated.sortedByDescending { it.second }.map { it.first })
}
