package com.music.spotui.ui.immersive.pages

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.ask.AskClause
import com.music.spotui.data.ask.AskLibrary
import com.music.spotui.data.ask.AskQuery
import com.music.spotui.data.ask.AskTrack
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.pinnedBelowTopBar
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveLargeTitle
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Words carried over from the Library's own search, taken once when the page opens. */
internal var askLibrarySeed: String = ""

/**
 * "Ask your library": questions about the songs this phone already holds — by artist, a year, a
 * length, what has not been played for a while, or a half-remembered lyric — answered from the
 * index [AskLibrary] builds off the library caches, with no network needed. Results are the
 * look's own song rows: a tap plays, a long press opens the usual song menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImmersiveAskLibraryScreen(navController: NavController) {
    val session by com.music.spotui.data.index.LibraryIndex.ready.collectAsState()
    // Discard old search results, text, menus and scroll position together on an account change.
    key(session) { AskLibraryContent(navController) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AskLibraryContent(navController: NavController) {
    val context = LocalContext.current
    val status by AskLibrary.status.collectAsState()
    val index by AskLibrary.tracks.collectAsState()
    val liveHistory by com.music.spotui.data.index.LibraryIndex.items.collectAsState()
    // Saved: the seed is used up at once, and Back from a song's artist came to an empty page.
    var text by rememberSaveable { mutableStateOf(askLibrarySeed.also { askLibrarySeed = "" }) }
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }

    LaunchedEffect(Unit) { AskLibrary.ensureBuilt() }

    val parsed = remember(text) { AskLibrary.parse(text) }
    // Parsing and ranking happen off the main thread: 5,000 songs can take a moment, and the field
    // must keep up with the finger.
    val results by produceState(emptyList<AskTrack>(), text, index, liveHistory) {
        value = if (text.isBlank()) emptyList()
        else withContext(Dispatchers.Default) { AskLibrary.search(text) }
    }

    val listState = rememberLazyListState()
    val title = stringResource(R.string.ask_library_title)
    val currentId = Graph.currentSongState.songId.value
    val playing = Graph.currentSongState.playingState.value
    val understood = remember(parsed) { describeQuery(context, parsed) }
    val examples = listOf(
        stringResource(R.string.ask_library_example_artist),
        stringResource(R.string.ask_library_example_lyric),
        stringResource(R.string.ask_library_example_year),
        stringResource(R.string.ask_library_example_forgotten),
        stringResource(R.string.ask_library_example_most),
    )
    val play: (AskTrack) -> Unit = { track ->
        SongPlayer.playSong(track.uri, context, songs = listOf(track.toSong()), alone = true)
    }

    ImmersivePageFrame {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        ) {
            immersiveLargeTitle(title)
            stickyHeader(key = "ask:field") {
                ImersiveField(text, Modifier.pinnedBelowTopBar(listState, "ask:field")) { text = it }
            }

            if (text.isBlank()) {
                item(key = "ask:intro") {
                    Text(
                        stringResource(R.string.ask_library_intro),
                        style = Immersive.Subhead.copy(color = Immersive.TextSecondary),
                        modifier = Modifier.padding(horizontal = Immersive.Gutter + 6.dp).padding(top = 10.dp),
                    )
                }
                immersiveGroup("ask:examples", headerRes = R.string.ask_library_examples_header,
                    footerRes = R.string.ask_library_examples_footer) {
                    examples.forEach { example ->
                        row {
                            ImmersiveGroupRow(
                                title = example,
                                icon = Icons.Rounded.Search,
                                chevron = true,
                                onClick = { text = example },
                            )
                        }
                    }
                }
                item(key = "ask:index") { IndexNote(status, index.size, onRebuild = { AskLibrary.ensureBuilt(force = true) }) }
            } else {
                if (status.running) {
                    item(key = "ask:progress") { IndexProgress(status) }
                }
                if (parsed.hasWords()) {
                    item(key = "ask:understood") {
                        Text(
                            stringResource(R.string.ask_library_understood, understood),
                            style = Immersive.Caption.copy(color = Immersive.TextTertiary),
                            modifier = Modifier.padding(horizontal = Immersive.Gutter + 6.dp).padding(top = 10.dp, bottom = 2.dp),
                        )
                    }
                }
                when {
                    results.isEmpty() && !status.running -> item(key = "ask:empty") {
                        ImmersiveMessageState(
                            message = stringResource(R.string.ask_library_no_results),
                            actionLabel = if (status.phase == AskLibrary.Phase.FAILED) stringResource(R.string.home_retry) else null,
                            onAction = if (status.phase == AskLibrary.Phase.FAILED) ({ AskLibrary.ensureBuilt(force = true) }) else null,
                        )
                    }
                    results.isNotEmpty() -> {
                        item(key = "ask:count", contentType = "section-header") {
                            SectionHeader(stringResource(R.string.ask_library_results_count, results.size))
                        }
                        // The question kept as a shelf that answers itself again every day.
                        item(key = "ask:keep", contentType = "ask:keep") {
                            KeepAsMixRow { openMixFor(navController, text) }
                        }
                        items(results, key = { "ask:${it.key}" }, contentType = { "ask:row" }) { track ->
                            val song = remember(track) { track.toSong() }
                            val current = song.id == currentId
                            ImmersiveSongRow(
                                song = song,
                                playing = current && playing,
                                current = current,
                                onClick = { play(track) },
                                onMore = { menuSong = song },
                            )
                        }
                    }
                    else -> item(key = "ask:none") {
                        Column(Modifier.fillMaxWidth().padding(top = 56.dp)) {
                            Text(
                                stringResource(R.string.ask_library_index_reading),
                                style = Immersive.Body.copy(color = Immersive.TextSecondary),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
        ImmersiveTopBar(title = title, listState = listState, onBack = { navController.navigateUp() })
    }

    menuSong?.let { song ->
        ImmersiveSongOptionsSheet(song = song, navController = navController, context = context, onDismiss = { menuSong = null })
    }
}

/** The field, sticky under the title: it keeps what was typed across a return to the page. */
@Composable
private fun ImersiveField(text: String, modifier: Modifier, onText: (String) -> Unit) {
    Column(modifier.fillMaxWidth().background(Immersive.Page).padding(top = 4.dp, bottom = 6.dp)) {
        ImmersiveSearchField(
            query = text,
            onQueryChange = onText,
            onSubmit = { },
            placeholder = stringResource(R.string.ask_library_hint),
            modifier = Modifier.padding(horizontal = Immersive.Gutter),
        )
    }
}

