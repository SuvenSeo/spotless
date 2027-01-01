package com.music.spotui.ui.immersive.pages

import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.data.preferences.TransitionPref
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.DownloadQuality
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.data.preferences.HideHomeBarPref
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.StudioLayoutPref
import com.music.spotui.ui.immersive.StudioLayout
import com.music.spotui.ui.immersive.studioHomeActive
import com.music.spotui.data.preferences.StreamingQuality
import com.music.spotui.data.preferences.getDownloadQuality
import com.music.spotui.data.preferences.getStreamingQuality
import com.music.spotui.data.preferences.setDownloadQuality
import com.music.spotui.data.preferences.setStreamingQuality
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.installedRoute
import com.music.spotui.ui.screens.SourcesSetupBlock
import com.music.spotui.ui.theme.families
import com.music.spotui.ui.theme.previewTitleFamily
import com.music.spotui.ui.theme.sampleRes
import com.music.spotui.ui.theme.nameRes
import com.music.spotui.ui.screens.SettingsSearch
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where the Immersive Settings are: the list of categories, one category, or a choice inside it. */
internal enum class SettingsPage { Root, Playback, Sources, Lyrics, StreamingWifi, StreamingCell, Downloads, DownloadQuality, Storage, Data, Display, Look, Font, HomeLayout, HomeHeader, Rotation, Language, LyricsLanguage, App, Accounts }

private val StreamingChoices = listOf(
    Triple(StreamingQuality.AUTO, R.string.quality_streaming_auto, R.string.quality_streaming_auto_detail),
    Triple(StreamingQuality.LOW, R.string.quality_streaming_low, R.string.quality_streaming_low_detail),
    Triple(StreamingQuality.NORMAL, R.string.quality_streaming_normal, R.string.quality_streaming_normal_detail),
    Triple(StreamingQuality.HIGH, R.string.quality_streaming_high, R.string.quality_streaming_high_detail),
    // Offered with a Premium account only (see the page below).
    Triple(StreamingQuality.VERY_HIGH, R.string.quality_streaming_very_high, R.string.quality_streaming_very_high_detail),
)

private val DownloadChoices = listOf(
    Triple(DownloadQuality.OFF, R.string.quality_download_off, R.string.quality_download_off_detail),
    Triple(DownloadQuality.SMALL, R.string.quality_download_small, R.string.quality_download_small_detail),
    Triple(DownloadQuality.CD, R.string.quality_download_cd, R.string.quality_download_cd_detail),
    Triple(DownloadQuality.HI_RES, R.string.quality_download_hires, R.string.quality_download_hires_detail),
    Triple(DownloadQuality.ASK, R.string.quality_download_ask, R.string.quality_download_ask_detail),
)

/**
 * Settings of the Immersive look, replacing the Classic `SettingsScreen`: the same preferences
 * and actions (every switch writes through the same stores) as iOS-style inset groups, one page
 * per category and one for each choice (quality, language, look...). A pushed page slides in on a
 * spring and back leaves it; with "reduce motion" pages switch immediately.
 */
@Composable
fun ImmersiveSettingsScreen(navController: NavController) {
    // The pages pushed so far, so back pops one before it leaves Settings.
    // Saved by name, so a recreation (a language change, say) keeps the page the user is on.
    val stack = rememberSaveable(
        saver = listSaver(
            save = { list -> list.map { it.name } },
            restore = { names -> names.mapNotNull { n -> SettingsPage.entries.firstOrNull { it.name == n } }.toMutableStateList() },
        ),
    ) { mutableStateListOf<SettingsPage>() }
    val page = stack.lastOrNull() ?: SettingsPage.Root
    val manifestRows = rememberSettingsMetadata()
    // A page opened from a search hit shows every row, so the row searched for is there; back
    // on the first page, Settings goes back to the essential rows.
    androidx.compose.runtime.LaunchedEffect(page) { if (page == SettingsPage.Root) revealAll = false }
    val reduce = rememberReduceMotion()
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    val liveFluid by androidx.compose.runtime.rememberUpdatedState(fluid)
    val direction = if (androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1
    val motion = remember { SeekableTransitionState(page) }
    val transition = rememberTransition(motion, label = "settings pages")
    val pageState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var searchPage by rememberSaveable { mutableStateOf<String?>(null) }
    var searchGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var gesture by remember { mutableStateOf<Any?>(null) }
    var restore by remember { mutableStateOf(0) }
    var closing by remember { mutableStateOf(false) }
    var pushing by remember { mutableStateOf(true) }
    // AnimatedContent keeps the outgoing page alive. An event from an old page (or a
    // second Back before recomposition) must not push a duplicate or pop a different page.
    fun pop(from: SettingsPage) {
        if (closing || stack.lastOrNull() != from) return
        closing = true
        pushing = false
        stack.removeAt(stack.lastIndex)
        if (searchPage == from.name) {
            searchPage = null
            searchGroup = null
        }
    }
    val nested = page != SettingsPage.Root
    BackHandler(enabled = (nested || closing) && !fluid) { if (gesture == null) pop(page) }
    PredictiveBackHandler(enabled = (nested || closing) && fluid) { events ->
        if (gesture != null || closing) {
            // Compose requires collecting even a Back event intentionally consumed by this layer.
            events.collect { }
            return@PredictiveBackHandler
        }
        val from = page
        val previous = stack.getOrNull(stack.lastIndex - 1) ?: SettingsPage.Root
        val token = Any()
        gesture = token
        pushing = false
        try {
            events.collect { event ->
                if (liveFluid && gesture === token && stack.lastOrNull() == from) {
                    motion.seekTo(event.progress.coerceIn(0f, 1f), previous)
                }
            }
            if (gesture === token) pop(from)
        } finally {
            if (gesture === token) {
                gesture = null
                restore++
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(page, reduce, gesture, restore) {
        if (reduce) motion.snapTo(page)
        else if (gesture == null) motion.animateTo(page)
        if (gesture == null) closing = false
    }
    transition.AnimatedContent(
        modifier = Modifier.fillMaxSize().background(Immersive.Page),
        transitionSpec = {
            when {
                reduce -> EnterTransition.None togetherWith ExitTransition.None
                fluid && !pushing ->
                    (slideInHorizontally(tween(250)) { -direction * it / 3 } togetherWith
                        slideOutHorizontally(tween(250)) { direction * it }).apply { targetContentZIndex = -1f }
                fluid ->
                    slideInHorizontally(tween(250)) { direction * it } togetherWith
                        slideOutHorizontally(tween(250)) { -direction * it / 3 }
                !pushing ->
                    (slideInHorizontally(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)) { -direction * it / 3 } + fadeIn(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS))) togetherWith
                        (slideOutHorizontally(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)) { direction * it } + fadeOut(tween(160)))
                else ->
                    (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1))) { direction * it } + fadeIn(tween(160))) togetherWith
                        (slideOutHorizontally(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)) { -direction * it / 3 } + fadeOut(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)))
            }
        },
    ) { p ->
        val interactive = p == page && gesture == null && !closing
        // The revealed page is a visual preview, not a new traffic target until commit.
        val input = if (interactive) Modifier else Modifier
            .semantics { hideFromAccessibility() }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        Box(Modifier.fillMaxSize().background(Immersive.Page).then(input)) {
            pageState.SaveableStateProvider(p.name) {
                val open: (SettingsPage) -> Unit = { next ->
                    if (gesture == null && !closing && (stack.lastOrNull() ?: SettingsPage.Root) == p && next != p) {
                        pushing = true
                        stack += next
                    }
                }
                val back: () -> Unit = {
                    if (gesture != null || closing) Unit
                    else if (p != SettingsPage.Root) pop(p)
                    else if (stack.isEmpty() && navController.currentDestination?.route ==
                        com.music.spotui.ui.navigation.Routes.Settings.route) navController.popBackStack()
                }
                val pendingTitle = if (manifestRows == null) when (p) {
                    SettingsPage.Playback -> R.string.settings_section_playback
                    SettingsPage.Sources -> R.string.settings_sources_tab
                    SettingsPage.Downloads -> R.string.settings_section_downloads
                    else -> null
                } else null
                if (pendingTitle != null) {
                    ImmersivePage(title = stringResource(pendingTitle), onBack = back) {
                        immersiveBlock("settings:loading") {
                            androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Immersive.Accent)
                        }
                    }
                    return@SaveableStateProvider
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalSettingsFocusGroup provides searchGroup.takeIf { searchPage == p.name && interactive },
                ) {
                    when (p) {
                        SettingsPage.Root -> SettingsRoot(navController, open, back, manifestRows != null, p == page && gesture == null && !closing) { destination, group ->
                            searchPage = destination
                            searchGroup = group
                        }
                        SettingsPage.Playback -> PlaybackPage(navController, open, back)
                        SettingsPage.Sources -> SourcesPage(navController, back, manifestRows.orEmpty())
                        SettingsPage.Lyrics -> LyricsPage(open, back)
                        SettingsPage.StreamingWifi -> StreamingPage(cellular = false, back)
                        SettingsPage.StreamingCell -> StreamingPage(cellular = true, back)
                        SettingsPage.Downloads -> DownloadsPage(navController, open, back)
                        SettingsPage.DownloadQuality -> DownloadQualityPage(back)
                        SettingsPage.Storage -> StoragePage(back)
                        SettingsPage.Data -> DataPage(back)
                        SettingsPage.Display -> DisplayPage(open, back)
                        SettingsPage.Look -> LookPage(back)
                        SettingsPage.Font -> FontPage(back)
                        SettingsPage.HomeLayout -> HomeLayoutPage(back)
                        SettingsPage.HomeHeader -> HomeHeaderPage(back)
                        SettingsPage.Rotation -> RotationPage(back)
                        SettingsPage.Language -> LanguagePage(back)
                        SettingsPage.LyricsLanguage -> LyricsLanguagePage(back)
                        SettingsPage.App -> AppPage(navController, open, back)
                        SettingsPage.Accounts -> AccountsPage(back)
                    }
                }
            }
        }
    }
    // A source installed from Playback: the same prompt the Extensions screen shows.
    com.music.spotui.ui.screens.InstallPrompt()
}

