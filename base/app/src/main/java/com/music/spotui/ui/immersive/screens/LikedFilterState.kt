/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable

/** Save only choices, not labels, track metadata or calculated lists. A draft is never applied on restore. */
internal data class LikedFilterState(
    val collection: String,
    val owner: String?,
    val applied: Set<LikedFacetKey> = emptySet(),
    val draft: Set<LikedFacetKey>? = null,
    val query: String = "",
    val group: LikedFacet? = null,
) {
    fun forScope(collection: String, owner: String?): LikedFilterState =
        if (this.collection == collection && this.owner == owner) this else LikedFilterState(collection, owner)
}

private fun LikedFacetKey.saved() = "${facet.name}:$id"

private fun restoreKeys(encoded: List<*>): Set<LikedFacetKey> = encoded.mapNotNull { entry ->
    val raw = entry as? String ?: return@mapNotNull null
    val kind = LikedFacet.entries.find { it.name == raw.substringBefore(':') } ?: return@mapNotNull null
    LikedFacetKey(kind, raw.substringAfter(':', ""))
}.toSet()

internal val LikedFilterSaver: Saver<LikedFilterState, Any> = listSaver(
    save = { state ->
        // Unverified account: keep the view usable but don't save a previous listener's choices.
        if (state.owner == null) emptyList() else listOf(
            state.collection, state.owner, ArrayList(state.applied.map { it.saved() }),
            state.draft != null, ArrayList(state.draft.orEmpty().map { it.saved() }), state.query, state.group?.name.orEmpty(),
        )
    },
    restore = { value ->
        if (value.size != 7) null else LikedFilterState(
            collection = value[0] as String,
            owner = value[1] as String,
            applied = restoreKeys(value[2] as List<*>),
            draft = if (value[3] == true) restoreKeys(value[4] as List<*>) else null,
            query = value[5] as String,
            group = LikedFacet.entries.find { it.name == value[6] },
        )
    },
)

@Composable
internal fun rememberLikedFilterState(collection: String, owner: String?): MutableState<LikedFilterState> {
    val unverified = remember(collection, owner) { mutableStateOf(LikedFilterState(collection, null)) }
    val saved = rememberSaveable(collection, stateSaver = LikedFilterSaver) { mutableStateOf(LikedFilterState(collection, owner)) }
    // Wait for a confirmed owner after a cold recreation. Never surface a restored value from A to B.
    return if (owner == null) unverified else saved
}
