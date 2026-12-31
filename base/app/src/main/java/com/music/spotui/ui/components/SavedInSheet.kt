package com.music.spotui.ui.components

import com.music.spotui.ui.theme.LookText
import com.music.spotui.ui.theme.LookMuted
import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted

import androidx.compose.ui.res.stringResource

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import app.myspoti.engine.R
import androidx.compose.ui.res.pluralStringResource
import com.music.spotui.data.api.SpotifySync
import com.music.spotui.data.entity.SongsModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Spotify's "Saved in" sheet: Liked Songs plus every user playlist, each row
 * toggling the track in/out of it (mirrored to the real Spotify account), and a
 * stringResource(R.string.add_to_playlist_new_playlist_button_text) action that creates one on Spotify with the track in it.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun SavedInSheet(
    song: SongsModel,
    context: Context,
    onDismiss: () -> Unit,
    onLikedChanged: (Boolean) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val liked = com.music.spotui.di.rememberTrackSaved(song.spotifyTrackId)
    var playlists by remember { mutableStateOf<List<com.music.spotui.data.api.EditablePlaylist>?>(null) }
    val generation by com.music.spotui.data.index.LibraryIndex.ready.collectAsState()
    val membership = remember(song.spotifyTrackId, generation) { mutableStateMapOf<String, MembershipRow>() }
    val retries = remember(song.spotifyTrackId, generation) { mutableStateMapOf<String, Int>() }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    // Folders opened so far (uri to name); the last one is shown.
    val folders = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, String>>() }
    val folder = folders.lastOrNull()

    LaunchedEffect(folder?.first) {
        // Only playlists the user can change (theirs and collaborative ones), level by level: the
        // last list of the level at once, read again behind it.
        playlists = com.music.spotui.data.api.EditablePlaylists.cachedLevel(folder?.first)
        playlists = com.music.spotui.data.api.EditablePlaylists.level(folder?.first)
    }
    androidx.activity.compose.BackHandler(enabled = folders.isNotEmpty()) { folders.removeAt(folders.lastIndex) }

    fun createNow() {
        val name = newName.trim().ifBlank { context.getString(R.string.my_playlist) }
        creating = false
        newName = ""
        SpotifySync.createPlaylistWithTrack(context, name, song.spotifyTrackId, folderUri = folder?.first)
        onDismiss()
    }

    com.music.spotui.ui.components.LookSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tone(0xFF1A1A1A),
    ) {
        Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp, 4.dp, 20.dp, 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                    if (folder != null) {
                        if (com.music.spotui.ui.navigation.isImmersive()) Icon(
                            Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.immersive_shell_back), tint = LookText,
                            modifier = Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                .clickable { folders.removeAt(folders.lastIndex) }.padding(12.dp),
                        ) else Icon(
                            Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = LookText,
                            modifier = Modifier.padding(end = 12.dp).size(24.dp).clickable { folders.removeAt(folders.lastIndex) },
                        )
                    }
                    Text(folder?.second ?: stringResource(R.string.add_to_playlist_saved_in_section_header), color = LookText,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    stringResource(R.string.add_to_playlist_new_playlist_button_text),
                    color = PickerAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { creating = true },
                )
            }

            if (creating) {
                TextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.playlist_name), color = PickerQuiet) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { createNow() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = PickerPlate,
                        unfocusedContainerColor = PickerPlate,
                        focusedTextColor = LookText,
                        unfocusedTextColor = LookText,
                        cursorColor = PickerAccent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp, 0.dp, 20.dp, 8.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Row(modifier = Modifier.padding(20.dp, 0.dp, 20.dp, 8.dp)) {
                    Text(
                        stringResource(R.string.create_playlist_create_button),
                        color = PickerAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { createNow() },
                    )
                    Spacer(Modifier.width(24.dp))
                    Text(
                        stringResource(R.string.add_to_playlist_button_cancel),
                        color = PickerQuiet,
                        fontSize = 14.sp,
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { creating = false; newName = "" },
                    )
                }
            }

            // ── Liked Songs ──
            if (folder == null) SavedInRow(
                name = stringResource(R.string.collection_liked_songs_title),
                subtitle = "",
                saved = liked,
                cover = {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(PickerCover)
                            .background(
                                if (com.music.spotui.ui.navigation.isImmersive()) com.music.spotui.ui.immersive.ImmersiveIdentity.LikedSleeve
                                else Brush.linearGradient(listOf(Color(0xFF4A39EA), Color(0xFF868AE1)))
                            ),
                    ) {
                        Icon(Icons.Default.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                },
            ) {
                com.music.spotui.di.SongPlayer.setTrackSaved(song.spotifyTrackId, !liked)
                onLikedChanged(!liked)
            }

            when (val list = playlists) {
                null -> Text(stringResource(R.string.loading_playlists), color = PickerQuiet, fontSize = 14.sp, modifier = Modifier.padding(20.dp, 12.dp))
                else -> LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    // Keyed by the playlist's own id, and typed per row kind: the folder rows and the
                    // playlist rows then reuse their composition across a typed search instead of
                    // being rebuilt in place at every keystroke.
                    items(
                        list.size,
                        key = { i -> "pl:${list[i].folderUri ?: list[i].id}" },
                        contentType = { i -> if (list[i].isFolder) "folder" else "playlist" },
                    ) { i ->
                        val pl = list[i]
                        if (pl.isFolder) {
                            FolderRow(pl.name, pluralStringResource(R.plurals.add_to_playlist_folder_subtitle_playlists_count, pl.trackCount, pl.trackCount.toString())) {
                                folders.add(pl.folderUri!! to pl.name)
                            }
                            return@items
                        }
                        val state = membership[pl.id]
                        val retry = retries[pl.id] ?: 0
                        LaunchedEffect(pl.id, song.spotifyTrackId, generation, retry) {
                            if (membership[pl.id]?.saved != null || generation == null || song.spotifyTrackId.isBlank()) return@LaunchedEffect
                            val ids = withContext(Dispatchers.IO) { SpotifySync.playlistTrackIds(pl.id) }
                            membership[pl.id] = if (ids == null) MembershipRow(failed = true)
                                                else MembershipRow(saved = song.spotifyTrackId in ids)
                        }
                        val saved = state?.saved
                        SavedInRow(
                            name = pl.name,
                            subtitle = when {
                                state?.failed == true -> stringResource(R.string.retry_button)
                                state?.saving == true -> stringResource(R.string.playlist_membership_saving)
                                saved == null -> stringResource(R.string.playlist_membership_checking)
                                else -> pluralStringResource(R.plurals.liked_songs_header_metadata_text, pl.trackCount, pl.trackCount)
                            },
                            saved = saved,
                            enabled = generation != null && !song.spotifyTrackId.isBlank() && state?.saving != true &&
                                (saved != null || state?.failed == true),
                            retry = state?.failed == true,
                            cover = {
                                GlideImage(
                                    transition = CrossFade,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(PickerCover),
                                    model = pl.imageUrl,
                                    contentScale = ContentScale.Crop,
                                    failure = placeholder(R.drawable.placeholder),
                                    loading = placeholder(R.drawable.placeholder),
                                    contentDescription = "",
                                )
                            },
                        ) {
                            val token = generation ?: return@SavedInRow
                            if (com.music.spotui.data.index.LibraryIndex.session != token || song.spotifyTrackId.isBlank()) return@SavedInRow
                            val confirmed = membership[pl.id] ?: return@SavedInRow
                            if (confirmed.saving) return@SavedInRow
                            if (confirmed.failed) {
                                membership.remove(pl.id)
                                retries[pl.id] = retry + 1
                                return@SavedInRow
                            }
                            val contains = confirmed.saved ?: return@SavedInRow
                            membership[pl.id] = MembershipRow(saved = contains, saving = true)
                            val done: (Boolean) -> Unit = { ok ->
                                if (com.music.spotui.data.index.LibraryIndex.session == token) {
                                    membership[pl.id] = if (ok) MembershipRow(saved = !contains) else MembershipRow(failed = true)
                                    val text = when {
                                        !ok -> context.getString(R.string.playlist_change_refused)
                                        contains -> context.getString(R.string.removed_from, pl.name)
                                        else -> context.getString(R.string.local_added_to, pl.name)
                                    }
                                    com.music.spotui.ui.feedback.Feedback.show(context, text)
                                }
                            }
                            if (contains) SpotifySync.removeTrackFromPlaylist(context, pl.id, song.spotifyTrackId, done)
                            else SpotifySync.addTrackToPlaylist(context, pl.id, song.spotifyTrackId, done)
                        }
                    }
                }
            }
            // Spotify's own "Done": closes the sheet once the changes are made.
            Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.done),
                    color = PickerOnFill, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(PickerFill)
                        .clickable(onClick = onDismiss).padding(horizontal = 36.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun FolderRow(name: String, subtitle: String, onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(48.dp).clip(PickerCover).background(if (com.music.spotui.ui.navigation.isImmersive()) PickerPlate else tone(0xFF333333)),
        ) {
            Icon(Icons.Outlined.Folder, contentDescription = null, tint = LookMuted, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(name, color = LookText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = LookMuted, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = LookMuted)
    }
}

private data class MembershipRow(val saved: Boolean? = null, val saving: Boolean = false, val failed: Boolean = false)

@Composable
private fun SavedInRow(
    name: String,
    subtitle: String,
    saved: Boolean?,
    enabled: Boolean = true,
    retry: Boolean = false,
    cover: @Composable () -> Unit,
    onToggle: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
            ) { onToggle() }
            .padding(20.dp, 8.dp),
    ) {
        cover()
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp, end = 8.dp),
        ) {
            Text(name, color = LookText, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = PickerQuiet, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        when {
            saved == true -> Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.curation_button_saved_text),
                tint = PickerAccent, modifier = Modifier.size(26.dp))
            saved == false -> Icon(Icons.Default.Add, contentDescription = stringResource(R.string.context_menu_add_to_playlist),
                tint = LookMuted, modifier = Modifier.size(26.dp))
            retry -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = LookMuted, modifier = Modifier.size(26.dp))
            else -> Spacer(Modifier.size(26.dp))
        }
    }
}