@Composable
private fun IndexProgress(status: AskLibrary.Status) {
    val label = when (status.phase) {
        AskLibrary.Phase.PLAYLISTS -> stringResource(R.string.ask_library_index_playlists, status.done, status.total)
        AskLibrary.Phase.LYRICS -> stringResource(R.string.ask_library_index_lyrics, status.done, status.total)
        else -> stringResource(R.string.ask_library_index_reading)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 10.dp)) {
        Text(label, style = Immersive.Caption.copy(color = Immersive.TextSecondary))
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { if (status.running) status.progress else 0f },
            modifier = Modifier.fillMaxWidth(),
            color = Immersive.Accent,
            trackColor = Immersive.Separator,
            drawStopIndicator = {},
        )
    }
}

/** The state of the index in a line, with a rebuild when it is not what the user expects. */
@Composable
private fun IndexNote(status: AskLibrary.Status, songs: Int, onRebuild: () -> Unit) {
    val line = when {
        status.phase == AskLibrary.Phase.FAILED -> stringResource(R.string.browse_ask_failed)
        status.running -> stringResource(R.string.ask_library_index_reading)
        songs == 0 -> stringResource(R.string.ask_library_index_empty)
        else -> stringResource(R.string.ask_library_index_summary, songs, status.lyrics)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter + 6.dp).padding(top = 12.dp)) {
        Text(line, style = Immersive.Caption.copy(color = Immersive.TextTertiary))
        if (!status.running) {
            Spacer(Modifier.height(8.dp))
            com.music.spotui.ui.immersive.components.ImmersiveButton(
                text = stringResource(R.string.ask_library_refresh),
                onClick = onRebuild,
                filled = false,
            )
        }
    }
}

/** The question read back in the app's own words, clause by clause. */
internal fun describeQuery(context: android.content.Context, query: AskQuery): String {
    fun clause(c: AskClause): String = when (c) {
        is AskClause.Artist -> context.getString(R.string.ask_library_clause_artist, c.text)
        is AskClause.Year -> context.getString(R.string.ask_library_clause_year, c.year)
        is AskClause.LongerThan -> context.getString(R.string.ask_library_clause_longer, (c.ms / 60_000).toInt())
        is AskClause.ShorterThan -> context.getString(R.string.ask_library_clause_shorter, (c.ms / 60_000).toInt())
        is AskClause.NotPlayedSince -> context.getString(R.string.ask_library_clause_not_played)
        is AskClause.Lyric -> context.getString(R.string.ask_library_clause_lyric, c.text)
        is AskClause.Text -> c.text
    }
    val and = " " + context.getString(R.string.ask_library_join_and) + " "
    val or = " " + context.getString(R.string.ask_library_join_or) + " "
    return query.groups
        .filter { it.isNotEmpty() }
        .joinToString(or) { group -> group.joinToString(and) { clause(it) } }
}

/** Whether the question understood more than plain words (then it is worth saying what). */
private fun AskQuery.hasWords(): Boolean =
    clauses.any { it !is AskClause.Text }
