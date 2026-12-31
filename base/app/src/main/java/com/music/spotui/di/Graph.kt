package com.music.spotui.di

import android.app.Application
import app.myspoti.host.android.MyspotiRuntime
import app.myspoti.host.android.Logbook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.music.spotui.data.api.Api
import com.music.spotui.ui.repository.AppRepository

/** Manual replacement for Spotui's Hilt graph: app-wide singletons. */
object Graph {
    lateinit var app: Application
        private set

    fun init(application: Application) {
        app = application
        com.music.spotui.data.api.InstalledReleaseHistory.observe(application)
        com.music.spotui.data.preferences.FluidMotionPref.init(application)
        com.music.spotui.data.preferences.LaunchAnimationPref.init(application)
        com.music.spotui.data.preferences.AdaptiveLiquidGlassPref.init(application)
        com.music.spotui.data.preferences.HapticModePref.init(application)
        com.music.spotui.data.preferences.Spotless13LookPref.init(application)
        com.music.spotui.data.preferences.StudioLayoutPref.init(application)
        com.music.spotui.data.preferences.StrictLosslessPref.init(application)
        com.music.spotui.extensions.opensources.OpenSourceStore.init(application)
        // The data saver first: on a metered network with it on, nothing may go out, not even the page.
        com.music.spotui.data.DataSaver.init(application)
        // The Immersive look's appearance (dark, light, or the phone's): read before any screen draws.
        com.music.spotui.data.preferences.ThemeModePref.init(application)
        // The Spotify session: hidden Web Player + API (operation hashes refresh themselves).
        MyspotiRuntime.start(application, loadPage = !com.music.spotui.data.DataSaver.active)
        MyspotiRuntime.scope.launch(Dispatchers.IO) { Logbook.purgeExports(application) }
        // The streaming quality the user chose, set on the player at every page load.
        com.music.spotui.data.preferences.applyStreamingQuality(application)
        // The crossfade length (0 = off), in the player from the first song on.
        com.music.spotui.data.preferences.applyCrossfade(com.music.spotui.data.preferences.getCrossfadeSeconds(application))
        com.music.spotui.data.local.ListenHistory.init(application)
        // Last.fm and ListenBrainz: a queue on disk, sent in the background (Settings > History).
        com.music.spotui.data.scrobble.Scrobbler.init(application)
        // Downloaded songs (private storage), and the downloads left unfinished last time.
        // Supporter thank-yous (accent colour) before any screen draws.
        com.music.spotui.data.api.SupportReminder.init(application)
        // Online or not, as one flag the screens read (the Offline pill, Home's downloads).
        com.music.spotui.data.Connection.init(application)
        com.music.spotui.data.offline.OfflineStore.init(application)
        com.music.spotui.data.offline.OfflineCollections.init(application)
        // What the lists leave out (podcasts, explicit, the AI guess), then the library index they read.
        com.music.spotui.data.preferences.ContentFilters.init(application)
        com.music.spotui.data.index.LibraryIndex.init(application)
        com.music.spotui.data.local.LocalPins.init(application)
        SongPlayer.startLibraryOutbox(application)
        com.music.spotui.data.offline.OfflineCollections.refreshAll(application)
        com.music.spotui.data.local.LocalPlaylists.init(application)
        com.music.spotui.data.local.LibraryOrder.init(application)
        runCatching { com.music.spotui.data.DataSaverGlide.install(application) }
        // The sleeve cache (which recording was looked up, and what was found) read off the main
        // thread: the first list mapped asks it per song.
        com.music.spotui.data.art.Artwork.warm()
        com.music.spotui.data.offline.OfflineDownloader.resumePending()
        // Episodes have their own queue and their own file: resumed the same way.
        com.music.spotui.data.offline.PodcastDownloader.resumePending()
        // Installed extensions: each enabled one loads in its own sandbox, off the main thread.
        com.music.spotui.extensions.Extensions.init(application)
        // Live Radio: its own setting and favorites file (see com.music.spotui.radio).
        com.music.spotui.radio.RadioFeaturePref.init(application)
        com.music.spotui.radio.RadioFavoritesStore.init(application)
        // SponsorBlock for podcasts: idle until turned on in the settings.
        com.music.spotui.podcast.SponsorSkip.init()
        // The DJ between songs: its voice is prepared now if the setting is on (nothing otherwise).
        com.music.spotui.audio.dj.DjHost.start()
    }

    val api: Api by lazy { Api(app) }
    val repository: AppRepository by lazy { AppRepository(api) }
    val currentSongState: CurrentSongState by lazy { CurrentSongState() }
}
