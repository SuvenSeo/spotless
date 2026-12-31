/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperStripTest {
    private fun fits(text: Int, strip: Int, cover: Int, height: Int = cover) = paperStripFits(text, strip, ends = 10, coverWidth = cover, coverHeight = height)

    @Test fun aShelfCoverCarriesAShortWord() = assertTrue(fits(text = 24, strip = 22, cover = 112))

    @Test fun aThumbnailKeepsItsSmallMark() = assertFalse(fits(text = 24, strip = 22, cover = 52))

    @Test fun wordsAreNeverCutToFit() {
        assertFalse(fits(text = 100, strip = 22, cover = 112))
        assertTrue(fits(text = 100, strip = 22, cover = 112, height = 160))
    }

    @Test fun largeTypeThatWouldHideTheCoverIsNotUsed() = assertFalse(fits(text = 48, strip = 36, cover = 112))
}