@Composable
private fun SettingsRoot(
    navController: NavController, open: (SettingsPage) -> Unit, back: () -> Unit, ready: Boolean, active: Boolean,
    onFocus: (String, String?) -> Unit,
) {
    val audioLine = if (ready) com.music.spotui.ui.screens.sourceLineSummary(app.myspoti.extensions.Action.AUDIO_SOURCE) else null
    // The search button: a field over the page, the rows of every page it finds, a tap opens one.
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun closeSearch() {
        keyboard?.hide()
        focusManager.clearFocus()
        query = null
    }
    BackHandler(enabled = active && query != null) { closeSearch() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val resources = ctx.resources
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales.toLanguageTags()
    val index = if (query != null) androidx.compose.runtime.key(resources, locale) {
        androidx.compose.runtime.produceState<SettingsSearch.Index?>(null) {
            value = withContext(Dispatchers.Default) {
                SettingsSearch.Index(SettingsSearch.immersive) { resources.getString(it) }
            }
        }.value
    } else null
    val hits = remember(index, query) { index?.find(query.orEmpty()).orEmpty() }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    ImmersivePage(
        title = stringResource(R.string.settings_title), onBack = { if (active) { if (query != null) closeSearch() else back() } },
        actions = {
            com.music.spotui.ui.immersive.shell.ImmersiveBarAction(
                Icons.Rounded.Search, stringResource(R.string.settings_search), onClick = { if (active) { if (query == null) query = "" else closeSearch() } },
            )
        },
    ) {
        query?.let { q ->
            immersiveBlock("search") {
                com.music.spotui.ui.immersive.components.ImmersiveSearchField(
                    query = q, onQueryChange = { query = it }, onSubmit = {}, focusRequester = focus,
                    placeholder = stringResource(R.string.settings_search_hint),
                )
                androidx.compose.runtime.LaunchedEffect(active) { if (active) runCatching { focus.requestFocus() } }
            }
            if (q.isNotBlank()) {
                if (index == null) immersiveBlock("search:loading") {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Immersive.Accent)
                } else if (hits.isEmpty()) immersiveBlock("search:none") {
                    Text(stringResource(R.string.settings_search_empty), style = Immersive.Subhead)
                }
                immersiveLazyGroup("search:hits", hits, rowKey = { it.title.toString() }) { h ->
                    ImmersiveGroupRow(
                        stringResource(h.title), detail = if (h.detail != 0) stringResource(h.detail) else null, chevron = true,
                        onClick = {
                            if (active) {
                                closeSearch()
                                if (h.route != null) navController.navigate(h.route) { launchSingleTop = true }
                                else when (h.place) {
                                    "Equalizer" -> {
                                        navController.currentBackStackEntry?.savedStateHandle?.set(
                                            com.music.spotui.ui.screens.SettingsSearchGroupKey, h.group,
                                        )
                                        navController.navigate(com.music.spotui.ui.navigation.Routes.Equalizer.route)
                                    }
                                    "History" -> navController.navigate(com.music.spotui.ui.navigation.Routes.History.route)
                                    else -> {
                                        revealAll = true
                                        onFocus(h.place, h.group)
                                        open(SettingsPage.valueOf(h.place))
                                    }
                                }
                            }
                        },
                    )
                }
                return@ImmersivePage
            }
        }
        // Playback and audio sources come first.
        immersiveGroup("root") {
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_playback), icon = Icons.Rounded.PlayArrow, chevron = true, onClick = { open(SettingsPage.Playback) }) }
            row {
                ImmersiveGroupRow(stringResource(R.string.settings_sources_tab), icon = Icons.Rounded.Extension, chevron = true,
                    detail = audioLine ?: stringResource(R.string.settings_sources_detail), onClick = { open(SettingsPage.Sources) })
            }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_downloads), icon = Icons.Rounded.Download, chevron = true, onClick = { open(SettingsPage.Downloads) }) }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_lyrics), icon = Icons.Rounded.Lyrics, chevron = true, onClick = { open(SettingsPage.Lyrics) }) }
        }
        immersiveGroup("more") {
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_display), icon = Icons.Rounded.Palette, chevron = true, onClick = { open(SettingsPage.Display) }) }
            if (app.myspoti.engine.BuildConfig.SPOTLESS_MARKETPLACE_ENABLED) row {
                ImmersiveGroupRow(stringResource(R.string.curated_title),
                    detail = stringResource(R.string.curated_marketplace_entry_detail),
                    icon = Icons.Rounded.Extension, chevron = true,
                    onClick = {
                        navController.navigate(Routes.Marketplace.route) { launchSingleTop = true }
                    })
            }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_data), icon = Icons.Rounded.SignalCellularAlt, chevron = true, onClick = { open(SettingsPage.Data) }) }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.history_hub_title), detail = stringResource(R.string.history_hub_detail),
                    icon = Icons.Rounded.Analytics, chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.YourHistoryRoute.route) },
                )
            }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_storage), icon = Icons.Rounded.Storage, chevron = true, onClick = { open(SettingsPage.Storage) }) }
            row { ImmersiveGroupRow(stringResource(R.string.transfer_title), icon = Icons.Rounded.SwapVert, chevron = true, onClick = { navController.navigate(com.music.spotui.ui.navigation.transferRoute("import")) }) }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_app), icon = Icons.Rounded.Info, chevron = true, onClick = { open(SettingsPage.App) }) }
        }
        immersiveGroup("accounts") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.accounts_title), detail = com.music.spotui.ui.components.switchAccountDetail(),
                    icon = Icons.Rounded.Person, chevron = true, onClick = { open(SettingsPage.Accounts) },
                )
            }
        }
        // Essentials (the default) leaves out the rows few people change; search finds them all.
        immersiveGroup("show-all", footerRes = R.string.settings_show_all_detail) {
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_show_all_title),
                    checked = !com.music.spotui.data.preferences.SettingsEssentialsPref.on,
                    onChecked = { com.music.spotui.data.preferences.SettingsEssentialsPref.set(ctx, !it) },
                )
            }
        }
    }
}

/** Set while a page opened from Settings' search is showing: every row is shown there. */
private var revealAll by mutableStateOf(false)

/** Essentials view: the rows few people change stay out of the pages until "Show every setting". */
private val essentials: Boolean get() = com.music.spotui.data.preferences.SettingsEssentialsPref.on && !revealAll

private typealias ExtensionRows = List<Pair<com.music.spotui.extensions.InstalledExtension, String>>

/**
 * Source-line and placement helpers also resolve manifests. Prime once for
 * Settings, not separately in every helper. Reordering, toggling a setting
 * or typing must not restart this work; a replacement or language change must.
 */
@Composable
private fun rememberSettingsMetadata(): ExtensionRows? {
    val registry by com.music.spotui.extensions.Extensions.registry.collectAsStateWithLifecycle()
    val installed = registry.extensions
    if (installed.isEmpty()) return emptyList()
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales.toLanguageTags()
    val versions = remember(installed) { installed.map { it.id to it.sha256 } }
    return androidx.compose.runtime.key(versions, locale) {
        androidx.compose.runtime.produceState<ExtensionRows?>(null) {
            value = withContext(Dispatchers.IO) {
                installed.mapNotNull { e ->
                    com.music.spotui.extensions.Extensions.manifest(e.id)?.settings?.takeIf { it.isNotEmpty() }
                        ?.let { settings -> e to settings.joinToString { it.label } }
                }
            }
        }.value
    }
}

/**
 * The sources, on a page of their own (they were at the bottom of Playback and of Downloads):
 * which extension plays first and which downloads first, the extensions' own settings, and
 * the list of extensions.
 */
