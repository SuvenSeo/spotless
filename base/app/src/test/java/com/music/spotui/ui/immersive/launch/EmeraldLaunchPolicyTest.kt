package com.music.spotui.ui.immersive.launch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmeraldLaunchPolicyTest {
    private val main = "android.intent.action.MAIN"
    private val launcher = setOf("android.intent.category.LAUNCHER")

    @Test fun admitsFreshLauncherAndUpdaterOpen() {
        assertTrue(EmeraldLaunchPolicy.isFreshEntry(main, launcher, false, false, true))
        assertTrue(EmeraldLaunchPolicy.isFreshEntry(main, null, false, false, true))
        assertTrue(EmeraldLaunchPolicy.isFreshEntry(main, emptySet(), false, false, true))
    }

    @Test fun neverAnimatesDeepLinksRestoredWindowsNonRootOrLeanback() {
        assertFalse(EmeraldLaunchPolicy.isFreshEntry("android.intent.action.VIEW", launcher, true, false, true))
        assertFalse(EmeraldLaunchPolicy.isFreshEntry(main, launcher, true, false, true))
        assertFalse(EmeraldLaunchPolicy.isFreshEntry(main, launcher, false, true, true))
        assertFalse(EmeraldLaunchPolicy.isFreshEntry(main, launcher, false, false, false))
        assertFalse(EmeraldLaunchPolicy.isFreshEntry(main, setOf("android.intent.category.LEANBACK_LAUNCHER"), false, false, true))
    }
    @Test fun disablingLogoSkipsAnOtherwiseEligibleColdLaunch() {
        assertFalse(EmeraldLaunchPolicy.isFreshEntry(main, launcher, false, false, true, logoEnabled = false))
        assertTrue(EmeraldLaunchPolicy.isFreshEntry(main, launcher, false, false, true, logoEnabled = true))
        assertFalse(EmeraldLaunchPolicy.isFreshEntry(main, launcher, true, false, true, logoEnabled = true))
    }

    @Test fun playsOnTheFirstLaunchAndAfterAnUpdateOnly() {
        assertTrue(EmeraldLaunchPolicy.isNewVersion(playedFor = 0, current = 17500))
        assertTrue(EmeraldLaunchPolicy.isNewVersion(playedFor = 17100, current = 17500))
        assertFalse(EmeraldLaunchPolicy.isNewVersion(playedFor = 17500, current = 17500))
    }
}
