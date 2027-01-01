// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ChannelScheduleTest {
    private val channel = Channel("bbc_test", "Test TV")
    private val boundary = Instant.parse("2027-01-01T12:00:00Z")

    private fun broadcast(title: String, start: Long, end: Long, blanked: Boolean = false) = JSONObject()
        .put("scheduled_start", boundary.plusSeconds(start).toString())
        .put("scheduled_end", boundary.plusSeconds(end).toString())
        .put("blanked", blanked)
        .put("episode", JSONObject().put("title", title))

    @Test fun exactHandoverUsesTheNewProgrammeAndItsActualSuccessor() {
        val future = broadcast("Later", 60, 120)
        val current = broadcast("Now", 0, 60)
        val previous = broadcast("Earlier", -60, 0)
        val schedule = listOf(future, JSONObject(), previous, current)
        val result = ChannelSchedule.apply(channel, schedule, boundary)
        assertEquals("Now", result.title)
        assertEquals(UpcomingBroadcast("Later", boundary.plusSeconds(60)), result.next)
        assertEquals("Now", ChannelSchedule.apply(channel, schedule, boundary.minusSeconds(1)).next?.title)
    }

    @Test fun unavailableSlotDoesNotAdvertiseALaterProgrammeAsTheImmediateSuccessor() {
        val hidden = broadcast("Hidden", 0, 60, blanked = true)
        val later = broadcast("Later", 60, 120)
        assertEquals(channel, ChannelSchedule.apply(channel, listOf(hidden, later), boundary.minusSeconds(1)))
        assertEquals(channel.name, ChannelSchedule.apply(channel, listOf(hidden, later), boundary).title)
        assertEquals(channel, ChannelSchedule.apply(channel, listOf(later), boundary.plusSeconds(120)))
    }
}
