package com.music.spotui.ui.immersive.sheets

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Haptics
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.AddToPlaylistSheet
import com.music.spotui.ui.components.CreditsSheet
import com.music.spotui.ui.components.DownloadBadge
import com.music.spotui.ui.components.SavedInSheet
import com.music.spotui.ui.components.ShareTarget
import com.music.spotui.ui.immersive.sheets.ImmersiveSleepTimerSheet as SleepTimerSheet
import com.music.spotui.ui.components.SpeedSheet
import com.music.spotui.ui.components.SpotifyCode
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.data.history.ReceiptKind
import com.music.spotui.data.history.ReceiptSubject
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.receiptRoute
import kotlinx.coroutines.launch

/**
 * The track menu of the Immersive look: the same actions as the Classic
 * [com.music.spotui.ui.components.SongOptionsSheet] (it calls the same player, offline and
 * extension code), the four done most first and the rest in groups, drawn with the Immersive sheet kit and wearing the song's cover colours.
 * The pickers behind a row (playlists, sleep timer, credits, speed) are the shared sheets.
 */
@Composable
fun ImmersiveSongOptionsSheet(
    song: SongsModel,
    navController: NavController,
    context: Context,
    onDismiss: () -> Unit,
    nowPlaying: Boolean = false,
    onOpenQueue: (() -> Unit)? = null,
    /** The player's lyrics, where its round lyrics button no longer stands (see PlayerButtonsPref). */
    onOpenLyrics: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    currentPlaylistId: String? = null,
    /** The player's lyrics panel is open: the translation row works on the lyrics it shows. */
    lyricsOpen: Boolean = false,
) {
    ImmersiveSongOptionsSheetCore(
        song = song,
        navigate = { route -> navController.navigate(route) },
        context = context,
        onDismiss = onDismiss,
        nowPlaying = nowPlaying,
        onOpenQueue = onOpenQueue,
        onOpenLyrics = onOpenLyrics,
        onRemoveFromPlaylist = onRemoveFromPlaylist,
        currentPlaylistId = currentPlaylistId,
        lyricsOpen = lyricsOpen,
    )
}

/**
 * The same menu where there is no NavController to hand it — the queue, drawn inside the player,
 * opens it with the app's own route channel (see [com.music.spotui.shortcuts.HomeShortcuts]).
 */
