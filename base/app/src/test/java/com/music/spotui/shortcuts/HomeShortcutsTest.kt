package com.music.spotui.shortcuts

import com.music.spotui.ui.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShortcutsTest {

    @Test fun allThreeShortcutsInTheOrderTheyAreShown() {
        val specs = HomeShortcuts.build(HomeShortcuts.Playlist("pl1", "Evening"), liked = true, downloads = 3)
        assertEquals(listOf("resume", "liked", "downloads"), specs.map { it.id })
        assertEquals("playlist/pl1?name=Evening", specs[0].route)
        assertEquals(Routes.Liked.route, specs[1].route)
        assertEquals(Routes.Downloads.route, specs[2].route)
    }

    @Test fun whatDoesNotExistIsLeftOut() {
        assertEquals(emptyList<HomeShortcuts.Spec>(), HomeShortcuts.build(null, liked = false, downloads = 0))
        assertEquals(listOf("liked"), HomeShortcuts.build(null, liked = true, downloads = 0).map { it.id })
        assertEquals(listOf("downloads"), HomeShortcuts.build(null, liked = false, downloads = 1).map { it.id })
    }

    @Test fun aPlaylistWithoutANameStillSaysWhatItIs() {
        val spec = HomeShortcuts.build(HomeShortcuts.Playlist("pl1", ""), liked = false, downloads = 0).single()
        assertEquals("Resume playlist", spec.longLabel)
    }

    @Test fun theResumeShortcutComesFirstAndOnlyOnce() {
        val specs = HomeShortcuts.build(HomeShortcuts.Playlist("pl1", "Mix"), liked = true, downloads = 2)
        assertEquals(1, specs.count { it.route.startsWith("playlist/") })
        assertTrue(specs[0].longLabel.startsWith("Resume "))
    }

    @Test fun downloadsSayHowManyThereAre() {
        val spec = HomeShortcuts.build(null, liked = false, downloads = 12).single()
        assertEquals("Downloads (12)", spec.longLabel)
    }

    @Test fun theyAreSaidInTheAppsLanguage() {
        val french = HomeShortcuts.Words("Reprendre la playlist", "Reprendre %1\$s", "Titres lik\u00e9s", "T\u00e9l\u00e9chargements", "Rechercher")
        val specs = HomeShortcuts.build(HomeShortcuts.Playlist("pl1", "Soir"), liked = true, downloads = 2, search = true, words = french)
        assertEquals("Reprendre Soir", specs[0].longLabel)
        assertEquals(listOf("resume", "liked", "downloads", "search"), specs.map { it.id })
        assertEquals("T\u00e9l\u00e9chargements (2)", specs[2].longLabel)
    }
}
