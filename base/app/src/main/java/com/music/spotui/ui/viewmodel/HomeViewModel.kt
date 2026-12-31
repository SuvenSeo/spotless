package com.music.spotui.ui.viewmodel

import com.music.spotui.di.Graph
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Api
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.ui.repository.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class HomeViewModel constructor(private val repository: AppRepository = Graph.repository)  : ViewModel() {

    private val _home : MutableStateFlow<Response<HomeFeedModel>> = MutableStateFlow(Response.Loading())
    val home : StateFlow<Response<HomeFeedModel>> = _home

    /** Selected home chip ("" = All). */
    val facet = androidx.compose.runtime.mutableStateOf("")
    private var homeJob: kotlinx.coroutines.Job? = null

    init {
        // A feed already in memory draws the first frame: the skeleton is for a cold Home, not a refresh.
        repository.knownHomeFeed(facet.value)?.let {
            _home.value = Response.Success(com.music.spotui.data.preferences.ContentFilters.apply(it))
        }
        fetchHome()
        // A Home that failed (player still signing in, network back) loads again by itself:
        // when the player is ready again, then a few times with growing pauses.
        viewModelScope.launch {
            combine(app.myspoti.host.android.MyspotiRuntime.api.ready, snapshotFlow { !Connection.offline }) {
                ready, allowed -> ready && allowed
            }.distinctUntilChanged().collect { ready ->
                if (ready && homeJob?.isActive != true &&
                    (_home.value is Response.Error || Api.isHomeStale(facet.value, STALE_MS))) fetchHome()
            }
        }
        viewModelScope.launch {
            var tries = 0
            _home.collect { state ->
                if (state is Response.Success) tries = 0
                if (state is Response.Error && tries < RETRY_DELAYS_MS.size) {
                    kotlinx.coroutines.delay(RETRY_DELAYS_MS[tries++])
                    if (!Connection.offline && _home.value is Response.Error) fetchHome()
                }
            }
        }
    }

    /** Tries again now (the Home error's button). */
    fun retry() {
        _home.value = Response.Loading()
        fetchHome()
    }

    /** A pull on Home is being answered. */
    val refreshing = androidx.compose.runtime.mutableStateOf(false)

    /** Reads Home again now, behind the feed shown (a pull down). */
    fun refresh() {
        refreshing.value = true
        if (Connection.offline) {
            // Nothing to read: the spinner is let go rather than left where it was pulled to.
            viewModelScope.launch { kotlinx.coroutines.delay(400); refreshing.value = false }
            return
        }
        fetchHome()
        viewModelScope.launch {
            // A feed that never answers must not leave the spinner turning, nor may another filter
            // picked meanwhile: its reading takes the place of this one and is waited for instead.
            kotlinx.coroutines.withTimeoutOrNull(REFRESH_SHOWN_MS) {
                while (true) {
                    val job = homeJob ?: break
                    job.join()
                    if (homeJob === job) break
                }
            }
            refreshing.value = false
        }
    }

    /**
     * Home shown again (back on its tab, the app reopened): read again once it is older than
     * [STALE_MS], behind the feed shown. It was read once per launch, and an app kept open for
     * days showed the same releases and picks (reported: nothing new to discover).
     */
    fun refreshIfStale() {
        if (!Connection.offline && homeJob?.isActive != true && Api.isHomeStale(facet.value, STALE_MS)) fetchHome()
    }

    /**
     * The chip [f] tapped: it is picked, or unpicked when it already was: a sub-chip (Following) goes
     * back to its parent (Music), a top chip back to everything.
     */
    fun selectFacet(f: String) {
        facet.value = if (facet.value != f) f
            else com.music.spotui.data.entity.HomeSubChips.parentOf(f)?.takeIf { it != f } ?: ""
        fetchHome()
    }

    private companion object {
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 15_000, 30_000)
        const val STALE_MS = 30 * 60_000L
        const val REFRESH_SHOWN_MS = 20_000L
    }

    private fun fetchHome() {
        homeJob?.cancel()
        val f = facet.value
        homeJob = viewModelScope.launch(Dispatchers.IO) {
            repository.provideHomeFeed(f).collect { feed ->
                _home.value = if (feed is Response.Success) Response.Success(
                    com.music.spotui.data.preferences.ContentFilters.apply(feed.data)) else feed
            }
        }
    }
}
