package app.myspoti.extensions

import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

class CuratedMarketTest {
    @Test fun selectsExactBundledVersionOnly() {
        val nord = CuratedMarket.palettes.first()
        assertEquals(nord, CuratedMarket.resolve(nord.key))
        assertNull(CuratedMarket.resolve(nord.id))
        assertNull(CuratedMarket.resolve("${nord.id}@1000"))
        val base = CuratedMarket.Selection()
        assertEquals(base, base.apply(nord.copy(dark = nord.dark.copy(accent = 0L))))
        assertEquals(base, base.apply(nord.copy(version = 1000)))
    }

    @Test fun applyUndoIsOneShotAndMayReturnToDefault() {
        val nord = CuratedMarket.palettes.first()
        val catppuccin = CuratedMarket.palettes.single { it.name == "Catppuccin" }
        val base = CuratedMarket.Selection()
        val picked = base.apply(nord)
        assertEquals(nord.key, picked.current)
        assertTrue(picked.canUndo)
        assertEquals(base, picked.undo())
        val changed = picked.apply(catppuccin)
        assertEquals(nord.key, changed.undo().current)
        assertFalse(changed.undo().canUndo)
        assertEquals(changed.undo(), changed.undo().undo())
        assertNull(changed.restore().current)
        assertEquals(catppuccin.key, changed.restore().undo().current)
    }

    @Test fun bundledAccentPairsHaveClearTextOnStockPages() {
        fun l(argb: Long): Double {
            fun lin(offset: Int): Double {
                val x = (argb shr offset and 255L) / 255.0
                return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
        }
        fun ratio(left: Long, right: Long): Double {
            val a = l(left) + 0.05
            val b = l(right) + 0.05
            return maxOf(a, b) / minOf(a, b)
        }
        for (p in CuratedMarket.palettes) {
            assertTrue(p.name + " on classic background", ratio(p.dark.accent, 0xFF121212) >= 4.5)
            assertTrue(p.name + " on immersive light background", ratio(p.light.accent, 0xFFF7F7FA) >= 4.5)
            for (background in listOf(p.dark.background, p.dark.surface)) {
                assertTrue(p.name + " dark ink pair", ratio(0xFFFFFFFF, background) >= 4.5)
                assertTrue(p.name + " dark accent pair", ratio(p.dark.accent, background) >= 4.5)
            }
            for (background in listOf(p.light.background, p.light.surface)) {
                assertTrue(p.name + " light ink pair", ratio(0xFF0B0B0C, background) >= 4.5)
                assertTrue(p.name + " light accent pair", ratio(p.light.accent, background) >= 4.5)
            }
        }
    }

    @Test fun occurrenceTimingDoesNotDeduplicateOrImpute() {
        val lengths = listOf(2000, 6000, 2000, 0)
        assertEquals(CuratedQueueTime.Length(10000L, 1, 4), CuratedQueueTime.length(lengths))
        assertEquals(CuratedQueueTime.Length(0L, 0, 0), CuratedQueueTime.length(emptyList()))
        assertEquals(CuratedQueueTime.Length(0L, 2, 2), CuratedQueueTime.length(listOf(0, -1)))
        assertEquals(CuratedQueueTime.Length(4294967294L, 0, 2), CuratedQueueTime.length(listOf(Int.MAX_VALUE, Int.MAX_VALUE)))
    }
    @Test fun removingPresetDoesNotLeaveAnUndoReference() {
        val nord = CuratedMarket.palettes[0]
        val catppuccin = CuratedMarket.palettes[1]
        val previous = CuratedMarket.Selection().apply(nord).apply(catppuccin)
        assertEquals(CuratedMarket.Selection(catppuccin.key), previous.without(nord.key))
        assertEquals(CuratedMarket.Selection(), previous.without(catppuccin.key))
    }

}
