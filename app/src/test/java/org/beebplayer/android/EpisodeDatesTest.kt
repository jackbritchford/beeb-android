// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class EpisodeDatesTest {
    @Test fun versionBroadcastAndEpisodeReleaseStayDistinctFromAvailability() {
        val version = JSONObject().put("id", "m0000002").put("kind", "original")
            .put("first_broadcast_date_time", "1997-03-12T00:00:00Z")
            .put("availability", JSONObject().put("start", "2026-05-30T12:00:00Z"))
        val row = JSONObject().put("id", "m0000001").put("title", "Example")
            .put("release_date_time", "2024-07-19T00:00:00Z").put("versions", JSONArray().put(version))
        val episode = Programme.episode(row)
        assertEquals(episode, Programme.restore(episode.json()))
        assertEquals("Released 19 Jul 2024", EpisodeDates.RELEASE.describe(episode, Locale.UK))
        assertEquals("First broadcast 12 Mar 1997", EpisodeDates.BROADCAST.describe(episode, Locale.UK))
        assertEquals("Released 19 Jul 2024   ·   First broadcast 12 Mar 1997", EpisodeDates.BOTH.describe(episode, Locale.UK))
        assertEquals("", EpisodeDates.HIDDEN.describe(episode, Locale.UK))
        version.remove("first_broadcast_date_time")
        assertEquals("", EpisodeDates.BROADCAST.describe(Programme.episode(row), Locale.UK))
    }

    @Test fun missingLegacyMalformedAndMatchingDatesAreHandled() {
        val old = Programme.restore(JSONObject().put("id", "m0000001").put("date", "2024-01-01"))
        assertEquals(EpisodeDates.RELEASE, EpisodeDates.restore("unknown"))
        assertEquals("Released 1 Jan 2024", EpisodeDates.BOTH.describe(old, Locale.UK))
        assertEquals("", EpisodeDates.BOTH.describe(old.copy(date = "unavailable"), Locale.UK))
        assertEquals("Released and first broadcast 1 Jan 2024",
            EpisodeDates.BOTH.describe(old.copy(firstBroadcast = old.date), Locale.UK))
    }
}