@Composable
private fun SourcesPage(navController: NavController, back: () -> Unit, withSettings: ExtensionRows) {
    val none = com.music.spotui.extensions.Extensions.sources(app.myspoti.extensions.Action.AUDIO_SOURCE).isEmpty() &&
        com.music.spotui.extensions.Extensions.sources(app.myspoti.extensions.Action.DOWNLOAD_SOURCE).isEmpty()
    ImmersivePage(title = stringResource(R.string.settings_sources_tab), onBack = back) {
        sourcesGroup(app.myspoti.extensions.Action.AUDIO_SOURCE, navController)
        sourcesGroup(app.myspoti.extensions.Action.DOWNLOAD_SOURCE, navController)
        // The installed extensions that declare settings, each opening its page.
        immersiveGroup("extension-settings", headerRes = if (withSettings.isEmpty()) null else R.string.ext_settings_header) {
            withSettings.forEach { (e, settings) ->
                row {
                    ImmersiveGroupRow(
                        e.name, detail = settings, chevron = true,
                        onClick = { navController.navigate(installedRoute(e.id)) },
                    )
                }
            }
        }
        immersiveGroup("extensions", footerRes = if (none) R.string.settings_sources_none else null) {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.extensions_title), detail = stringResource(R.string.extensions_row_detail),
                    icon = Icons.Rounded.Extension, chevron = true,
                    onClick = { navController.navigate(Routes.Extensions.route) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Playback

private fun immersiveSourceLook() = com.music.spotui.ui.screens.SourceLook(
    Immersive.Text, Immersive.TextSecondary, Immersive.Accent, Immersive.BodyStrong, Immersive.Caption)

/** The order a source action asks extensions in, as a card ([com.music.spotui.ui.screens.SourceOrderList]); nothing without any such extension. */
private fun androidx.compose.foundation.lazy.LazyListScope.sourcesGroup(action: app.myspoti.extensions.Action, navController: NavController) {
    if (com.music.spotui.extensions.Extensions.sources(action).isEmpty()) return
    val audio = action == app.myspoti.extensions.Action.AUDIO_SOURCE
    immersiveGroup("sources:${action.key}",
        headerRes = if (audio) R.string.sources_audio_title else R.string.sources_download_title,
        footerRes = if (audio) R.string.sources_audio_footer else R.string.sources_download_footer) {
        row {
            com.music.spotui.ui.screens.SourceOrderList(action, spotifyLast = audio, look = immersiveSourceLook(),
                onOpen = { navController.navigate(com.music.spotui.ui.screens.installedRoute(it)) },
                rowPadding = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
}

/** Where the order of [action] is now: one row, with that order in a line, to the Sources page. */
private fun androidx.compose.foundation.lazy.LazyListScope.sourcesLink(action: app.myspoti.extensions.Action, open: (SettingsPage) -> Unit) {
    if (com.music.spotui.extensions.Extensions.sources(action).isEmpty()) return
    immersiveGroup("sources-link:${action.key}") {
        row {
            ImmersiveGroupRow(
                stringResource(if (action == app.myspoti.extensions.Action.AUDIO_SOURCE) R.string.sources_audio_title else R.string.sources_download_title),
                detail = com.music.spotui.ui.screens.sourceLineSummary(action), chevron = true, onClick = { open(SettingsPage.Sources) },
            )
        }
    }
}

@Composable
private fun PlaybackPage(navController: NavController, open: (SettingsPage) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val flacOnly = com.music.spotui.data.preferences.StrictLosslessPref.onlyEnabled
    // Both controls belong to the listener. Explain an incompatible choice; never overwrite it.
    val smoothDetail = if (TransitionPref.smooth && (EqualizerPref.skipSilence || EqualizerPref.speed != 1f))
        R.string.settings_smooth_transitions_blocked else R.string.settings_smooth_transitions_detail
    val wifi = getStreamingQuality(ctx, false)
    val cell = getStreamingQuality(ctx, true)
    val label = { q: StreamingQuality -> StreamingChoices.first { it.first == q }.second }
    var headsetSkip by remember { mutableStateOf(app.myspoti.host.android.PlaybackService.skipsOnEpisodes(ctx)) }
    var keepPlaying by remember { mutableStateOf(app.myspoti.host.android.PlaybackService.keepsPlayingOnClose(ctx)) }
    var maxQuality by remember { mutableStateOf(com.music.spotui.data.preferences.isMaxQuality(ctx)) }
    // The first source of the audio order, when it is an extension announcing settings here:
    // they show, and Spotify's quality (kept, still used for what Spotify plays) leaves the screen.
    val registry by com.music.spotui.extensions.Extensions.registry.collectAsStateWithLifecycle()
    // A source picked in the player for this session leads too ([com.music.spotui.extensions.SessionSource]).
    val session by com.music.spotui.extensions.Extensions.sessionSource.collectAsStateWithLifecycle()
    val ext = remember(registry, session) { com.music.spotui.extensions.Extensions.sectionPlacement(app.myspoti.extensions.SettingSection.PLAYBACK) }
    val extHeader = ext?.let { stringResource(R.string.ext_section_settings, it.name) }
    ImmersivePage(title = stringResource(R.string.settings_section_playback), onBack = back) {
        // What plays now, and where its order is changed: at the top, where a source is looked for
        // before anything else in Playback.
        immersiveGroup("sources-setup", headerRes = R.string.sources_setup_title) {
            row {
                SourcesSetupBlock(immersiveSourceLook(), onOpenOrder = { open(SettingsPage.Sources) },
                    onOpenExtension = { navController.navigate(com.music.spotui.ui.screens.installedRoute(it)) })
            }
        }
        // Keep the one switch easy to reach even when a source has a long list of settings.
        immersiveGroup("smooth-transitions", footerRes = smoothDetail) {
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_smooth_transitions_title),
                    checked = TransitionPref.smooth,
                    onChecked = { TransitionPref.setSmooth(ctx, it) },
                )
            }
        }
        if (ext != null && extHeader != null) extensionSectionGroup(ext, extHeader)
        if (ext?.hidesAppQuality != true) immersiveGroup("quality", footerRes = R.string.quality_streaming_detail) {
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.quality_max_title),
                    checked = maxQuality,
                    onChecked = {
                        maxQuality = it
                        com.music.spotui.data.preferences.setMaxQuality(ctx, it)
                    },
                    detail = stringResource(R.string.quality_max_detail),
                )
            }
            // The two per-network levels answer for nothing while the switch above decides.
            if (!maxQuality) {
                row { ImmersiveGroupRow(stringResource(R.string.quality_streaming_wifi_title), value = stringResource(label(wifi)), chevron = true, onClick = { open(SettingsPage.StreamingWifi) }) }
                row { ImmersiveGroupRow(stringResource(R.string.quality_streaming_cell_title), value = stringResource(label(cell)), chevron = true, onClick = { open(SettingsPage.StreamingCell) }) }
            }
        }
        immersiveGroup("playback") {
            // The DJ between songs: a line from your own history, spoken under the music. The
            // switch is Introductions; the history lines are the same row pressed again, which
            // the player's own disc also cycles.
            row {
                val dj = com.music.spotui.data.preferences.DjPref.strength
                ImmersiveSwitchRow(
                    stringResource(R.string.immersive_setting_spoken_intros),
                    checked = dj != com.music.spotui.data.dj.DjStrength.OFF,
                    onChecked = {
                        com.music.spotui.data.preferences.DjPref.setStrength(
                            ctx,
                            if (it) com.music.spotui.data.dj.DjStrength.INTRODUCTIONS else com.music.spotui.data.dj.DjStrength.OFF,
                        )
                    },
                    detail = stringResource(
                        when (dj) {
                            com.music.spotui.data.dj.DjStrength.OFF -> R.string.settings_dj_detail
                            com.music.spotui.data.dj.DjStrength.INTRODUCTIONS -> R.string.settings_dj_introductions
                            com.music.spotui.data.dj.DjStrength.HISTORY -> R.string.settings_dj_history
                        },
                    ),
                )
            }
            if (!essentials) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.strict_lossless_title),
                    detail = stringResource(R.string.strict_lossless_detail),
                    checked = com.music.spotui.data.preferences.StrictLosslessPref.enabled,
                    onChecked = { com.music.spotui.data.preferences.StrictLosslessPref.set(ctx, it) },
                )
            }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.flac_only_title),
                    detail = stringResource(R.string.flac_only_detail),
                    checked = flacOnly,
                    onChecked = { com.music.spotui.data.preferences.StrictLosslessPref.setOnly(ctx, it) },
                )
            }
            if (flacOnly) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.flac_skip_unavailable_title),
                    detail = stringResource(R.string.flac_skip_unavailable_detail),
                    checked = com.music.spotui.data.preferences.StrictLosslessPref.skipUnavailableEnabled,
                    onChecked = { com.music.spotui.data.preferences.StrictLosslessPref.setSkipUnavailable(ctx, it) },
                )
            }
            if (!essentials) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.parallel_flac_title),
                    detail = stringResource(R.string.parallel_flac_detail),
                    checked = com.music.spotui.data.preferences.StrictLosslessPref.parallelEnabled,
                    onChecked = { com.music.spotui.data.preferences.StrictLosslessPref.setParallel(ctx, it) },
                )
            }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_autoplay_title),
                    checked = com.music.spotui.data.preferences.AutoplayPref.on,
                    onChecked = { com.music.spotui.data.preferences.AutoplayPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_autoplay_detail),
                )
            }
            // Asks for the notification permission, and says when it is missing.
            if (!essentials) row { com.music.spotui.ui.immersive.components.ReleaseNotifyRow() }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.myspoti_shuffle_title),
                    checked = com.music.spotui.data.preferences.AppShufflePref.on,
                    onChecked = { com.music.spotui.data.preferences.AppShufflePref.set(ctx, it) },
                    detail = stringResource(R.string.myspoti_shuffle_detail),
                )
            }
            // The local player's equalizer, speed and silence skipping (never Spotify's own songs).
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.equalizer_title), detail = stringResource(R.string.equalizer_settings_detail),
                    value = if (com.music.spotui.data.preferences.EqualizerPref.enabled) stringResource(com.music.spotui.ui.screens.eqPresetLabel(com.music.spotui.data.preferences.EqualizerPref.preset)) else null,
                    chevron = true, onClick = { navController.navigate(Routes.Equalizer.route) },
                )
            }
            // Bit-perfect USB (Android 14 and later): what it does, then where it stands now.
            if (!essentials && com.music.spotui.audio.BitPerfect.supported()) row {
                val bp = com.music.spotui.audio.BitPerfect
                ImmersiveSwitchRow(
                    stringResource(R.string.bit_perfect_title),
                    checked = bp.on,
                    onChecked = { bp.set(ctx, it) },
                    detail = when (val st = bp.state) {
                        com.music.spotui.audio.BitPerfect.State.Off -> stringResource(R.string.bit_perfect_detail)
                        com.music.spotui.audio.BitPerfect.State.NoDac -> stringResource(R.string.bit_perfect_no_dac)
                        com.music.spotui.audio.BitPerfect.State.EffectsOn -> stringResource(R.string.bit_perfect_effects)
                        com.music.spotui.audio.BitPerfect.State.Ready -> stringResource(R.string.bit_perfect_ready)
                        is com.music.spotui.audio.BitPerfect.State.Playing -> stringResource(R.string.bit_perfect_playing, st.bits, bp.khz(st.sampleRate))
                        is com.music.spotui.audio.BitPerfect.State.NotThisSong -> stringResource(R.string.bit_perfect_not_this, st.bits, bp.khz(st.sampleRate))
                    },
                )
            }
        }
        // What keeps the music going and what the headset buttons do.
        immersiveGroup("controls", headerRes = R.string.settings_section_controls) {
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_keep_playing_title), checked = keepPlaying,
                    onChecked = { keepPlaying = it; app.myspoti.host.android.PlaybackService.setKeepsPlayingOnClose(ctx, it) },
                    detail = stringResource(R.string.settings_keep_playing_detail),
                )
            }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_headset_skip_title), checked = headsetSkip,
                    onChecked = { headsetSkip = it; app.myspoti.host.android.PlaybackService.setSkipsOnEpisodes(ctx, it) },
                    detail = stringResource(R.string.settings_headset_skip_detail),
                )
            }
        }
        // What other devices see of this phone, and a Jam joined here.
        if (!essentials) immersiveGroup("connect", headerRes = R.string.settings_section_connect) {
            // Songs an extension streams, played by Spotify too (unheard): counted there, seen by Connect.
            if (com.music.spotui.extensions.Extensions.sources(app.myspoti.extensions.Action.AUDIO_SOURCE).isNotEmpty()) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_connect_mirror_title),
                    checked = com.music.spotui.data.preferences.ConnectMirrorPref.on,
                    onChecked = { com.music.spotui.data.preferences.ConnectMirrorPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_connect_mirror_detail),
                )
            }
            // Downloaded songs, played from their files online, played by Spotify too (unheard), as an extension's.
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_download_sync_title),
                    checked = com.music.spotui.data.preferences.DownloadSyncPref.on,
                    onChecked = { com.music.spotui.data.preferences.DownloadSyncPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_download_sync_detail),
                )
            }
        }
        immersiveGroup("library", headerRes = R.string.settings_section_library) {
            // Download rules, and the party room: both live outside Settings and are reached here.
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_smart_downloads_title),
                    detail = stringResource(R.string.settings_smart_downloads_summary),
                    chevron = true,
                    onClick = { navController.navigate(Routes.SmartDownloads.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.immersive_continue_title),
                    detail = stringResource(R.string.handoff_settings_detail),
                    chevron = true,
                    onClick = { navController.navigate(Routes.Handoff.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.party_title),
                    detail = stringResource(R.string.party_settings_detail),
                    chevron = true,
                    onClick = { navController.navigate(Routes.Party.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.queue_ways_title),
                    detail = stringResource(R.string.queue_ways_detail),
                    chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.WaysToPlayRoute.route) },
                )
            }
            // The library's own tools: what you can ask of it, and what it has collected.
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.ask_library_settings_title),
                    detail = stringResource(R.string.ask_library_settings_detail),
                    chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.AskLibraryRoute.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.playlist_doctor_settings_title),
                    detail = stringResource(R.string.playlist_doctor_settings_detail),
                    chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.PlaylistDoctorRoute.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.home_arrange_title),
                    detail = stringResource(R.string.home_arrange_settings_detail),
                    chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.ArrangeHomeRoute.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.mix_title),
                    detail = stringResource(R.string.mix_intro),
                    chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.LivingMixesRoute.route) },
                )
            }
            // Live Radio: adds the pinned Library row under Local Files (see com.music.spotui.radio).
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.live_radio_settings_title),
                    checked = com.music.spotui.radio.RadioFeaturePref.on,
                    onChecked = { com.music.spotui.radio.RadioFeaturePref.set(ctx, it) },
                    detail = stringResource(R.string.live_radio_settings_detail),
                )
            }
            // Songs marked "Not interested": skipped by lists, listed here to be shown again.
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.hidden_songs_title), detail = stringResource(R.string.hidden_songs_detail),
                    chevron = true, onClick = { navController.navigate(Routes.HiddenSongs.route) },
                )
            }
        }
        // Taste match, live run and the other ways out of the app (OutsideSettingsGroup.kt).
        outsideSettingsGroup(navController)
        sourcesLink(app.myspoti.extensions.Action.AUDIO_SOURCE, open)
        // Podcasts: SponsorBlock (SponsorBlockGroup.kt).
        sponsorBlockGroup()
    }
}

