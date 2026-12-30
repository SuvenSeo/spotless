/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** Keep the subscription alive when a user's drag interrupts an animated return-to-top. */
@Composable
internal fun ObserveTabReselect(events: Flow<Unit>, state: LazyListState, beforeScroll: () -> Unit = {}) {
    val reduced = rememberReduceMotion()
    val action by rememberUpdatedState(beforeScroll)
    LaunchedEffect(events, state, reduced) {
        // Each scroll gets a child Job. Compose may cancel that Job when the user takes over.
        events.collectLatest {
            action()
            if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0) {
                if (reduced) state.scrollToItem(0) else state.animateScrollToItem(0)
            }
        }
    }
}

@Composable
internal fun ObserveTabReselect(events: Flow<Unit>, state: LazyGridState) {
    val reduced = rememberReduceMotion()
    LaunchedEffect(events, state, reduced) {
        events.collectLatest {
            if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0) {
                if (reduced) state.scrollToItem(0) else state.animateScrollToItem(0)
            }
        }
    }
}