@Composable
internal fun ImmersiveSongOptionsSheetCore(
    song: SongsModel,
    navigate: (route: String) -> Unit,
    context: Context,
    onDismiss: () -> Unit,
    nowPlaying: Boolean = false,
    onOpenQueue: (() -> Unit)? = null,
    onOpenLyrics: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    currentPlaylistId: String? = null,
    lyricsOpen: Boolean = false,
) {
    val playerViewModel: com.music.spotui.ui.viewmodel.PlayerViewModel =
        androidx.lifecycle.viewmodel.compose.viewModel()
    val liked = com.music.spotui.di.rememberTrackSaved(song.spotifyTrackId)
    var showSavedIn by remember { mutableStateOf(false) }
    var showAddTo by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showCredits by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showMeaning by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var showTranslate by remember { mutableStateOf(false) }
    var showNerd by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    var showDontCount by remember { mutableStateOf(false) }
    if (showDontCount) { DontCountSheet(onDismiss = { showDontCount = false; onDismiss() }); return }
    if (showQuality) { com.music.spotui.ui.components.QualitySheet(onDismiss = { showQuality = false; onDismiss() }); return }
    if (showDevices) { com.music.spotui.ui.components.DevicesSheet(onDismiss = { showDevices = false; onDismiss() }); return }
    if (showNerd) { com.music.spotui.ui.components.StatsForNerdsSheet(onDismiss = { showNerd = false; onDismiss() }); return }
    if (showSources) { com.music.spotui.ui.components.LyricsSourceSheet(onDismiss = { showSources = false; onDismiss() }); return }
    if (showTranslate) {
        val vm: com.music.spotui.ui.viewmodel.LyricsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
        val st = vm.state.collectAsState().value as? com.music.spotui.ui.viewmodel.LyricsViewModel.State.Loaded
        if (st != null) {
            ImmersiveLyricsTranslateSheet(
                lyrics = st.lyrics, sourceLanguage = st.sourceLanguage, coverUrl = song.coverUri,
                onDismiss = { showTranslate = false }, vm = vm,
            )
            return
        }
    }
    if (showCredits) {
        CreditsSheet(song = song, onDismiss = { showCredits = false; onDismiss() },
            onOpenArtist = { id, name -> onDismiss(); navigate(com.music.spotui.ui.navigation.artistRoute(name, id)) })
        return
    }
    if (showMeaning) {
        ImmersiveMeaningSheet(song.spotifyTrackId, song.title, song.singer, null, coverUrl = song.coverUri) { showMeaning = false; onDismiss() }
        return
    }
    if (showSpeed) { SpeedSheet(onDismiss = { showSpeed = false; onDismiss() }); return }
    if (showSavedIn) { SavedInSheet(song = song, context = context, onDismiss = { showSavedIn = false; onDismiss() }); return }
    if (showAddTo) {
        AddToPlaylistSheet(song = song, context = context, onDismiss = { showAddTo = false; onDismiss() }, excludePlaylistId = currentPlaylistId)
        return
    }
    if (showSleep) { SleepTimerSheet(onDismiss = { showSleep = false; onDismiss() }); return }

    val hasId = song.spotifyTrackId.isNotBlank()
    // A Live Radio station playing right now: no queue, album or artist page of its own, but
    // (unlike a track with no Spotify id) a name and homepage worth sharing.
    val isRadio = nowPlaying && com.music.spotui.radio.RadioPlayer.current() != null
    val episodeKey = com.music.spotui.data.offline.episodeKeyOf(song)
    val downloadKey = episodeKey ?: song.spotifyTrackId
    fun toast(text: String) = com.music.spotui.ui.feedback.Feedback.show(context, text)

    ImmersiveSheet(onDismiss = onDismiss, imageUrl = song.coverUri) {
        ImmersiveSheetHeader(title = song.title, subtitle = song.singer, coverUrl = song.coverUri, explicit = song.explicit)
        // What is done most, first. The queue is here whichever track the menu was opened on, the
        // playing one too; a Live Radio station has no Spotify track to put in one.
        ImmersiveSheetQuickActions(listOf(
            ImmersiveQuickAction(
                if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                stringResource(if (liked) R.string.sheet_quick_liked else R.string.sheet_quick_like), on = liked, enabled = hasId,
            ) {
                SongPlayer.setTrackSaved(song.spotifyTrackId, !liked)
                toast(context.getString(if (liked) R.string.snackbar_removed_from_liked_songs else R.string.snackbar_added_to_liked_songs))
                onDismiss()
            },
            // Where the song is saved, to put it in a playlist or take it out.
            ImmersiveQuickAction(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.sheet_quick_add), enabled = hasId) { showSavedIn = true },
            ImmersiveQuickAction(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.sheet_quick_queue), enabled = hasId && !isRadio) {
                playerViewModel.addToQueue(song)
                onDismiss()
            },
            ImmersiveQuickAction(Icons.Rounded.IosShare, stringResource(R.string.sheet_quick_share), enabled = hasId || isRadio) {
                // A station has no Spotify uri: shared as plain text, never through a Spotify Code.
                if (isRadio) com.music.spotui.radio.RadioPlayer.share(context)
                else SpotifyCode.show(ShareTarget("spotify:track:${song.spotifyTrackId}", song.title, song.singer, song.coverUri))
                onDismiss()
            },
        ))
        ImmersiveSheetGroup(stringResource(R.string.sheet_group_use)) {
            if (!isRadio) ImmersiveSheetRow(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(R.string.context_menu_play_next), enabled = hasId) {
                playerViewModel.playNext(song)
                onDismiss()
            }
            // With "Show lyrics and queue buttons in the player" off, the player's two panel glyphs
            // are gone and their actions sit here, beside the queue rows.
            if (nowPlaying && onOpenLyrics != null && !lyricsOpen && !com.music.spotui.data.preferences.PlayerButtonsPref.on) {
                ImmersiveSheetRow(Icons.Rounded.Lyrics, stringResource(R.string.player_menu_lyrics), enabled = !isRadio) {
                    onDismiss()
                    onOpenLyrics()
                }
            }
            if (nowPlaying && onOpenQueue != null) {
                ImmersiveSheetRow(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.context_menu_go_to_queue), enabled = !isRadio) {
                    onDismiss()
                    onOpenQueue()
                }
            }
            val offline = com.music.spotui.data.offline.OfflineStore.statusOf(downloadKey)
            when {
                offline == com.music.spotui.data.offline.OfflineStatus.Done -> ImmersiveSheetRow(
                    null, stringResource(R.string.context_menu_undownload),
                    leading = { DownloadBadge(offline, size = 22.dp) },
                ) {
                    val gone = if (episodeKey != null) {
                        com.music.spotui.data.offline.PodcastDownloader.remove(downloadKey)
                        true
                    } else com.music.spotui.data.offline.OfflineCollections.removeSong(downloadKey)
                    toast(if (gone) context.getString(R.string.toast_undownload) else com.music.spotui.data.offline.OfflineCollections.keptMessage(context, downloadKey))
                    onDismiss()
                }
                offline == com.music.spotui.data.offline.OfflineStatus.Queued ||
                    offline is com.music.spotui.data.offline.OfflineStatus.Downloading -> ImmersiveSheetRow(
                    null, stringResource(R.string.download_cancel),
                    leading = { DownloadBadge(offline, size = 22.dp) },
                ) {
                    if (episodeKey != null) com.music.spotui.data.offline.PodcastDownloader.cancel(downloadKey)
                    else com.music.spotui.data.offline.OfflineDownloader.cancel(downloadKey)
                    onDismiss()
                }
                else -> ImmersiveSheetRow(
                    Icons.Rounded.ArrowCircleDown, stringResource(R.string.context_menu_download),
                    enabled = downloadKey.isNotBlank(),
                    leading = if (offline != null) ({ DownloadBadge(offline, size = 22.dp) }) else null,
                ) {
                    if (episodeKey != null) {
                        com.music.spotui.data.offline.PodcastDownloader.enqueue(song)
                    } else com.music.spotui.ui.components.DownloadAsk.start(context) { q ->
                        com.music.spotui.data.offline.OfflineCollections.downloadSong(song, q)
                        Haptics.confirm()
                        toast(context.getString(R.string.download_notification_downloading))
                    }
                    onDismiss()
                }
            }
            ImmersiveSheetRow(Icons.Rounded.Radio, stringResource(R.string.context_menu_go_to_song_radio), enabled = hasId) {
                onDismiss()
                playerViewModel.goToSongRadio(song.spotifyTrackId, song.title,
                    navigate = navigate,
                    onFailed = { toast(context.getString(R.string.song_radio_failed)) })
            }
            if (nowPlaying && song.url.startsWith("episode:")) {
                ImmersiveSheetRow(Icons.Rounded.Speed, stringResource(R.string.playback_speed)) { showSpeed = true }
            }
        }
        // Only a playlist page has a list to take the song out of.
        if (currentPlaylistId != null || onRemoveFromPlaylist != null) ImmersiveSheetGroup(stringResource(R.string.sheet_group_arrange)) {
            ImmersiveSheetRow(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.context_menu_add_to_another_playlist), enabled = hasId) { showAddTo = true }
            if (onRemoveFromPlaylist != null) ImmersiveSheetRow(
                Icons.Rounded.DeleteOutline, stringResource(R.string.context_menu_remove_from_playlist),
                tint = Immersive.Destructive, enabled = hasId || song.rowUid.isNotBlank(),
            ) {
                onDismiss()
                onRemoveFromPlaylist()
            }
        }
        ImmersiveSheetGroup(stringResource(R.string.sheet_group_go)) {
            ImmersiveSheetRow(Icons.Rounded.Album, stringResource(R.string.context_menu_browse_album), enabled = !isRadio && (song.album.isNotBlank() || song.albumId.isNotBlank())) {
                onDismiss()
                navigate(albumRoute(song.album, song.singer, song.albumId))
            }
            ImmersiveSheetRow(Icons.Rounded.Person, stringResource(R.string.context_menu_browse_artist), enabled = !isRadio && song.singer.isNotBlank()) {
                onDismiss()
                playerViewModel.goToArtist(song.spotifyTrackId, song.singer) { route -> navigate(route) }
            }
            // The song's own listening record; a station and an episode have none.
            if (!isRadio && episodeKey == null && song.title.isNotBlank()) {
                ImmersiveSheetRow(Icons.Rounded.Insights, stringResource(R.string.history_receipt_open)) {
                    onDismiss()
                    navigate(receiptRoute(ReceiptSubject(ReceiptKind.SONG, song.title, song.singer, song.spotifyTrackId), song.coverUri))
                }
            }
            ImmersiveSheetRow(Icons.Rounded.Info, stringResource(R.string.track_credits), enabled = hasId) { showCredits = true }
            if (nowPlaying && hasId && !song.url.startsWith("episode:")) {
                ImmersiveSheetRow(Icons.Rounded.Lightbulb, stringResource(R.string.lyrics_meaning_title)) { showMeaning = true }
            }
            if (nowPlaying && lyricsOpen) {
                val lyricsVm: com.music.spotui.ui.viewmodel.LyricsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
                val lyricsState = lyricsVm.state.collectAsState().value
                val lyrics = lyricsState as? com.music.spotui.ui.viewmodel.LyricsViewModel.State.Loaded
                // Picks lines of the lyrics shown to send as text (a long press on a line does the same).
                if (lyrics != null) {
                    ImmersiveSheetRow(Icons.Rounded.Share, stringResource(R.string.lyrics_share)) {
                        lyricsVm.startSelecting()
                        onDismiss()
                    }
                }
                // The translation, the romanisation and the language as one sheet, as Apple Music has
                // them; it writes the same state the round toggles over the lyrics do.
                if (lyrics != null) {
                    ImmersiveSheetRow(
                        Icons.Rounded.Translate,
                        stringResource(R.string.immersive_lyrics_translate_title),
                        tinted = lyrics.showTranslation || com.music.spotui.data.preferences.LyricsRomanizationPref.on,
                    ) { showTranslate = true }
                }
                // Ask another provider for the lyrics (also when none were found).
                if (lyricsState !is com.music.spotui.ui.viewmodel.LyricsViewModel.State.Loading) {
                    ImmersiveSheetRow(Icons.Rounded.SwapHoriz, stringResource(R.string.lyrics_other_source)) { showSources = true }
                }
            }
        }

        // The player's own: how it sounds, where, and for how long.
        if (nowPlaying) ImmersiveSheetGroup(stringResource(R.string.sheet_group_player)) {
            ImmersiveSheetRow(
                Icons.Rounded.Bedtime,
                stringResource(R.string.context_menu_sleep_timer),
                tinted = SongPlayer.sleepEndsAt.value != null || com.music.spotui.queue.StopAfter.goal != null,
            ) { showSleep = true }
            val quiet = com.music.spotui.data.history.DontCount.shown() != null
            ImmersiveSheetRow(
                Icons.Rounded.VisibilityOff, stringResource(R.string.history_quiet_title),
                tinted = quiet, value = if (quiet) stringResource(R.string.collection_on) else null,
            ) { showDontCount = true }
            // A stable way to reach the picker during a lookup, after a failure, or with the source line hidden.
            ImmersiveSheetRow(Icons.Rounded.GraphicEq, stringResource(R.string.quality_sheet_title)) { showQuality = true }
            // The app's own playback (extensions, downloads, files): its equalizer, speed and silences.
            if (com.music.spotui.di.LocalPlayer.active.value) {
                ImmersiveSheetRow(Icons.Rounded.Equalizer, stringResource(R.string.equalizer_title)) {
                    onDismiss()
                    navigate(com.music.spotui.ui.navigation.Routes.Equalizer.route)
                }
            }
            if (!com.music.spotui.data.preferences.PlayerCapsulePref.shown) {
                ImmersiveSheetRow(Icons.Rounded.Devices, stringResource(R.string.listen_on)) { showDevices = true }
            }
            ImmersiveSheetRow(Icons.Rounded.Analytics, stringResource(R.string.nerd_title)) { showNerd = true }
        }
        if (song.url.startsWith("episode:")) ImmersiveSheetGroup(null) {
            val episodeUri = "spotify:episode:" + song.url.removePrefix("episode:")
            val saved by produceState<Boolean?>(null, episodeUri) {
                value = runCatching { app.myspoti.host.android.MyspotiRuntime.api.library.contains(listOf(episodeUri)).single() }.getOrNull()
            }
            ImmersiveSheetRow(Icons.Rounded.Bookmark, stringResource(if (saved == true) R.string.episode_unsave else R.string.episode_save), enabled = saved != null) {
                val save = saved != true
                app.myspoti.host.android.MyspotiRuntime.scope.launch {
                    runCatching { app.myspoti.host.android.MyspotiRuntime.api.podcasts.setEpisodeSaved(episodeUri, save) }
                }
                Haptics.confirm()
                onDismiss()
            }
        }
        val trackUri = "spotify:track:${song.spotifyTrackId}"
        // Three ways of hearing less of it, in one row that opens them.
        if (hasId) LessLikeThisGroup(song, trackUri, songRow = episodeKey == null, context = context, onDismiss = onDismiss)
        // Entries from extensions (menu.items), after the app's own; each names its extension.
        if (hasId) com.music.spotui.extensions.ExtensionMenuEntries(
            app.myspoti.extensions.Surface.TRACK_MENU, trackUri, song.title, song.singer, onDone = onDismiss,
        )
        Spacer(Modifier.height(12.dp))
    }
}

