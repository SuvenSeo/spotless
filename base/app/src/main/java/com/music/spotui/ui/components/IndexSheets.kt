package com.music.spotui.ui.components

import com.music.spotui.ui.theme.LookText
import com.music.spotui.ui.theme.LookMuted
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.index.IndexRules
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.ui.screens.OptionRow
import com.music.spotui.ui.screens.Section
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

/**
 * The tags of one track or album, and the correction of the AI guess: opened from the row's own
 * context menu. Tags are kept on this phone ([LibraryIndex]) and filter its lists.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagSheet(uri: String, title: String, onDismiss: () -> Unit) {
    val index by LibraryIndex.items.collectAsState()
    val item = index[uri]
    var text by remember { mutableStateOf("") }
    fun add() {
        val tag = text.trim()
        if (tag.isNotEmpty()) {
            LibraryIndex.addTag(uri, tag, title)
            text = ""
        }
    }
    LookSheet(onDismissRequest = onDismiss, containerColor = tone(0xFF282828)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.index_tags_for, title), color = LookText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(20.dp, 4.dp, 20.dp, 8.dp),
            )
            val tags = item?.tags.orEmpty()
            if (tags.isEmpty()) {
                Text(stringResource(R.string.index_tags_none), color = LookMuted, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            } else FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            ) {
                tags.forEach { tag ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(tone(0xFF2A2A2A))
                            .clickable { LibraryIndex.removeTag(uri, tag) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(tag, color = LookText, fontSize = 13.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("×", color = LookMuted, fontSize = 14.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.index_tag_hint), color = LookMuted) },
                    shape = RoundedCornerShape(24.dp), modifier = Modifier.weight(1f),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedTextColor = LookText, unfocusedTextColor = LookText,
                        focusedBorderColor = com.music.spotui.ui.theme.AppAccent, unfocusedBorderColor = tone(0xFF3E3E3E),
                        cursorColor = com.music.spotui.ui.theme.AppAccent,
                    ),
                )
                TextButton(onClick = ::add, enabled = text.isNotBlank()) {
                    Text(stringResource(R.string.index_tag_add), color = com.music.spotui.ui.theme.AppAccent)
                }
            }
            if (item?.aiSuspect == true) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.index_guess_detail), color = LookMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (item.aiCleared) LibraryIndex.restoreAiGuess(uri) else LibraryIndex.clearAiGuess(uri)
                    }.padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    Icon(
                        if (item.aiCleared) Icons.Outlined.CheckCircle else Icons.Outlined.Block, contentDescription = null,
                        tint = if (item.aiCleared) com.music.spotui.ui.theme.AppAccent else LookMuted, modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        stringResource(if (item.aiCleared) R.string.index_is_ai else R.string.index_not_ai),
                        color = LookText, fontSize = 15.sp,
                    )
                }
            }
        }
    }
}

/**
 * The filter chips under a track list: one tag at a time, and the AI guess. Where the app's other
 * chip rows are, so it reads as the same control. A tap on the chosen tag shows every row again.
 */
@Composable
fun IndexFilterChips(
    tags: List<String>,
    selectedTag: String?,
    genres: List<String>,
    selectedGenres: Set<String>,
    guessOnly: Boolean,
    onTag: (String?) -> Unit,
    onGenre: (String) -> Unit,
    onGuess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        FilterPill(tags.isEmpty() && selectedTag == null && selectedGenres.isEmpty() && !guessOnly, stringResource(R.string.index_filter_tag_any)) { onTag(null); selectedGenres.forEach(onGenre) }
        tags.forEach { tag -> FilterPill(IndexRules.tagMatches(tag, selectedTag.orEmpty()), tag) { onTag(if (IndexRules.tagMatches(tag, selectedTag.orEmpty())) null else tag) } }
        // Genres sit after the tags: the same pill, and a row carries several, so more than one can be on.
        genres.forEach { genre -> FilterPill(genre in selectedGenres, genre) { onGenre(genre) } }
        FilterPill(guessOnly, stringResource(R.string.index_filter_guess)) { onGuess() }
    }
}

@Composable
private fun FilterPill(on: Boolean, label: String, onClick: () -> Unit) {
    Text(
        label,
        color = if (on) androidx.compose.ui.graphics.Color.Black else AppText,
        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) com.music.spotui.ui.theme.AppAccent else tone(0xFF2A2A2A))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** The small "AI?" of a guessed row, beside its title. */
@Composable
fun GuessBadge(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.index_guess_badge),
        color = LookMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(tone(0xFF2A2A2A))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

/**
 * Settings > Appearance: what the lists leave out, and the way to forget the plays counted here.
 * One block, so the page keeps one row of its own for it.
 */
@Composable
fun ContentFilterRows() {
    val ctx = LocalContext.current
    val history = rememberClearHistoryUi()
    ClearHistoryDialog(history)
    Section(R.string.content_section_title)
    OptionRow(
        label = stringResource(R.string.content_hide_podcasts_title),
        detail = stringResource(R.string.content_hide_podcasts_detail),
        checked = ContentFilters.hidePodcasts,
        onChecked = { ContentFilters.setHidePodcasts(ctx, it) },
    )
    OptionRow(
        label = stringResource(R.string.content_hide_explicit_title),
        detail = stringResource(R.string.content_hide_explicit_detail),
        checked = ContentFilters.hideExplicit,
        onChecked = { ContentFilters.setHideExplicit(ctx, it) },
    )
    OptionRow(
        label = stringResource(R.string.content_hide_ai_title),
        detail = stringResource(R.string.content_hide_ai_detail),
        checked = ContentFilters.hideAiGuess,
        onChecked = { ContentFilters.setHideAiGuess(ctx, it) },
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable {
            history.opened = true
        }.padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Icon(Icons.Outlined.Sell, contentDescription = null, tint = LookMuted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Text(stringResource(R.string.history_clear_title), color = LookText, fontSize = 16.sp)
            Text(stringResource(R.string.history_clear_detail), color = LookMuted, fontSize = 12.sp)
        }
    }
}
