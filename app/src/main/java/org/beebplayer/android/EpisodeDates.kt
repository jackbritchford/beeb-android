// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class EpisodeDates(val label: String) {
    RELEASE("Release date"), BROADCAST("First broadcast"), BOTH("Both dates"), HIDDEN("Hide dates");

    fun describe(episode: Programme, locale: Locale): String {
        val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        fun display(value: String) = runCatching { LocalDate.parse(value.take(10)).format(formatter) }.getOrNull()
        val release = display(episode.date)
        val broadcast = display(episode.firstBroadcast)
        if (this == BOTH && release != null && release == broadcast) return "Released and first broadcast $release"
        return listOfNotNull(
            release?.takeIf { this == RELEASE || this == BOTH }?.let { "Released $it" },
            broadcast?.takeIf { this == BROADCAST || this == BOTH }?.let { "First broadcast $it" }
        ).joinToString("   ·   ")
    }

    companion object {
        fun restore(value: String?) = entries.firstOrNull { it.name == value } ?: RELEASE
    }
}