/** Lyrics: their sources, word by word or by line, the screen kept on, romanization and translation. */
@Composable
private fun LyricsPage(open: (SettingsPage) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    var wordSync by remember { mutableStateOf(com.music.spotui.data.preferences.isLyricsWordSync(ctx)) }
    var lyricsExtra by remember { mutableStateOf(com.music.spotui.data.preferences.isLyricsExtraSources(ctx)) }
    ImmersivePage(title = stringResource(R.string.settings_section_lyrics), onBack = back) {
        immersiveGroup("lyrics") {
            // Lyrics: word by word (karaoke) first, or line by line with Spotify's first.
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.lyrics_word_sync_title), checked = wordSync,
                    onChecked = {
                        wordSync = it
                        com.music.spotui.data.preferences.setLyricsWordSync(ctx, it)
                        com.music.spotui.data.api.LyricsApi.wordSync = it
                        com.music.spotui.data.api.LyricsApi.forgetAll()
                    },
                    detail = stringResource(if (wordSync) R.string.lyrics_word_sync_on else R.string.lyrics_word_sync_off),
                )
            }
            // NetEase and Genius after Spotify and LRCLIB (also in the lyrics' own menu).
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.lyrics_extra_title), checked = lyricsExtra,
                    onChecked = {
                        lyricsExtra = it
                        com.music.spotui.data.preferences.setLyricsExtraSources(ctx, it)
                        com.music.spotui.data.api.LyricsApi.extraSources = it
                        com.music.spotui.data.api.LyricsApi.extraSourcesOff = !it
                        com.music.spotui.data.api.LyricsApi.forgetAll()
                    },
                    detail = stringResource(R.string.lyrics_extra_summary),
                )
            }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_lyrics_keep_awake_title),
                    checked = com.music.spotui.data.preferences.LyricsKeepAwakePref.on,
                    onChecked = { com.music.spotui.data.preferences.LyricsKeepAwakePref.set(ctx, it) },
                    detail = stringResource(R.string.settings_lyrics_keep_awake_detail),
                )
            }
            // The song in Latin letters under its lines, when the lyrics carry one (as in the lyrics' menu).
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.lyrics_romanization),
                    checked = com.music.spotui.data.preferences.LyricsRomanizationPref.on,
                    onChecked = { com.music.spotui.data.preferences.LyricsRomanizationPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_lyrics_romanization_detail),
                )
            }
            // Genius's explanations of the lines, drawn on them (off by default: the lyrics are plain text).
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_lyrics_genius_title),
                    checked = com.music.spotui.data.preferences.GeniusMeaningsPref.on,
                    onChecked = { com.music.spotui.data.preferences.GeniusMeaningsPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_lyrics_genius_detail),
                )
            }
            row {
                val translateTo = com.music.spotui.data.preferences.getLyricTranslateLang(ctx)
                ImmersiveGroupRow(
                    stringResource(R.string.lyrics_translation_title), detail = stringResource(R.string.lyrics_translation_detail),
                    value = if (translateTo.isEmpty()) stringResource(R.string.language_auto)
                    else com.music.spotui.data.AppLanguage.nativeName(translateTo),
                    chevron = true, onClick = { open(SettingsPage.LyricsLanguage) },
                )
            }
        }
    }
}

