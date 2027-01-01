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
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun LikedUnderlineRail(
    catalog: LikedFacetIndex?,
    selected: Set<LikedFacetKey>,
    ready: Boolean,
    matchCount: Int?,
    onSelect: (Set<LikedFacetKey>) -> Unit,
    onBrowse: () -> Unit,
) {
    val active = selected.isNotEmpty()
    val quick = catalog?.quick.orEmpty()
    val enabled = ready && (catalog?.options?.isNotEmpty() == true || active)
    val localized = localizedStaticFilters()
    val selectedOption = if (selected.size == 1) {
        val key = selected.first()
        localized[key] ?: catalog?.byKey?.get(key)?.label
    } else null
    val condition = when {
        !ready -> stringResource(R.string.liked_filters_preparing)
        selectedOption != null -> selectedOption
        active -> pluralStringResource(R.plurals.liked_filters_active, selected.size, selected.size)
        else -> null
    }
    val matchLabel = matchCount?.let { pluralStringResource(R.plurals.liked_songs_header_metadata_text, it, it) }
    Column(Modifier.fillMaxWidth().testTag("liked-filters")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = Immersive.Separator)
                LazyRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    item("all") { UnderlineChoice(stringResource(R.string.liked_filter_all), !active) { onSelect(emptySet()) } }
                    items(quick, key = { it.key.facet.name + ":" + it.key.id }) { entry ->
                        val label = when (entry.key) {
                            RecentLikes -> stringResource(R.string.liked_filter_recent_short)
                            DownloadedLikes -> stringResource(R.string.liked_filter_downloaded)
                            else -> entry.label
                        }
                        val count = pluralStringResource(R.plurals.liked_songs_header_metadata_text, entry.count, entry.count)
                        UnderlineChoice(label, entry.key in selected, Modifier.semantics { stateDescription = count }) {
                            onSelect(if (selected.size == 1 && entry.key in selected) emptySet() else setOf(entry.key))
                        }
                    }
                }
            }
            IconButton(onClick = onBrowse, enabled = enabled, modifier = Modifier.size(48.dp).semantics {
                if (condition != null) stateDescription = listOfNotNull(condition, matchLabel).joinToString(", ")
            }) {
                Icon(Icons.Rounded.Tune, stringResource(R.string.liked_filter_choose), tint = when {
                    !enabled -> Immersive.Text.copy(alpha = .38f)
                    active -> Immersive.AccentInk
                    else -> Immersive.Text
                })
            }
        }
        // Keep the approved underline row and only add a clearable summary when its tabs cannot tell the story.
        if (active && (selected.size > 1 || quick.none { it.key in selected })) {
            Row(Modifier.fillMaxWidth().padding(start = 21.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(condition.orEmpty(), Modifier.weight(1f), style = Immersive.Caption, color = Immersive.Text)
                IconButton(onClick = { onSelect(emptySet()) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.liked_filter_clear), tint = Immersive.AccentInk)
                }
            }
        }
    }
}

