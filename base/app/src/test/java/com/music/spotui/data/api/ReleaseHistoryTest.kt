/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseHistoryTest {
    private val history = """
        ## 15.0.6
        Future
        ## 15.0.3
        Fluid Motion
        ## 15.0.1
        Aperture
        ## 15.0.4-beta.1
        Beta only
        ## 15.0.2
        Home layout
        ## 15.0.2
        Duplicate
        ## 15.0.4
        Ignored packaged copy of target
        ## 15.0.0
        Old unrelated notes
    """.trimIndent()

    @Test fun jumpUsesExactOfferedNotesAndIncludesOnlySkippedStableReleases() {
        val summary = checkNotNull(ReleaseHistory.view("15.0.4", "Exact body", "15.0.1", history))
        assertEquals("15.0.1", summary.since)
        assertEquals(
            listOf(VersionNotes("15.0.4", "Exact body"), VersionNotes("15.0.3", "Fluid Motion"), VersionNotes("15.0.2", "Home layout")),
            summary.sections,
        )
    }

    @Test fun unknownOrTruncatedPriorVersionNeverClaimsACompleteRange() {
        val fresh = checkNotNull(ReleaseHistory.view("15.0.4", "Latest", null, history))
        assertNull(fresh.since)
        assertEquals("15.0.4", fresh.sections.first().version)
        assertNull(checkNotNull(ReleaseHistory.view("15.0.4", "Latest", "14.0.1", history)).since)
        assertNull(ReleaseHistory.view("15.0.4", "Latest", "15.0.3", history))
        assertNull(ReleaseHistory.view("15.0.4-beta.1", "Beta", null, history))
        assertNull(ReleaseHistory.view("15.0.4", "Latest", null, "x".repeat(30_001)))
    }

    @Test fun markerIsBackwardCompatibleAndIncompletePayloadFallsBackToSingleRelease() {
        val body = "Current intro\n\n**Full Changelog**\n\n${ReleaseHistory.BEGIN}\n$history\n${ReleaseHistory.END}"
        assertEquals("Current intro", UpdateChecker.cleanNotes(body))
        assertEquals(history, ReleaseHistory.payload(body))
        assertEquals("", ReleaseHistory.payload(body.removeSuffix(ReleaseHistory.END)))
    }
}
