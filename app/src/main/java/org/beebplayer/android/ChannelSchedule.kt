// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeParseException

data class UpcomingBroadcast(val title: String, val start: Instant)

internal object ChannelSchedule {
    private data class Broadcast(val start: Instant, val end: Instant, val episode: JSONObject?)

    fun apply(channel: Channel, broadcasts: List<JSONObject>, now: Instant): Channel {
        val schedule = broadcasts.mapNotNull { entry ->
            try {
                val start = Instant.parse(entry.text("scheduled_start"))
                val end = Instant.parse(entry.text("scheduled_end"))
                if (end <= start) null else Broadcast(start, end,
                    entry.optJSONObject("episode")?.takeUnless { entry.optBoolean("blanked") })
            } catch (_: DateTimeParseException) {
                null
            }
        }.sortedBy { it.start }
        val current = schedule.lastOrNull { it.start <= now && now < it.end }
        val next = schedule.firstOrNull { it.start > now && (current == null || it.start >= current.end) }
        val nextTitle = next?.episode?.text("title").orEmpty()
        return channel.copy(
            title = current?.episode?.text("title").orEmpty().ifBlank { channel.name },
            image = artwork(current?.episode?.optJSONObject("images")),
            next = if (next != null && nextTitle.isNotBlank()) UpcomingBroadcast(nextTitle, next.start) else null
        )
    }
}
