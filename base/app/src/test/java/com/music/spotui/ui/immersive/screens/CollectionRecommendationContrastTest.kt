/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import app.myspoti.api.Album
import app.myspoti.api.ArtistRef
import app.myspoti.engine.R
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.screens.ContextViewModel
import com.music.spotui.ui.viewmodel.PlayerViewModel
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Read the actual text layout in the shared shelf and playlist rows, not just the palette math. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class CollectionRecommendationContrastTest {
    @get:Rule val rule = createComposeRule()

    private fun readable(text: String, ground: Color) {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { get -> assertTrue(get(results)) }
        val ink = results.single().layoutInput.style.color
        assertTrue("Missing text colour: $text", ink != Color.Unspecified)
        val a = ink.compositeOver(ground).luminance()
        val b = ground.luminance()
        val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
        assertTrue("$text on $ground: $ratio", ratio >= 4.5f)
    }

    @Test fun albumAndPlaylistRecommendationsFollowTheParentPageWithoutReopeningIt() {
        val context = RuntimeEnvironment.getApplication()
        val cream = EditorialArtworkColor(Color(0xFFF3E5B9), Color(0xFF141216))
        val navy = EditorialArtworkColor(Color(0xFF102438), Color.White)
        val palette = mutableStateOf(cream)
        val album = Album("spotify:album:fixture", "greedy", listOf(ArtistRef("spotify:artist:a", "Tate McRae")),
            emptyList(), "single", null, 1)
        val song = SongsModel(8822, "Second song", "", "Second artist", "", "content://fixture")
        val page = ContextPageModel("spotify:playlist:fixture", "playlist", "Fixture", "")
        // Preseeded: no catalogue or audio calls. This exercises the actual recommendations builder.
        val vm = ContextViewModel().apply { recs.value = listOf(song) }
        val player = PlayerViewModel()
        rule.setContent {
            val pageColor = palette.value
            val ink = rememberCollectionItemInk(pageColor)
            LazyColumn(Modifier.fillMaxSize().background(pageColor.ground)) {
                item { SimilarAlbumsShelf(listOf(album), ink) { _, _ -> } }
                immersiveRecommended(vm, page, context, player, ink)
            }
        }
        for (fixture in listOf(cream, navy)) {
            rule.runOnIdle { palette.value = fixture }
            listOf(
                context.getString(R.string.more_like_this), album.name, album.artists.single().name,
                context.getString(R.string.recommended_songs),
                context.getString(R.string.recommended_songs_from_name),
                context.getString(R.string.recommended_songs_refresh), song.title, song.singer,
            ).forEach { readable(it, fixture.ground) }
            rule.onNodeWithContentDescription(context.getString(R.string.collection_more_options, album.name)).assertExists()
        }
    }

    @Test fun noSimilarAlbumsDoesNotLeaveAnOrphanHeading() {
        rule.setContent { SimilarAlbumsShelf(emptyList(), null) { _, _ -> } }
        rule.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.more_like_this)).assertDoesNotExist()
    }
}
