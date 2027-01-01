// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueWatchingTest {
    private val first = Programme("m0000001", "Fixture", showId = "m0000000")
    private val second = first.copy(id = "m0000002")
    private val progress = Progress(first, second, 20_000, 60_000, false, 1)

    @Test fun resumeKeepsTheFollowingEpisode() {
        assertEquals(first, progress.target)
        assertEquals(second, progress.nextAfterTarget)
    }

    @Test fun upNextNeedsANewSuccessorLookup() {
        val record = progress.copy(completed = true)
        assertEquals(second, record.target)
        assertNull(record.nextAfterTarget)
        assertNull(record.copy(next = null).target)
    }

    @Test fun previouslySavedSelfReferenceCannotRestartPlayback() {
        val record = progress.copy(next = first.copy(subtitle = "Old title"))
        assertEquals(first, record.target)
        assertNull(record.nextAfterTarget)
        assertNull(record.copy(completed = true).target)
    }
}
