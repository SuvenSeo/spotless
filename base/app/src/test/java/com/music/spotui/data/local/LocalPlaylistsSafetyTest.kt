/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.local

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalPlaylistsSafetyTest {
    @get:Rule val files = TemporaryFolder()

    private fun list(id: String) = LocalPlaylist(id, id, emptyList(), 42L)
    private fun key(p: LocalPlaylist) = { state: LocalPlaylistSnapshot -> state.copy(playlists = state.playlists + (p.id to p)) }

    @Test fun unsupportedVersionCannotBeReplacedByAnEdit() {
        val file = File(files.root, "local_playlists.json")
        val first = LocalPlaylistFile(file).update(key(list("Existing")))
        val valid = file.readText()
        val later = valid.replace("\"version\":1", "\"version\":2")
        assertNotEquals(valid, later)
        file.writeText(later)
        assertThrows(IllegalArgumentException::class.java) { LocalPlaylistFile(file).update(key(list("New"))) }
        assertEquals(later, file.readText())
        file.writeText(valid)
        assertEquals(first, LocalPlaylistFile(file).load())
    }

    @Test fun malformedLaterRowCannotPartiallyReplaceSavedLists() {
        val file = File(files.root, "local_playlists.json")
        val damaged = """{"version":1,"playlists":[{"id":"good","name":"Kept","items":[]},{"name":"Bad"}],"additions":{}}"""
        file.writeText(damaged)
        var writes = 0
        val state = LocalPlaylistFile(file) { _, _ -> writes++ }
        assertThrows(org.json.JSONException::class.java) { state.update(key(list("New"))) }
        assertEquals(0, writes)
        assertEquals(damaged, file.readText())
    }

    @Test fun aFailedReplacementLeavesTheCommittedViewAndBytes() {
        val file = File(files.root, "local_playlists.json")
        val first = LocalPlaylistFile(file).update(key(list("Existing")))
        val original = file.readBytes()
        val failing = LocalPlaylistFile(file) { _, _ -> throw IOException("disk full") }
        assertThrows(IOException::class.java) { failing.update(key(list("Second"))) }
        assertEquals(first, failing.load())
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun orderedSuccessfulEditsAreCompleteAtReopen() {
        val file = File(files.root, "local_playlists.json")
        val work = LocalPlaylistFile(file)
        val track = LocalItem("a", "content://test/audio", "Track", "Artist", "Album", 40L, "")
        work.update(key(list("First")))
        work.update(key(list("Second").copy(items = listOf(track, track.copy(key = "b")))))
        val reread = LocalPlaylistFile(file).load()
        assertEquals(listOf("First", "Second"), reread.playlists.keys.toList())
        assertEquals(listOf("a", "b"), reread.playlists["Second"]?.items?.map { it.key })
    }

    @Test fun interruptedFormerReplacementCanReadTheOldCopy() {
        val file = File(files.root, "local_playlists.json")
        LocalPlaylistFile(file).update(key(list("Existing")))
        val old = File(files.root, "local_playlists.json.old")
        assertTrue(file.renameTo(old))
        val original = old.readBytes()
        val resumed = LocalPlaylistFile(file)
        assertEquals(listOf("Existing"), resumed.load().playlists.keys.toList())
        resumed.update(key(list("New")))
        assertEquals(listOf("Existing", "New"), LocalPlaylistFile(file).load().playlists.keys.toList())
        assertArrayEquals(original, old.readBytes())
    }
}
