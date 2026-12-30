/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti

import org.junit.Assert.assertEquals
import org.junit.Test

class StartupPresentationTest {
    @Test fun welcomeAndTvDoNotReadPhoneSetup() {
        fun unexpected(): Boolean = error("phone preferences were read before they were needed")
        assertEquals(StartupPresentation(false, true), StartupPresentation.read(false, false, ::unexpected, ::unexpected))
        assertEquals(StartupPresentation(false, true), StartupPresentation.read(true, true, ::unexpected, ::unexpected))
    }

    @Test fun signedInPhoneReadsEachDecisionOnceIncludingAfterWelcome() {
        var setupReads = 0
        var offerReads = 0
        fun load(signedIn: Boolean) = StartupPresentation.read(signedIn, false, { setupReads++; true }, { offerReads++; false })
        assertEquals(StartupPresentation(false, true), load(false))
        assertEquals(StartupPresentation(true, false), load(true))
        assertEquals(1, setupReads)
        assertEquals(1, offerReads)
    }
}
