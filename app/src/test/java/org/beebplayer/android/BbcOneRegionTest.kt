// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.junit.Assert.*
import org.junit.Test

class BbcOneRegionTest {
    private val london = Channel("bbc_one_london", "BBC One")

    @Test fun installationsWithoutAPreferenceKeepTheBbcLineup() {
        for (value in listOf(null, "", "retired_region")) {
            val region = BbcOneRegion.fromService(value)
            assertSame(london, region.channel(london))
            assertEquals(london.id, region.resolveLink(london.id))
        }
    }

    @Test fun scheduleAndPlaybackUseTheSameServiceAndLeaveOtherChannelsAlone() {
        val other = Channel("bbc_scotland", "BBC Scotland")
        for (region in BbcOneRegion.entries.filterNot { it == BbcOneRegion.DEFAULT }) {
            val id = region.service
            assertSame(region, BbcOneRegion.fromService(id))
            assertEquals(Channel(id, "BBC One ${region.label}"), region.channel(london))
            assertEquals(id, region.resolveLink(london.id))
            assertSame(other, region.channel(other))
            assertEquals(other.id, region.resolveLink(other.id))
            assertEquals("all", region.resolveLink("all"))
        }
    }

    @Test fun oldLauncherCardsFollowSubsequentChangesAndReset() {
        val route = BbcOneRegion.launcherRoute("bbc_one_scotland")
        assertEquals("bbc_one_wales", BbcOneRegion.WALES.resolveLink(route))
        assertEquals(london.id, BbcOneRegion.DEFAULT.resolveLink(route))
        assertEquals("bbc_two_england", BbcOneRegion.launcherRoute("bbc_two_england"))
        assertEquals("bbc_one_yorks", BbcOneRegion.YORKSHIRE.resolveLink(BbcOneRegion.launcherRoute("bbc_one_north_west")))
    }
}
