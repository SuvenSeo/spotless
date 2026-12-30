package com.music.spotui.radio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioSelectionTest {
    private val a = RadioStation(
        stationUuid = "a", name = "A", streamUrl = "https://example.org/a", homepage = "",
        favicon = "", tags = emptyList(), country = "", countryCode = "", language = "",
        codec = "MP3", bitrateKbps = 128, votes = 0, clickCount = 0, lastCheckOk = true,
    )
    private val b = a.copy(stationUuid = "b", streamUrl = "https://example.org/b")
    private val moved = a.copy(streamUrl = "https://example.org/new")

    @Test fun lateResponseCannotOverwriteANewerStationOrAReplayOfTheOriginal() {
        val selection = RadioSelection()
        selection.select(a)
        val old = checkNotNull(selection.current)
        selection.select(b)
        assertFalse(selection.move(old, moved))
        assertSame(b, selection.current?.station)
        selection.select(a)
        assertFalse(selection.current === old)
        assertFalse(selection.move(old, moved))
        assertSame(a, selection.current?.station)
        selection.select(null)
        assertFalse(selection.move(old, moved))
        assertNull(selection.current)
    }

    @Test fun onlyARealMoveOfTheActiveStationChangesItsAddressAndInvalidatesOldRetries() {
        val selection = RadioSelection()
        selection.select(a)
        val request = checkNotNull(selection.current)
        assertFalse(selection.move(request, b))
        assertFalse(selection.move(request, a))
        assertFalse(selection.move(request, a.copy(streamUrl = "")))
        assertSame(request, selection.current)
        assertTrue(selection.move(request, moved))
        assertSame(moved, selection.current?.station)
        assertFalse(selection.current === request)
        assertFalse(selection.move(request, a))
    }
}
