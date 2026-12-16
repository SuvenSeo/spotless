/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import java.util.Locale

@Composable
internal fun LikedUnderlineRail(options: List<LikedFacetOption>, selected: Set<LikedFacetOption>,
    onSelect: (Set<LikedFacetOption>) -> Unit, onBrowse: () -> Unit) {
    val quick = remember(options) {
        listOf(RecentLikes, DownloadedLikes).mapNotNull { key -> options.firstOrNull { it.key == key } } +
            options.filter { it.key.facet == LikedFacet.TAG }
    }
    val active = remember(selected) { selected.mapTo(HashSet(), LikedFacetOption::key) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).testTag("liked-filters"), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = Immersive.Separator)
            LazyRow(Modifier.fillMaxWidth().height(48.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item("all") { UnderlineChoice(stringResource(R.string.liked_filter_all), active.isEmpty()) { onSelect(emptySet()) } }
                items(quick, key = { it.key.facet.name + ":" + it.key.id }) { entry ->
                    val label = when (entry.key) {
                        RecentLikes -> stringResource(R.string.liked_filter_recent_short)
                        DownloadedLikes -> stringResource(R.string.liked_filter_downloaded)
                        else -> entry.label
                    }
                    val count = pluralStringResource(R.plurals.liked_songs_header_metadata_text, entry.count, entry.count)
                    UnderlineChoice(label, entry.key in active, Modifier.semantics { stateDescription = count }) {
                        onSelect(if (active.size == 1 && entry.key in active) emptySet() else setOf(entry))
                    }
                }
            }
        }
        IconButton(onClick = onBrowse, enabled = options.isNotEmpty() || active.isNotEmpty(), modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Tune,stringResource(R.string.liked_filter_choose),
                tint = if (active.isEmpty()) Immersive.Text else Immersive.AccentInk)
        }
    }
}

@Composable
private fun UnderlineChoice(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.widthIn(min = 48.dp, max = 184.dp).height(48.dp)
        .selectable(selected = active, role = Role.Tab, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, Modifier.padding(horizontal = 3.dp), style = Immersive.Subhead, fontSize = 14.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            color = if (active) Immersive.AccentInk else Immersive.Text.copy(alpha = .77f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (active) Box(Modifier.align(Alignment.BottomCenter).size(20.dp, 2.dp).clip(CircleShape).background(Immersive.AccentInk))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LikedFilterSheet(options: List<LikedFacetOption>, selected: Set<LikedFacetOption>,
    onDismiss: () -> Unit, onApply: (Set<LikedFacetOption>) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var draft by remember { mutableStateOf(selected.associateBy(LikedFacetOption::key)) }
    var query by remember { mutableStateOf("") }
    var facet by remember { mutableStateOf<LikedFacet?>(null) }
    val known = remember(options) { options.associateBy(LikedFacetOption::key) }
    val groups = remember(options, draft) { (options.map { it.key.facet } + draft.keys.map { it.facet }).distinct() }
    val merged = remember(options, draft) { options + draft.filterKeys { it !in known }.values.map { it.copy(count = 0) } }
    val localized = localizedStaticFilters()
    val search = query.trim().lowercase(Locale.ROOT)
    val visible = remember(facet, search, merged, localized) {
        merged.filter { (facet == null || it.key.facet == facet) &&
            (search.isBlank() || (localized[it.key] ?: it.label).lowercase(Locale.ROOT).contains(search)) }
    }
    ImmersiveSheet(onDismiss = onDismiss, maxHeightFraction = .84f, expand = true, scrollable = false) {
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp)) {
            Text(stringResource(R.string.liked_filter_choose), style = Immersive.Headline)
            Text(stringResource(R.string.liked_filter_explanation), style = Immersive.Caption, color = Immersive.TextSecondary)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(query, { query = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    focus.clearFocus(force = true)
                    keyboard?.hide()
                }),
                label = { Text(stringResource(R.string.liked_filter_search)) },
                modifier = Modifier.fillMaxWidth().testTag("liked-filter-search"))
            LazyRow(Modifier.fillMaxWidth().height(48.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                item("all") { UnderlineChoice(stringResource(R.string.liked_filter_all), facet == null) { facet = null } }
                items(groups, key = { it.name }) { group -> UnderlineChoice(likedFacetName(group), facet == group) { facet = group } }
            }
            if (visible.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.liked_filter_no_choices), style = Immersive.Caption)
            } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(visible, key = { it.key.facet.name + ":" + it.key.id }) { entry ->
                    val checked = entry.key in draft
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(checked, role = Role.Checkbox, onValueChange = { next ->
                            draft = if (next) draft + (entry.key to entry) else draft - entry.key
                        }).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked=checked,onCheckedChange=null)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f).padding(vertical=4.dp)) {
                            Text(localized[entry.key] ?: entry.label, style=Immersive.Subhead, maxLines=2, overflow=TextOverflow.Ellipsis)
                            Text(likedFacetName(entry.key.facet), style=Immersive.Caption,color=Immersive.TextSecondary)
                        }
                        val total=pluralStringResource(R.plurals.liked_songs_header_metadata_text,entry.count,entry.count)
                        Text(entry.count.toString(),Modifier.padding(start=8.dp).semantics { stateDescription=total },
                            style=Immersive.Caption,color=Immersive.TextSecondary)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical=8.dp), horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={draft=emptyMap()},enabled=draft.isNotEmpty()){Text(stringResource(R.string.liked_filter_clear))}
                Button(onClick = {
                    val result = draft.values.toSet()
                    focus.clearFocus(force = true)
                    keyboard?.hide()
                    onApply(result)
                }) { Text(stringResource(R.string.liked_filter_apply)) }
            }
        }
    }
}

@Composable
private fun localizedStaticFilters() = mapOf(
    RecentLikes to stringResource(R.string.liked_filter_recent),
    DownloadedLikes to stringResource(R.string.liked_filter_downloaded),
    ExplicitLikes to stringResource(R.string.liked_filter_explicit),
    PlayedLikes to stringResource(R.string.liked_filter_played),
    RecentPlayedLikes to stringResource(R.string.liked_filter_recent_plays),
    LikedFacetKey(LikedFacet.LENGTH,"short") to stringResource(R.string.liked_filter_short),
    LikedFacetKey(LikedFacet.LENGTH,"medium") to stringResource(R.string.liked_filter_medium),
    LikedFacetKey(LikedFacet.LENGTH,"long") to stringResource(R.string.liked_filter_long),
)

@Composable
private fun likedFacetName(facet: LikedFacet) = stringResource(when (facet) {
    LikedFacet.LIKED -> R.string.liked_filter_group_saved
    LikedFacet.DOWNLOAD -> R.string.liked_filter_group_download
    LikedFacet.TAG -> R.string.liked_filter_group_tag
    LikedFacet.ARTIST -> R.string.liked_filter_group_artist
    LikedFacet.ALBUM -> R.string.liked_filter_group_album
    LikedFacet.YEAR -> R.string.liked_filter_group_year
    LikedFacet.LENGTH -> R.string.liked_filter_group_length
    LikedFacet.CONTENT -> R.string.liked_filter_group_content
    LikedFacet.HISTORY -> R.string.liked_filter_group_history
})