@Composable
private fun StreamingPage(cellular: Boolean, back: () -> Unit) {
    val ctx = LocalContext.current
    var current by remember(cellular) { mutableStateOf(getStreamingQuality(ctx, cellular)) }
    // Very high is the Web Player's Premium level: offered with a Premium account, kept while chosen.
    val premium by app.myspoti.spotify.AccountPlan.premium.collectAsState()
    val choices = StreamingChoices.filter { it.first != StreamingQuality.VERY_HIGH || premium == true || current == StreamingQuality.VERY_HIGH }
    val maximumOverrides = com.music.spotui.data.preferences.isMaxQuality(ctx)
    val registry by com.music.spotui.extensions.Extensions.registry.collectAsStateWithLifecycle()
    val source by com.music.spotui.extensions.Extensions.sessionSource.collectAsStateWithLifecycle()
    val sourceOverrides = remember(registry, source) {
        com.music.spotui.extensions.Extensions.sectionPlacement(app.myspoti.extensions.SettingSection.PLAYBACK)?.hidesAppQuality == true
    }
    ImmersivePage(
        title = stringResource(if (cellular) R.string.quality_streaming_cell_title else R.string.quality_streaming_wifi_title),
        onBack = back,
    ) {
        if (maximumOverrides || sourceOverrides) immersiveBlock("quality:overridden") {
            Text(stringResource(if (maximumOverrides) R.string.settings_network_override_search else R.string.settings_network_override_source),
                style = Immersive.Subhead, color = Immersive.Text)
        }
        immersiveGroup("choices", footerRes = R.string.quality_streaming_detail) {
            choices.forEach { (value, label, detail) ->
                row {
                    ImmersiveChoiceRow(stringResource(label), selected = current == value, detail = stringResource(detail),
                        onClick = { current = value; setStreamingQuality(ctx, value, cellular) })
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Downloads

@Composable
private fun DownloadsPage(navController: NavController, open: (SettingsPage) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val quality = getDownloadQuality(ctx)
    val size =android.text.format.Formatter.formatShortFileSize(ctx, com.music.spotui.data.offline.OfflineStore.totalBytes())
    // The first extension of the download order, when it announces settings here; its role quality
    // takes the place of the app's (kept, and still passed to every extension as `quality`).
    val registry by com.music.spotui.extensions.Extensions.registry.collectAsStateWithLifecycle()
    val ext = remember(registry) { com.music.spotui.extensions.Extensions.sectionPlacement(app.myspoti.extensions.SettingSection.DOWNLOADS) }
    val extHeader = ext?.let { stringResource(R.string.ext_section_settings, it.name) }
    ImmersivePage(title = stringResource(R.string.settings_section_downloads), onBack = back) {
        if (ext?.hidesAppQuality != true) immersiveGroup("quality", footerRes = R.string.quality_download_detail) {
            row {
                ImmersiveGroupRow(stringResource(R.string.quality_download_title),
                    value = stringResource(DownloadChoices.first { it.first == quality }.second), chevron = true,
                    onClick = { open(SettingsPage.DownloadQuality) })
            }
        }
        if (ext != null && extHeader != null) extensionSectionGroup(ext, extHeader)
        // Where downloads come from: the download-source extensions, in the order they are asked.
        sourcesLink(app.myspoti.extensions.Action.DOWNLOAD_SOURCE, open)
        if (com.music.spotui.extensions.Extensions.sources(app.myspoti.extensions.Action.DOWNLOAD_SOURCE).isEmpty()) immersiveGroup("source") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.downloads_source_row_title),
                    detail = stringResource(
                        if (com.music.spotui.extensions.Extensions.hasDownloadSource()) R.string.downloads_source_row_on
                        else R.string.downloads_source_row_off,
                    ),
                    chevron = true, onClick = { navController.navigate(Routes.Extensions.route) },
                )
            }
        }
        // A downloaded song's lyrics kept with it, shown without a connection.
        immersiveGroup("lyrics") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_download_lyrics_title), checked = com.music.spotui.data.preferences.LyricsOfflinePref.on,
                    onChecked = { com.music.spotui.data.preferences.LyricsOfflinePref.set(ctx, it) }, detail = stringResource(R.string.settings_download_lyrics_detail))
            }
        }
        // Their space and their removal: in Storage.
        if (com.music.spotui.data.offline.OfflineStore.tracks.isNotEmpty()) immersiveGroup("storage") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_section_storage), detail = stringResource(R.string.downloads_size, size),
                    chevron = true, onClick = { open(SettingsPage.Storage) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Storage

/** What the app keeps on the phone: the media cache's size, the caches (emptied here) and the downloads. */
@Composable
private fun StoragePage(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = com.music.spotui.data.AppStorage
    var ask by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    val offline = com.music.spotui.data.offline.OfflineStore
    var checkingDownloads by remember { mutableStateOf(false) }
    var recentCheck by remember { mutableStateOf(false) }
    val usage by androidx.compose.runtime.produceState<com.music.spotui.data.AppStorage.Usage?>(null, refresh) { value = storage.usage(ctx) }
    val size = android.text.format.Formatter.formatShortFileSize(ctx, com.music.spotui.data.offline.OfflineStore.totalBytes())
    val opened = storage.mediaCacheMbOpen
    val labels = storage.MEDIA_CACHE_CHOICES.associateWith { com.music.spotui.ui.screens.cacheSizeLabel(it) }
    ImmersivePage(title = stringResource(R.string.settings_section_storage), onBack = back) {
        immersiveGroup("media", headerRes = R.string.settings_storage_media_cache,
            footerRes = if (opened != null && opened != storage.mediaCacheMb) R.string.settings_storage_media_cache_restart else R.string.settings_storage_media_cache_detail) {
            storage.MEDIA_CACHE_CHOICES.forEach { mb ->
                row { ImmersiveChoiceRow(labels.getValue(mb), selected = storage.mediaCacheMb == mb, onClick = { storage.chooseMediaCacheMb(mb) }) }
            }
        }
        immersiveGroup("caches") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_storage_clear_cache),
                    detail = usage?.let { stringResource(R.string.settings_storage_clear_cache_detail, android.text.format.Formatter.formatShortFileSize(ctx, it.caches)) },
                    enabled = !clearing,
                    onClick = {
                        clearing = true
                        scope.launch {
                            storage.clearCaches(ctx)
                            clearing = false
                            refresh++
                            com.music.spotui.ui.feedback.Feedback.show(ctx, ctx.getString(R.string.settings_storage_cleared))
                        }
                    },
                )
            }
        }
        immersiveGroup("download-check") {
            row {
                val detail = when (offline.scanStatus) {
                    com.music.spotui.data.offline.OfflineStore.ScanStatus.StorageUnavailable -> R.string.download_scan_unavailable
                    com.music.spotui.data.offline.OfflineStore.ScanStatus.IndexIncomplete -> R.string.download_scan_incomplete
                    else -> if (recentCheck) R.string.download_scan_done else R.string.download_scan_detail
                }
                ImmersiveGroupRow(
                    stringResource(if (checkingDownloads) R.string.download_scan_checking else R.string.download_scan_action),
                    detail = stringResource(detail), enabled = !checkingDownloads, onClick = {
                        checkingDownloads = true
                        scope.launch {
                            try {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { offline.retryScan() }
                                recentCheck = true
                            } finally { checkingDownloads = false }
                        }
                    },
                )
            }
        }
        if (com.music.spotui.data.offline.OfflineStore.tracks.isNotEmpty()) immersiveGroup("remove") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_item_remove_downloads_title), detail = stringResource(R.string.downloads_size, size),
                    destructive = true, onClick = { ask = true },
                )
            }
        }
    }
    if (ask) ImmersiveAlertDialog(
        onDismissRequest = { ask = false },
        title = { Text(stringResource(R.string.settings_storage_remove_downloads_dialog_title), style = Immersive.Headline) },
        text = { Text(stringResource(R.string.playlist_entity_remove_download_dialog_description), style = Immersive.Subhead) },
        confirmButton = {
            TextButton(onClick = { ask = false; com.music.spotui.data.offline.OfflineDownloader.removeAll() }) {
                Text(stringResource(R.string.playlist_entity_remove_download_dialog_positive_button), color = Immersive.Destructive)
            }
        },
        dismissButton = {
            TextButton(onClick = { ask = false }) { Text(stringResource(R.string.add_to_playlist_button_cancel), color = Immersive.AccentInk) }
        },
    )
}

@Composable
private fun DownloadQualityPage(back: () -> Unit) {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(getDownloadQuality(ctx)) }
    ImmersivePage(title = stringResource(R.string.quality_download_title), onBack = back) {
        immersiveGroup("choices", footerRes = R.string.quality_download_detail) {
            DownloadChoices.forEach { (value, label, detail) ->
                row {
                    ImmersiveChoiceRow(stringResource(label), selected = current == value, detail = stringResource(detail),
                        onClick = { current = value; setDownloadQuality(ctx, value) })
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Data and battery

@Composable
private fun DataPage(back: () -> Unit) {
    val ctx = LocalContext.current
    val energy by app.myspoti.power.EnergySettings.state.collectAsStateWithLifecycle()
    // Battery optimization off = music and Connect keep going with the screen off.
    var exempt by remember { mutableStateOf(app.myspoti.power.BatteryExemption.isExempt(ctx)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        exempt = app.myspoti.power.BatteryExemption.isExempt(ctx)
    }
    val history = com.music.spotui.ui.components.rememberClearHistoryUi()
    com.music.spotui.ui.components.ClearHistoryDialog(history)
    val backup = com.music.spotui.ui.components.rememberSettingsBackupUi()
    ImmersivePage(title = stringResource(R.string.settings_section_data), onBack = back) {
        immersiveGroup("data") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.energy_saver_title), checked = energy.manualSaver,
                    onChecked = app.myspoti.power.EnergySettings::setSaver, detail = stringResource(R.string.energy_saver_summary))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.data_saver_title), checked = com.music.spotui.data.DataSaver.enabled,
                    onChecked = com.music.spotui.data.DataSaver::set, detail = stringResource(R.string.data_saver_summary))
            }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.background_playback_title), checked = exempt,
                    onChecked = {
                        if (exempt) ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        else app.myspoti.power.BatteryExemption.request(ctx)
                    },
                    detail = stringResource(if (exempt) R.string.background_playback_on else R.string.background_playback_off),
                )
            }
            // Samsung's "Sleeping apps" is a second list: the app has to be in Never sleeping apps too.
            if (app.myspoti.power.BatteryExemption.isSamsung()) row {
                ImmersiveGroupRow(
                    stringResource(R.string.background_playback_open), detail = stringResource(R.string.background_playback_samsung),
                    chevron = true, onClick = { app.myspoti.power.BatteryExemption.openAppSettings(ctx) },
                )
            }
        }
        immersiveGroup("content-and-history") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.content_hide_podcasts_title),
                    checked = com.music.spotui.data.preferences.ContentFilters.hidePodcasts,
                    onChecked = { com.music.spotui.data.preferences.ContentFilters.setHidePodcasts(ctx, it) },
                    detail = stringResource(R.string.content_hide_podcasts_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.content_hide_explicit_title),
                    checked = com.music.spotui.data.preferences.ContentFilters.hideExplicit,
                    onChecked = { com.music.spotui.data.preferences.ContentFilters.setHideExplicit(ctx, it) },
                    detail = stringResource(R.string.content_hide_explicit_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.content_hide_ai_title),
                    checked = com.music.spotui.data.preferences.ContentFilters.hideAiGuess,
                    onChecked = { com.music.spotui.data.preferences.ContentFilters.setHideAiGuess(ctx, it) },
                    detail = stringResource(R.string.content_hide_ai_detail))
            }
            row {
                ImmersiveGroupRow(stringResource(R.string.history_clear_title),
                    detail = stringResource(R.string.history_clear_detail), onClick = { history.opened = true })
            }
        }
        immersiveGroup("settings-backup", headerRes = R.string.settings_backup_title, footerRes = R.string.settings_backup_detail) {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_backup_export),
                    icon = androidx.compose.material.icons.Icons.Rounded.IosShare,
                    chevron = true,
                    onClick = backup::export,
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_backup_import),
                    icon = androidx.compose.material.icons.Icons.Rounded.ContentPaste,
                    value = backup.status,
                    chevron = true,
                    onClick = { if (!backup.busy) backup.importing = true },
                )
            }
        }
    }
    com.music.spotui.ui.components.SettingsBackupDialog(backup)
}


