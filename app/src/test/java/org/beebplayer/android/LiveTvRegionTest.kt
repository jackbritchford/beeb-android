// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.junit.Assert.*
import org.junit.Test

class LiveTvRegionTest {
    private val london = Channel("bbc_one_london", "BBC One")

    @Test fun installationsWithoutAPreferenceKeepTheBbcLineup() {
        for (value in listOf(null, "", "retired_region")) {
            val region = LiveTvRegion.fromService(value)
            assertSame(london, region.channel(london))
            assertEquals(london.id, region.resolveLink(london.id))
        }
    }

    @Test fun scheduleAndPlaybackUseTheSameServiceAndLeaveOtherChannelsAlone() {
        val other = Channel("bbc_scotland", "BBC Scotland")
        for (region in LiveTvRegion.entries.filterNot { it == LiveTvRegion.DEFAULT }) {
            val id = region.service
            assertSame(region, LiveTvRegion.fromService(id))
            assertEquals(Channel(id, "BBC One ${region.label}"), region.channel(london))
            assertEquals(id, region.resolveLink(london.id))
            assertSame(other, region.channel(other))
            assertEquals(other.id, region.resolveLink(other.id))
            assertEquals("all", region.resolveLink("all"))
        }
    }

    @Test fun regionalBbcTwoSchedulesAndLauncherCardsFollowTheSelectedNation() {
        val two = Channel("bbc_two_england", "BBC Two")
        val variants = mapOf(LiveTvRegion.WALES to "bbc_two_wales_digital",
            LiveTvRegion.NORTHERN_IRELAND to "bbc_two_northern_ireland_digital")
        for (region in LiveTvRegion.entries) {
            val expected = variants[region] ?: two.id
            assertEquals(expected, region.channel(two).id)
            assertEquals(expected, region.resolveLink(two.id))
            assertEquals(expected, region.resolveLink("bbc_two"))
        }
        for ((region, service) in variants) {
            assertEquals("BBC Two ${region.label}", region.channel(two).name)
            assertEquals("bbc_two", LiveTvRegion.launcherRoute(service))
        }
    }

    @Test fun oldLauncherCardsFollowSubsequentChangesAndReset() {
        val route = LiveTvRegion.launcherRoute("bbc_one_scotland")
        assertEquals("bbc_one_wales", LiveTvRegion.WALES.resolveLink(route))
        assertEquals(london.id, LiveTvRegion.DEFAULT.resolveLink(route))
        assertEquals("bbc_two_england", LiveTvRegion.launcherRoute("bbc_two_england"))
        assertEquals("bbc_one_yorks", LiveTvRegion.YORKSHIRE.resolveLink(LiveTvRegion.launcherRoute("bbc_one_north_west")))
    }
}
