/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data

import org.junit.Assert.*
import org.junit.Test

class AppLanguageCoverageTest {
    @Test fun defaultEnglishIsCompleteEvenWithRegionalOverlay() {
        assertEquals(100, AppLanguage.coverage(AppLanguage.SYSTEM))
        assertEquals(100, AppLanguage.coverage("en"))
        assertEquals(100, AppLanguage.coverage("en-GB"))
        assertEquals(100, AppLanguage.coverage("en-AU"))
    }

    @Test fun traditionalChineseCoverageDoesNotBorrowSimplifiedCoverage() {
        val tc = AppLanguage.coverage("zh-TW")
        assertTrue(tc in 1 until AppLanguage.coverage("zh"))
        assertTrue(AppLanguage.coverage("zh-HK") in 1 until AppLanguage.coverage("zh"))
        assertEquals(0, AppLanguage.coverage("zh-XX"))
    }
}