@Composable
private fun ArtistLikedSongsRow() {
    val ctx = LocalContext.current
    val setting = com.music.spotui.data.preferences.ArtistLikedSongsPref
    ImmersiveSwitchRow(
        stringResource(R.string.settings_artist_liked_songs_title),
        checked = setting.on,
        onChecked = { setting.set(ctx, it) },
        detail = stringResource(R.string.settings_artist_liked_songs_detail),
    )
}

// ---------------------------------------------------------------- Display

@Composable
private fun DisplayPage(open: (SettingsPage) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    var canvasWifiOnly by remember { mutableStateOf(com.music.spotui.data.preferences.isCanvasWifiOnly(ctx)) }
    val energy by app.myspoti.power.EnergySettings.state.collectAsStateWithLifecycle()
    val look = com.music.spotui.data.preferences.LookPref.look
    val rotation = com.music.spotui.data.preferences.OrientationPref.mode
    val language = remember { com.music.spotui.data.AppLanguage.current(ctx) }
    val auto = stringResource(R.string.language_auto)
    ImmersivePage(
        title = stringResource(R.string.settings_section_display),
        onBack = back,
        modifier = Modifier.testTag("spotless_display_settings_list"),
    ) {
        // One tap for a whole look; the switches it is made of are under "Show every setting".
        if (look == com.music.spotui.data.preferences.Look.IMMERSIVE) immersiveGroup("looks", headerRes = R.string.settings_looks_title) { row { CuratedLooksRow() } }
        immersiveGroup("look") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_look_title),
                    value = stringResource(if (look == com.music.spotui.data.preferences.Look.CLASSIC) R.string.look_classic else R.string.look_immersive),
                    chevron = true, onClick = { open(SettingsPage.Look) },
                )
            }
            if (!essentials && look == com.music.spotui.data.preferences.Look.IMMERSIVE) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_spotless_13_look_title),
                    checked = Spotless13LookPref.on,
                    onChecked = { Spotless13LookPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_spotless_13_look_detail),
                )
            }
            if (!essentials && look == com.music.spotui.data.preferences.Look.IMMERSIVE && StudioLayout.current.available) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_studio_layout_title),
                    checked = StudioLayoutPref.requested,
                    onChecked = { StudioLayoutPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_studio_layout_detail),
                )
            }
            row { ThemeModeRow() }
            row { AccentRow(com.music.spotui.data.preferences.Look.IMMERSIVE) }
            // Material You is the Classic look's: this look's colours come from the playing cover.
            if (look == com.music.spotui.data.preferences.Look.CLASSIC && com.music.spotui.data.preferences.DynamicColorPref.available) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_dynamic_color_title), checked = com.music.spotui.data.preferences.DynamicColorPref.on,
                    onChecked = { com.music.spotui.data.preferences.DynamicColorPref.set(ctx, it) }, detail = stringResource(R.string.settings_dynamic_color_detail))
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_font_title),
                    value = stringResource(com.music.spotui.data.preferences.AppFontPref.current(look).nameRes),
                    chevron = true, onClick = { open(SettingsPage.Font) },
                )
            }
        }
        if (look == com.music.spotui.data.preferences.Look.IMMERSIVE) {
            if (!essentials) immersiveGroup("home-screen", headerRes = R.string.settings_home_screen_section) {
                row {
                    val previousHome = com.music.spotui.data.preferences.PreviousHomeLayoutPref
                    ImmersiveSwitchRow(
                        stringResource(R.string.settings_previous_home_layout_title),
                        checked = previousHome.on,
                        onChecked = { previousHome.set(ctx, it) },
                        detail = stringResource(when {
                            studioHomeActive() -> R.string.settings_studio_layout_override
                            Spotless13LookPref.on -> R.string.settings_spotless_13_home_override
                            else -> R.string.settings_previous_home_layout_detail
                        }),
                    )
                }
                row {
                    ImmersiveGroupRow(
                        title = stringResource(R.string.settings_home_layout_title),
                        detail = stringResource(HomeLayoutPref.current.homeTitleRes),
                        chevron = true,
                        onClick = { open(SettingsPage.HomeLayout) },
                    )
                }
                row {
                    ImmersiveGroupRow(
                        title = stringResource(R.string.home_header_title),
                        detail = stringResource(HomeHeaderPref.current.headerTitleRes),
                        chevron = true,
                        onClick = { open(SettingsPage.HomeHeader) },
                    )
                }
                row {
                    ImmersiveSwitchRow(
                        stringResource(R.string.settings_hide_home_bar_title),
                        checked = HideHomeBarPref.on,
                        onChecked = { HideHomeBarPref.set(ctx, it) },
                        detail = stringResource(R.string.settings_hide_home_bar_detail),
                    )
                }
            }
            immersiveGroup("artist-pages", headerRes = R.string.settings_artist_pages_section) {
                row { ArtistLikedSongsRow() }
            }
        }
        immersiveGroup("display") {
            row { com.music.spotui.ui.components.HapticSettingsRow(immersive = true) }
            row {
                val launch = com.music.spotui.data.preferences.LaunchAnimationPref
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_launch_animation_title),
                    checked = launch.on,
                    onChecked = { launch.set(ctx, it) },
                    detail = stringResource(R.string.settings_launch_animation_detail),
                )
            }
            row {
                val fullScreen = com.music.spotui.data.preferences.FullScreenPref
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_full_screen_title),
                    checked = fullScreen.on,
                    onChecked = { fullScreen.set(ctx, it) },
                    detail = stringResource(R.string.settings_full_screen_detail),
                )
            }
            if (!essentials && look == com.music.spotui.data.preferences.Look.IMMERSIVE) row {
                val fluidMotion = com.music.spotui.data.preferences.FluidMotionPref
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_fluid_motion_title),
                    checked = fluidMotion.on,
                    onChecked = { fluidMotion.set(ctx, it) },
                    detail = stringResource(R.string.settings_fluid_motion_detail),
                )
            }
            // Radio in the bar: off, the tab bar is Home, Library and Search as it always was.
            if (look == com.music.spotui.data.preferences.Look.IMMERSIVE) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_radio_tab_title),
                    checked = com.music.spotui.data.preferences.RadioTabPref.on,
                    onChecked = { com.music.spotui.data.preferences.RadioTabPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_radio_tab_detail),
                )
            }
            // One choice for every bar, sheet and plate: Glass, Frosted or Solid (see TransparencyPref).
            if (look == com.music.spotui.data.preferences.Look.IMMERSIVE) {
                row { TransparencyRow() }
                if (com.music.spotui.ui.immersive.shell.liquidGlassAvailability() != com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.UNSUPPORTED) {
                    row { GlassStrengthRow() }
                }
                if (!essentials) row { AdaptiveLiquidGlassRow() }
                row {
                    ImmersiveSwitchRow(
                        stringResource(R.string.settings_keep_tabs_title),
                        checked = com.music.spotui.data.preferences.KeepTabsPref.on,
                        onChecked = { com.music.spotui.data.preferences.KeepTabsPref.set(ctx, it) },
                        detail = stringResource(R.string.settings_keep_tabs_detail),
                    )
                }
                row {
                    ImmersiveSwitchRow(
                        stringResource(R.string.settings_one_dock_title),
                        checked = com.music.spotui.data.preferences.OneDockPref.on,
                        onChecked = { com.music.spotui.data.preferences.OneDockPref.set(ctx, it) },
                        detail = stringResource(R.string.settings_one_dock_detail),
                    )
                }
            }
            // How presses and the tab pill spring back (see ImmersiveMotion).
            if (look == com.music.spotui.data.preferences.Look.IMMERSIVE && !essentials) row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_bubbly_motion_title),
                    checked = com.music.spotui.data.preferences.BubblyMotionPref.on,
                    onChecked = { com.music.spotui.data.preferences.BubblyMotionPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_bubbly_motion_detail),
                )
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_amoled_theme), checked = energy.blackPreference,
                    onChecked = app.myspoti.power.EnergySettings::setBlackBackground, detail = stringResource(R.string.settings_amoled_theme_subtitle))
            }
            // The looping visuals, as in the Classic settings: off while the energy saver holds them.
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_item_canvas_title),
                    checked = energy.canvasEnabled && !energy.policy.saverEnabled,
                    enabled = !energy.policy.saverEnabled,
                    onChecked = app.myspoti.power.EnergySettings::setCanvasEnabled,
                    detail = stringResource(if (energy.policy.saverEnabled) R.string.energy_saver_summary else R.string.video_settings_canvas_subtitle))
            }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.canvas_wifi_only), checked = canvasWifiOnly,
                    onChecked = { canvasWifiOnly = it; com.music.spotui.data.preferences.setCanvasWifiOnly(ctx, it) },
                    detail = stringResource(R.string.canvas_wifi_only_detail))
            }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_music_video_title), checked = com.music.spotui.data.preferences.MusicVideoPref.on,
                    onChecked = { com.music.spotui.data.preferences.MusicVideoPref.set(ctx, it) }, detail = stringResource(R.string.settings_music_video_detail))
            }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_song_pip_title), checked = com.music.spotui.data.preferences.SongPipPref.on,
                    onChecked = { com.music.spotui.data.preferences.SongPipPref.set(ctx, it) }, detail = stringResource(R.string.settings_song_pip_detail))
            }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_hide_dj_title), checked = com.music.spotui.data.preferences.HideDjPref.on,
                    onChecked = { com.music.spotui.data.preferences.HideDjPref.set(ctx, it) }, detail = stringResource(R.string.settings_hide_dj_detail))
            }
            if (look == com.music.spotui.data.preferences.Look.CLASSIC) {
                row {
                    ImmersiveSwitchRow(stringResource(R.string.settings_player_lyrics_card_title), checked = com.music.spotui.data.preferences.PlayerLyricsCardPref.on,
                        onChecked = { com.music.spotui.data.preferences.PlayerLyricsCardPref.set(ctx, it) }, detail = stringResource(R.string.settings_player_lyrics_card_detail))
                }
            }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_player_source_title), checked = com.music.spotui.data.preferences.PlayerSourceLinePref.on,
                    onChecked = { com.music.spotui.data.preferences.PlayerSourceLinePref.set(ctx, it) }, detail = stringResource(R.string.settings_player_source_detail))
            }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_player_buttons_title), checked = com.music.spotui.data.preferences.PlayerButtonsPref.on,
                    onChecked = { com.music.spotui.data.preferences.PlayerButtonsPref.set(ctx, it) }, detail = stringResource(R.string.settings_player_buttons_detail))
            }
            if (!essentials || look == com.music.spotui.data.preferences.Look.CLASSIC) row { PlayerStyleRow() }
            if (!essentials) row {
                ImmersiveSwitchRow(stringResource(R.string.settings_player_context_wash), checked = com.music.spotui.data.preferences.PlayerBackdropPref.contextWash,
                    onChecked = { com.music.spotui.data.preferences.PlayerBackdropPref.setContextWash(ctx, it) }, detail = stringResource(R.string.settings_player_context_wash_detail))
            }
            if (look == com.music.spotui.data.preferences.Look.IMMERSIVE && !essentials) {
                row {
                    ImmersiveSwitchRow(stringResource(R.string.settings_player_capsule_title), checked = com.music.spotui.data.preferences.PlayerCapsulePref.on,
                        onChecked = { com.music.spotui.data.preferences.PlayerCapsulePref.set(ctx, it) }, detail = stringResource(R.string.settings_player_capsule_detail))
                }
                row {
                    ImmersiveSwitchRow(stringResource(R.string.settings_player_modes_title), checked = com.music.spotui.data.preferences.PlayerModesPref.on,
                        onChecked = { com.music.spotui.data.preferences.PlayerModesPref.set(ctx, it) }, detail = stringResource(R.string.settings_player_modes_detail))
                }
                row {
                    ImmersiveSwitchRow(stringResource(R.string.settings_player_volume_title), checked = com.music.spotui.data.preferences.PlayerVolumePref.on,
                        onChecked = { com.music.spotui.data.preferences.PlayerVolumePref.set(ctx, it) }, detail = stringResource(R.string.settings_player_volume_detail))
                }
            }
        }
        immersiveGroup("layout") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_rotation_title),
                    value = stringResource(rotationLabel(rotation)), chevron = true, onClick = { open(SettingsPage.Rotation) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_item_app_language_title),
                    value = if (language == com.music.spotui.data.AppLanguage.SYSTEM) auto else com.music.spotui.data.AppLanguage.nativeName(language),
                    chevron = true, onClick = { open(SettingsPage.Language) },
                )
            }
        }
    }
}