@Composable
private fun UnderlineChoice(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.widthIn(min = 48.dp, max = 184.dp).heightIn(min = 48.dp)
        .selectable(selected = active, role = Role.Tab, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, Modifier.padding(horizontal = 3.dp, vertical = 4.dp), style = Immersive.Subhead, fontSize = 14.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            color = if (active) Immersive.AccentInk else Immersive.TextSecondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (active) Box(Modifier.align(Alignment.BottomCenter).size(20.dp, 2.dp).clip(CircleShape).background(Immersive.AccentInk))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LikedFilterSheet(
    catalog: LikedFacetIndex,
    draft: Set<LikedFacetKey>,
    query: String,
    facet: LikedFacet?,
    onEdit: (Set<LikedFacetKey>) -> Unit,
    onQuery: (String) -> Unit,
    onFacet: (LikedFacet?) -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val localized = localizedStaticFilters()
    val search = query.trim().lowercase(Locale.ROOT)
    val catalogIdentity = remember(catalog) { Any() }
    val queryKey = remember(catalogIdentity, facet, search, draft, localized) { Any() }
    val candidates = if (facet == null) catalog.options else catalog.byFacet[facet].orEmpty()
    val fitInline = candidates.size + draft.size <= 128
    fun match(checkpoint: () -> Unit = {}): List<LikedFacetOption> {
        val missing = draft.asSequence().filterNot { it in catalog.byKey }.map { LikedFacetOption(it) }.toList()
        if (search.isBlank() && facet == null) return if (missing.isEmpty()) candidates else candidates + missing
        return (if (missing.isEmpty()) candidates else candidates + missing).filterIndexed { i, option ->
            if (i % 128 == 0) checkpoint()
            (facet == null || option.key.facet == facet) &&
                (search.isBlank() || (localized[option.key] ?: option.label).lowercase(Locale.ROOT).contains(search))
        }
    }
    val visibleResult by produceState<Pair<Any, List<LikedFacetOption>>?>(null, queryKey) {
        if (!fitInline) value = queryKey to withContext(Dispatchers.Default) { match { ensureActive() } }
    }
    val visible = if (fitInline) remember(queryKey) { match() } else visibleResult?.takeIf { it.first === queryKey }?.second
    val groups = remember(catalog, draft) { (catalog.byFacet.keys + draft.map { it.facet }).distinct() }
    val canUseTallSheet = LocalConfiguration.current.screenHeightDp < 550 || LocalDensity.current.fontScale > 1.25f
    val outline = if (Immersive.light) Immersive.Text.copy(alpha = .55f) else Immersive.Text.copy(alpha = .65f)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Immersive.Text, unfocusedTextColor = Immersive.Text,
        cursorColor = Immersive.AccentInk,
        focusedLabelColor = Immersive.AccentInk, unfocusedLabelColor = Immersive.TextSecondary,
        focusedBorderColor = Immersive.AccentInk, unfocusedBorderColor = outline,
        selectionColors = TextSelectionColors(Immersive.AccentInk, Immersive.Accent.copy(alpha = .24f)),
    )
    ImmersiveSheet(onDismiss = onDismiss, maxHeightFraction = if (canUseTallSheet) 1f else .84f,
        expand = true, scrollable = false) {
        Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp)) {
            // The explanatory chrome is part of the same scroll, not a fixed tax on the filters.
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("liked-filter-options"),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item("heading") {
                    Text(stringResource(R.string.liked_filter_choose), Modifier.semantics { heading() },
                        style = Immersive.Headline, color = Immersive.Text)
                }
                item("explanation") {
                    Text(stringResource(R.string.liked_filter_explanation), style = Immersive.Caption, color = Immersive.TextSecondary)
                }
                item("query") {
                    OutlinedTextField(query, onQuery, singleLine = true, colors = fieldColors,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            focus.clearFocus(force = true)
                            keyboard?.hide()
                        }),
                        label = { Text(stringResource(R.string.liked_filter_search)) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("liked-filter-search"))
                }
                item("groups") {
                    LazyRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        item("all") { UnderlineChoice(stringResource(R.string.liked_filter_all), facet == null) { onFacet(null) } }
                        items(groups, key = { it.name }) { group ->
                            UnderlineChoice(likedFacetName(group), facet == group) { onFacet(group) }
                        }
                    }
                }
                if (visible == null || visible.isEmpty()) item("status") {
                    Text(stringResource(if (visible == null) R.string.liked_filters_preparing else R.string.liked_filter_no_choices),
                        Modifier.padding(vertical = 12.dp), style = Immersive.Caption, color = Immersive.TextSecondary)
                }
                items(visible.orEmpty(), key = { it.key.facet.name + ":" + it.key.id }) { entry ->
                    val checked = entry.key in draft
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(checked, role = Role.Checkbox, onValueChange = { next ->
                            onEdit(if (next) draft + entry.key else draft - entry.key)
                        }).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked, onCheckedChange = null, colors = CheckboxDefaults.colors(
                            checkedColor = Immersive.Accent, uncheckedColor = outline, checkmarkColor = Immersive.OnAccent,
                        ))
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(localized[entry.key] ?: entry.label.ifBlank { stringResource(R.string.liked_filter_unavailable) },
                                style = Immersive.Subhead, color = Immersive.Text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(likedFacetName(entry.key.facet), style = Immersive.Caption, color = Immersive.TextSecondary)
                        }
                        val total = pluralStringResource(R.plurals.liked_songs_header_metadata_text, entry.count, entry.count)
                        Text(entry.count.toString(), Modifier.padding(start = 8.dp).semantics { stateDescription = total },
                            style = Immersive.Caption, color = Immersive.TextSecondary)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pad = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                TextButton(onClick = { onEdit(emptySet()) }, enabled = draft.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = pad,
                    colors = ButtonDefaults.textButtonColors(contentColor = Immersive.AccentInk)) {
                    Text(stringResource(R.string.liked_filter_clear), textAlign = TextAlign.Center)
                }
                Button(onClick = {
                    focus.clearFocus(force = true)
                    keyboard?.hide()
                    onApply()
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).glassRim(CircleShape), shape = CircleShape, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = Immersive.Accent, contentColor = Immersive.OnAccent)) {
                    Text(stringResource(R.string.liked_filter_apply), textAlign = TextAlign.Center)
                }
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