/**
 * "Less like this": hide the song here, keep it out of the taste profile, or keep its artist out.
 * The two that ask Spotify first are only asked once the row is opened.
 */
@Composable
private fun LessLikeThisGroup(song: SongsModel, trackUri: String, songRow: Boolean, context: Context, onDismiss: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    ImmersiveSheetGroup(null) {
        ImmersiveSheetRow(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ThumbDownOffAlt, stringResource(R.string.sheet_less_like_this)) { open = !open }
        if (!open) return@ImmersiveSheetGroup
        // "Not interested": kept on this phone only; the song leaves the queue and lists skip it.
        if (songRow) {
            val hidden = com.music.spotui.data.preferences.HiddenSongs.isHidden(song.spotifyTrackId)
            ImmersiveSheetRow(null, stringResource(if (hidden) R.string.show_song_again else R.string.hide_song)) {
                if (hidden) com.music.spotui.data.preferences.HiddenSongs.show(context, song.spotifyTrackId) else SongPlayer.hideSong(song)
                onDismiss()
            }
        }
        val excluded by produceState<Boolean?>(null, trackUri) {
            value = runCatching { app.myspoti.host.android.MyspotiRuntime.api.extras.isExcludedFromTaste(listOf(trackUri)).single() }.getOrNull()
        }
        ImmersiveSheetRow(null, stringResource(if (excluded == true) R.string.include_taste else R.string.exclude_taste), enabled = excluded != null) {
            val exclude = excluded != true
            app.myspoti.host.android.MyspotiRuntime.scope.launch {
                runCatching { app.myspoti.host.android.MyspotiRuntime.api.extras.setExcludedFromTaste(trackUri, exclude) }
            }
            Haptics.confirm()
            onDismiss()
        }
        val artistBan by produceState<Pair<String, Boolean>?>(null, trackUri) {
            val api = app.myspoti.host.android.MyspotiRuntime.api
            value = runCatching {
                val artist = api.catalog.track(trackUri).artists.first().uri
                artist to api.extras.isArtistBanned(listOf(artist)).single()
            }.getOrNull()
        }
        ImmersiveSheetRow(null, stringResource(if (artistBan?.second == true) R.string.artist_unban else R.string.artist_ban), enabled = artistBan != null) {
            val (artist, banned) = artistBan ?: return@ImmersiveSheetRow
            app.myspoti.host.android.MyspotiRuntime.scope.launch {
                runCatching { app.myspoti.host.android.MyspotiRuntime.api.extras.setArtistBanned(artist, !banned) }
            }
            com.music.spotui.ui.feedback.Feedback.show(context,
                context.getString(if (banned) R.string.artist_unbanned else R.string.artist_banned, song.singer.substringBefore(",").trim()))
            Haptics.confirm()
            onDismiss()
        }
    }
}