private fun rotationLabel(mode: String): Int = when (mode) {
    com.music.spotui.data.preferences.OrientationPref.AUTO -> R.string.settings_rotation_auto
    com.music.spotui.data.preferences.OrientationPref.LANDSCAPE -> R.string.settings_rotation_landscape
    else -> R.string.settings_rotation_portrait
}

/**
 * "Transparency": the one choice for how much of the page shows through every bar, sheet and
 * plate. Glass is the refracting material, Frosted the blurred one and Solid the opaque raised
 * material (iOS's Reduce Transparency). It writes the switches the look already reads, so a
 * choice made before 13.6.0 shows here as it was.
 */
@Composable
private fun TransparencyRow() {
    val ctx = LocalContext.current
    val availability = com.music.spotui.ui.immersive.shell.liquidGlassAvailability()
    val current = com.music.spotui.data.preferences.TransparencyPref.current
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_transparency_title), style = Immersive.Body)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Immersive.Separator),
        ) {
            for (step in com.music.spotui.data.preferences.Transparency.entries) {
                val selected = current == step
                val name = stringResource(
                    when (step) {
                        com.music.spotui.data.preferences.Transparency.GLASS -> R.string.settings_transparency_glass
                        com.music.spotui.data.preferences.Transparency.FROSTED -> R.string.settings_transparency_frosted
                        com.music.spotui.data.preferences.Transparency.SOLID -> R.string.settings_transparency_solid
                    },
                )
                val enabled = step != com.music.spotui.data.preferences.Transparency.GLASS ||
                    availability != com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.UNSUPPORTED
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) Immersive.Text.copy(alpha = 0.16f) else Color.Transparent)
                        .semantics {
                            contentDescription = name
                            role = Role.RadioButton
                            this.selected = selected
                        }
                        .clickable(enabled = enabled) { com.music.spotui.data.preferences.TransparencyPref.set(ctx, step) }
                        .heightIn(min = 48.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) {
                    Text(
                        name,
                        style = Immersive.Subhead.copy(
                            color = when {
                                selected -> Immersive.Text
                                enabled -> Immersive.TextSecondary
                                else -> Immersive.TextTertiary
                            },
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            stringResource(
                when (availability) {
                    com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.UNSUPPORTED -> R.string.settings_glass_below_12
                    com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.REDUCED -> R.string.settings_glass_eased
                    com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.AVAILABLE -> R.string.settings_transparency_detail
                },
            ),
            style = Immersive.Caption.copy(color = Immersive.TextTertiary),
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/**
 * "Appearance": the Immersive look's ground, in the three choices iOS gives a look. Dark is the
 * look as it was, Light a white page with near-black words, System whatever the phone asks for.
 */
@Composable
private fun ThemeModeRow() {
    val ctx = LocalContext.current
    val pref = com.music.spotui.data.preferences.ThemeModePref
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_appearance_title), style = Immersive.Body)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Immersive.Separator),
        ) {
            for (mode in com.music.spotui.data.preferences.ThemeMode.entries) {
                val selected = pref.mode == mode
                val name = stringResource(
                    when (mode) {
                        com.music.spotui.data.preferences.ThemeMode.DARK -> R.string.settings_appearance_dark
                        com.music.spotui.data.preferences.ThemeMode.LIGHT -> R.string.settings_appearance_light
                        com.music.spotui.data.preferences.ThemeMode.SYSTEM -> R.string.settings_appearance_system
                    },
                )
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) Immersive.Text.copy(alpha = 0.16f) else Color.Transparent)
                        .semantics {
                            contentDescription = name
                            role = Role.RadioButton
                            this.selected = selected
                        }
                        .clickable { pref.set(ctx, mode) }
                        .heightIn(min = 48.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) {
                    Text(
                        name,
                        style = Immersive.Subhead.copy(
                            color = if (selected) Immersive.Text else Immersive.TextSecondary,
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.settings_appearance_detail),
            style = Immersive.Caption.copy(color = Immersive.TextTertiary),
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** The accent colour of one look, for everyone (the same palette the supporter sheet uses). */
@Composable
internal fun AccentRow(look: com.music.spotui.data.preferences.Look) {
    val ctx = LocalContext.current
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.supporter_accent), style = Immersive.Body)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
            for (a in com.music.spotui.data.api.SupportReminder.Accent.defaultOptions) {
                val selected = com.music.spotui.data.api.SupportReminder.accentOf(look) == a
                val name = stringResource(when (a) {
                    com.music.spotui.data.api.SupportReminder.Accent.GREEN -> R.string.color_green
                    com.music.spotui.data.api.SupportReminder.Accent.MYSPOTI_GREEN -> R.string.color_myspoti_green
                    com.music.spotui.data.api.SupportReminder.Accent.BLUE -> R.string.color_blue
                    com.music.spotui.data.api.SupportReminder.Accent.PURPLE -> R.string.color_purple
                    com.music.spotui.data.api.SupportReminder.Accent.PINK -> R.string.color_pink
                    com.music.spotui.data.api.SupportReminder.Accent.ORANGE -> R.string.color_orange
                })
                Box(
                    Modifier.size(48.dp)
                        .semantics { contentDescription = name }
                        .clip(CircleShape)
                        .selectable(selected = selected, role = Role.RadioButton) {
                            com.music.spotui.data.api.SupportReminder.setAccent(ctx, look, a)
                        }
                        .padding(5.dp)
                        .clip(CircleShape).background(a.color)
                        .then(if (selected) Modifier.border(3.dp, Immersive.Text, CircleShape) else Modifier),
                )
            }
        }
        if (look == com.music.spotui.data.preferences.Look.IMMERSIVE) {
            val accent = com.music.spotui.data.api.SupportReminder.Accent.MYSPOTI_GREEN
            val selected = com.music.spotui.data.api.SupportReminder.accentOf(look) == accent
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp)
                    .selectable(selected = selected, role = Role.RadioButton) {
                        com.music.spotui.data.api.SupportReminder.setAccent(ctx, look, accent)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(accent.color)
                        .then(if (selected) Modifier.border(3.dp, Immersive.Text, CircleShape) else Modifier),
                )
                Text(stringResource(R.string.color_myspoti_green), style = Immersive.Body)
            }
        }
    }
}

/**
 * "App font" (both looks): each choice is drawn in itself, name and a sample line, with the one in
 * use ticked. A tap applies it at once, with no restart (see ui/theme/Fonts.kt).
 */
@Composable
internal fun FontPage(back: () -> Unit) {
    val ctx = LocalContext.current
    val current = com.music.spotui.data.preferences.AppFontPref.current(com.music.spotui.data.preferences.LookPref.look)
    val reduce = rememberReduceMotion()
    ImmersivePage(title = stringResource(R.string.settings_font_title), onBack = back) {
        immersiveGroup("fonts", footerRes = R.string.settings_font_footer) {
            com.music.spotui.data.preferences.AppFont.entries.forEach { font ->
                val family = families(font).text
                row {
                    val tick by animateColorAsState(
                        if (font == current) Immersive.Accent else Color.Transparent,
                        animationSpec = if (reduce) snap() else com.music.spotui.ui.immersive.motion.ImmersiveMotion.placementSpring(),
                        label = "font check",
                    )
                    ImmersiveGroupRow(
                        title = stringResource(font.nameRes),
                        detail = stringResource(font.sampleRes),
                        onClick = { com.music.spotui.data.preferences.AppFontPref.set(ctx, font) },
                        titleStyle = Immersive.Body.copy(fontFamily = font.previewTitleFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                        detailStyle = Immersive.Caption.copy(fontFamily = family),
                        trailing = { Icon(Icons.Rounded.Check, null, tint = tick, modifier = Modifier.size(22.dp)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LookPage(back: () -> Unit) {
    val ctx = LocalContext.current
    val current = com.music.spotui.data.preferences.LookPref.look
    ImmersivePage(title = stringResource(R.string.settings_look_title), onBack = back) {
        immersiveGroup("choices") {
            for (l in com.music.spotui.data.preferences.Look.entries) {
                val classic = l == com.music.spotui.data.preferences.Look.CLASSIC
                row {
                    ImmersiveChoiceRow(
                        stringResource(if (classic) R.string.look_classic else R.string.look_immersive),
                        selected = current == l,
                        detail = stringResource(if (classic) R.string.look_classic_detail else R.string.look_immersive_detail),
                        onClick = { com.music.spotui.data.preferences.LookPref.set(ctx, l) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RotationPage(back: () -> Unit) {
    val ctx = LocalContext.current
    val pref = com.music.spotui.data.preferences.OrientationPref
    ImmersivePage(title = stringResource(R.string.settings_rotation_title), onBack = back) {
        immersiveGroup("choices") {
            for ((value, label) in listOf(
                pref.PORTRAIT to R.string.settings_rotation_portrait,
                pref.AUTO to R.string.settings_rotation_auto,
                pref.LANDSCAPE to R.string.settings_rotation_landscape,
            )) {
                row { ImmersiveChoiceRow(stringResource(label), selected = pref.mode == value, onClick = { pref.set(ctx, value) }) }
            }
        }
    }
}

/**
 * "App language": Automatic, then the languages Spotless is translated into, then a group of
 * the partly translated ones, each with how much of the app it covers (the rest shows in English).
 */
@Composable
private fun LanguagePage(back: () -> Unit) {
    val ctx = LocalContext.current
    val current = remember { com.music.spotui.data.AppLanguage.current(ctx) }
    val auto = stringResource(R.string.language_auto)
    val lang = com.music.spotui.data.AppLanguage
    fun label(tag: String) = if (tag == lang.SYSTEM) auto else lang.nativeName(tag)
    val (full, partial) = remember { lang.AVAILABLE.partition { lang.coverage(it) >= lang.TRANSLATED } }
    @Composable
    fun choice(tag: String, detail: String?) = ImmersiveChoiceRow(
        remember(tag, auto) { label(tag) }, selected = tag == current, detail = detail,
        onClick = {
            if (tag != current) {
                lang.apply(ctx, tag)
                // Screens take the new language when the activity is rebuilt.
                generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }
                    .filterIsInstance<android.app.Activity>().firstOrNull()?.recreate()
            }
        },
    )
    ImmersivePage(title = stringResource(R.string.settings_item_app_language_title), onBack = back) {
        immersiveLazyGroup("choices", full, rowKey = { it }) { tag ->
            choice(tag, if (tag == lang.SYSTEM) stringResource(R.string.language_auto_detail) else null)
        }
        immersiveLazyGroup("partial", partial, rowKey = { it },
            headerRes = R.string.language_partial_header, footerRes = R.string.language_partial_footer) { tag ->
            choice(tag, stringResource(R.string.language_partial_percent, lang.coverage(tag)))
        }
    }
}

/** "Translation language" of the lyrics: the app's languages (as "App language"); Automatic is the phone's. */
@Composable
private fun LyricsLanguagePage(back: () -> Unit) {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(com.music.spotui.data.preferences.getLyricTranslateLang(ctx)) }
    val auto = stringResource(R.string.language_auto)
    fun label(tag: String) = if (tag == com.music.spotui.data.AppLanguage.SYSTEM) auto else com.music.spotui.data.AppLanguage.nativeName(tag)
    ImmersivePage(title = stringResource(R.string.lyrics_translation_title), onBack = back) {
        immersiveLazyGroup("choices", com.music.spotui.data.AppLanguage.AVAILABLE, rowKey = { it },
            footerRes = R.string.lyrics_translation_detail) { tag ->
            ImmersiveChoiceRow(remember(tag, auto) { label(tag) }, selected = tag == current,
                onClick = { current = tag; com.music.spotui.data.preferences.setLyricTranslateLang(ctx, tag) })
        }
    }
}

// ---------------------------------------------------------------- App

@Composable
private fun AppPage(navController: NavController, open: (SettingsPage) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var diagnosticPreview by remember { mutableStateOf(false) }
    if (diagnosticPreview) com.music.spotui.ui.components.DiagnosticPreviewDialog { diagnosticPreview = false }
    val check = com.music.spotui.data.api.rememberUpdateCheckState(ctx)
    ImmersivePage(title = stringResource(R.string.settings_section_app), onBack = back) {
        immersiveGroup("updates") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_auto_update_title), checked = com.music.spotui.data.preferences.AutoUpdateCheckPref.on,
                    onChecked = { com.music.spotui.data.preferences.AutoUpdateCheckPref.set(ctx, it) }, detail = stringResource(R.string.settings_auto_update_detail))
            }
            row {
                val known = com.music.spotui.updateRelease.value ?: remember { com.music.spotui.data.api.UpdateChecker.known(ctx) }
                val detail = buildString {
                    if (known != null) appendLine(ctx.getString(R.string.settings_update_available, known.version))
                    check.message?.takeIf { known == null || check.isError }?.let { appendLine(it) }
                    append(check.lastCheckedText)
                }
                ImmersiveGroupRow(
                    stringResource(R.string.settings_about_version, app.myspoti.engine.BuildConfig.VERSION_NAME),
                    detail = detail,
                    detailColor = if (check.isError) Immersive.Destructive else Immersive.TextSecondary,
                    onClick = if (known != null) ({ com.music.spotui.updateRelease.value = known }) else null,
                    trailing = {
                        if (check.checking) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Immersive.Accent)
                        else androidx.compose.material3.IconButton(onClick = { scope.launch { check.run() } }) {
                            androidx.compose.material3.Icon(Icons.Rounded.Refresh, stringResource(R.string.settings_update_refresh), tint = Immersive.Accent)
                        }
                    },
                )
            }
        }
        immersiveGroup("repair") {
            // The hidden Web Player stuck or crashed: rebuild it without leaving the app.
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.restart_player_title), detail = stringResource(R.string.restart_player_detail),
                    onClick = {
                        app.myspoti.host.android.MyspotiRuntime.host.reload()
                        com.music.spotui.ui.feedback.Feedback.show(ctx, ctx.getString(R.string.restart_player_done))
                    },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.diagnostic_export_title), detail = stringResource(R.string.diagnostic_export_detail),
                    onClick = { diagnosticPreview = true },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Accounts

/** The Spotify accounts kept on the phone ([com.music.spotui.ui.components.AccountsList]), and signing this one out. */
@Composable
private fun AccountsPage(back: () -> Unit) {
    ImmersivePage(title = stringResource(R.string.accounts_title), onBack = back) {
        immersiveGroup("accounts") {
            row { com.music.spotui.ui.components.AccountsList() }
        }
        immersiveGroup("sign-out") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.connect_device_menu_logout), destructive = true,
                    onClick = { com.music.spotui.di.SessionActions.logout(com.music.spotui.di.Graph.app) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Player style

/**
 * "Player style": the player as it was (Original) or the sleeve as the page (Full bleed), in the
 * look's own segmented row. The player reads it as state, so it is redrawn the moment a step is
 * tapped.
 */
@Composable
private fun PlayerStyleRow() {
    val ctx = LocalContext.current
    val style = com.music.spotui.data.preferences.PlayerStylePref.style
    val studio = studioHomeActive()
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_player_style_title), style = Immersive.Body)
        if (studio) Text(
            stringResource(R.string.settings_studio_layout_override),
            modifier = Modifier.padding(top = 4.dp),
            style = Immersive.Caption,
            color = Immersive.TextSecondary,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Immersive.Separator),
        ) {
            for ((step, label) in listOf(
                com.music.spotui.data.preferences.PlayerStyle.ORIGINAL to R.string.settings_player_style_original,
                com.music.spotui.data.preferences.PlayerStyle.FULL_BLEED to R.string.settings_player_style_full_bleed,
            )) {
                val selected = style == step
                val name = stringResource(label)
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (selected) Immersive.Text.copy(alpha = 0.16f) else Color.Transparent)
                        .selectable(selected = selected, role = Role.RadioButton) { com.music.spotui.data.preferences.PlayerStylePref.set(ctx, step) }
                        .heightIn(min = 48.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) {
                    Text(
                        name,
                        style = Immersive.Subhead.copy(
                            color = if (selected) Immersive.Text else Immersive.TextSecondary,
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.settings_player_style_detail),
            style = Immersive.Caption.copy(color = Immersive.TextTertiary),
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
