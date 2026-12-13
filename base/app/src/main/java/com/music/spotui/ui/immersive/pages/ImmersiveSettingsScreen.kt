package com.music.spotui.ui.immersive.pages

import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.data.preferences.TransitionPref.Mode as TransitionMode
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.StreamingQuality
import com.music.spotui.data.preferences.getDownloadQuality
import com.music.spotui.data.preferences.getStreamingQuality
import com.music.spotui.data.preferences.setDownloadQuality
import com.music.spotui.data.preferences.setStreamingQuality
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.installedRoute
import com.music.spotui.ui.screens.shareDiagnosticReport
import com.music.spotui.ui.screens.SourcesSetupBlock
import com.music.spotui.ui.theme.families
import com.music.spotui.ui.theme.previewTitleFamily
import com.music.spotui.ui.theme.sampleRes
import com.music.spotui.ui.theme.nameRes
import kotlinx.coroutines.launch

/** Where the Immersive Settings are: the list of categories, one category, or a choice inside it. */
private enum class SettingsPage { Root, Playback, Sources, Lyrics, StreamingWifi, StreamingCell, Crossfade, Downloads, DownloadQuality, Storage, Data, Display, Look, Font, HomeLayout, HomeHeader, Rotation, Language, LyricsLanguage, App, Accounts }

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
 * spring and back leaves it; with "reduce motion" they cross-fade.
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
    // A page opened from a search hit shows every row, so the row searched for is there; back
    // on the first page, Settings goes back to the essential rows.
    androidx.compose.runtime.LaunchedEffect(page) { if (page == SettingsPage.Root) revealAll = false }
    val reduce = rememberReduceMotion()
    var pushing by remember { mutableStateOf(true) }
    val pop: () -> Unit = { pushing = false; stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.isNotEmpty(), onBack = pop)
    val open: (SettingsPage) -> Unit = { pushing = true; stack += it }
    val back: () -> Unit = { if (stack.isNotEmpty()) pop() else navController.popBackStack() }
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            when {
                reduce -> fadeIn(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.FADE_MS)) togetherWith fadeOut(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.FADE_MS))
                !pushing ->
                    (slideInHorizontally(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)) { -it / 3 } + fadeIn(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS))) togetherWith
                        (slideOutHorizontally(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)) { it } + fadeOut(tween(160)))
                else ->
                    (slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1))) { it } + fadeIn(tween(160))) togetherWith
                        (slideOutHorizontally(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)) { -it / 3 } + fadeOut(tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.MEDIUM_MS)))
            }
        },
        label = "settings pages",
    ) { p ->
        when (p) {
            SettingsPage.Root -> SettingsRoot(navController, open, back)
            SettingsPage.Playback -> PlaybackPage(navController, open, back)
            SettingsPage.Sources -> SourcesPage(navController, back)
            SettingsPage.Lyrics -> LyricsPage(open, back)
            SettingsPage.StreamingWifi -> StreamingPage(cellular = false, back)
            SettingsPage.StreamingCell -> StreamingPage(cellular = true, back)
            SettingsPage.Crossfade -> CrossfadePage(back)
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
    // A source installed from Playback: the same prompt the Extensions screen shows.
    com.music.spotui.ui.screens.InstallPrompt()
}

@Composable
private fun SettingsRoot(navController: NavController, open: (SettingsPage) -> Unit, back: () -> Unit) {
    val registry by com.music.spotui.extensions.Extensions.registry.collectAsStateWithLifecycle()
    val withSettings = registry.extensions.mapNotNull { e ->
        com.music.spotui.extensions.Extensions.manifest(e.id)?.settings?.takeIf { it.isNotEmpty() }?.let { e to it }
    }
    val crossfade = com.music.spotui.data.preferences.CrossfadePref.seconds
    val audioLine = com.music.spotui.ui.screens.sourceLineSummary(app.myspoti.extensions.Action.AUDIO_SOURCE)
    // The search button: a field over the page, the rows of every page it finds, a tap opens one.
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = query != null) { query = null }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    ImmersivePage(
        title = stringResource(R.string.settings_title), onBack = back,
        actions = {
            com.music.spotui.ui.immersive.shell.ImmersiveBarAction(
                Icons.Rounded.Search, stringResource(R.string.settings_search), onClick = { query = if (query == null) "" else null },
            )
        },
    ) {
        query?.let { q ->
            immersiveBlock("search") {
                com.music.spotui.ui.immersive.components.ImmersiveSearchField(
                    query = q, onQueryChange = { query = it }, onSubmit = {}, focusRequester = focus,
                    placeholder = stringResource(R.string.settings_search_hint),
                )
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            }
            if (q.isNotBlank()) {
                val hits = com.music.spotui.ui.screens.SettingsSearch.search(com.music.spotui.ui.screens.SettingsSearch.immersive, q) { ctx.getString(it) }
                if (hits.isEmpty()) immersiveBlock("search:none") { Text(stringResource(R.string.settings_search_empty), style = com.music.spotui.ui.immersive.Immersive.Subhead) }
                immersiveGroup("search:hits") {
                    hits.forEach { h ->
                        row {
                            ImmersiveGroupRow(
                                stringResource(h.title), detail = if (h.detail != 0) stringResource(h.detail) else null, chevron = true,
                                onClick = { query = null; revealAll = true; open(SettingsPage.valueOf(h.place)) },
                            )
                        }
                    }
                }
                return@ImmersivePage
            }
        }
        // What is changed most, first: playback, the order of the sources, the transitions.
        immersiveGroup("root") {
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_playback), icon = Icons.Rounded.PlayArrow, chevron = true, onClick = { open(SettingsPage.Playback) }) }
            row {
                ImmersiveGroupRow(stringResource(R.string.settings_sources_tab), icon = Icons.Rounded.Extension, chevron = true,
                    detail = audioLine ?: stringResource(R.string.settings_sources_detail), onClick = { open(SettingsPage.Sources) })
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_transitions_title), icon = Icons.Rounded.GraphicEq, chevron = true,
                    value = transitionValue(crossfade), onClick = { open(SettingsPage.Crossfade) },
                )
            }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_downloads), icon = Icons.Rounded.Download, chevron = true, onClick = { open(SettingsPage.Downloads) }) }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_lyrics), icon = Icons.Rounded.Lyrics, chevron = true, onClick = { open(SettingsPage.Lyrics) }) }
        }
        immersiveGroup("more") {
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_display), icon = Icons.Rounded.Palette, chevron = true, onClick = { open(SettingsPage.Display) }) }
            row { ImmersiveGroupRow(stringResource(R.string.settings_section_data), icon = Icons.Rounded.SignalCellularAlt, chevron = true, onClick = { open(SettingsPage.Data) }) }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.history_title), detail = stringResource(R.string.history_detail),
                    icon = Icons.Rounded.Analytics, chevron = true,
                    onClick = { navController.navigate(com.music.spotui.ui.navigation.Routes.History.route) },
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

/** Off, a crossfade of N s or AutoMix: the value of the Transitions rows. */
@Composable
private fun transitionValue(crossfade: Int): String = when (com.music.spotui.data.preferences.TransitionPref.mode) {
    com.music.spotui.data.preferences.TransitionPref.Mode.AUTOMIX -> stringResource(R.string.settings_automix_title)
    com.music.spotui.data.preferences.TransitionPref.Mode.CROSSFADE -> stringResource(R.string.settings_transition_crossfade_value, crossfade)
    com.music.spotui.data.preferences.TransitionPref.Mode.OFF -> stringResource(R.string.settings_crossfade_off)
}

/**
 * The sources, on a page of their own (they were at the bottom of Playback and of Downloads):
 * which extension plays first and which downloads first, the extensions' own settings, and
 * the list of extensions.
 */
@Composable
private fun SourcesPage(navController: NavController, back: () -> Unit) {
    val registry by com.music.spotui.extensions.Extensions.registry.collectAsStateWithLifecycle()
    val withSettings = registry.extensions.mapNotNull { e ->
        com.music.spotui.extensions.Extensions.manifest(e.id)?.settings?.takeIf { it.isNotEmpty() }?.let { e to it }
    }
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
                        e.name, detail = settings.joinToString { it.label }, chevron = true,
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

private val ImmersiveSourceLook = com.music.spotui.ui.screens.SourceLook(
    Immersive.Text, Immersive.TextSecondary, Immersive.Accent, Immersive.BodyStrong, Immersive.Caption)

/** The order a source action asks extensions in, as a card ([com.music.spotui.ui.screens.SourceOrderList]); nothing without any such extension. */
private fun androidx.compose.foundation.lazy.LazyListScope.sourcesGroup(action: app.myspoti.extensions.Action, navController: NavController) {
    if (com.music.spotui.extensions.Extensions.sources(action).isEmpty()) return
    val audio = action == app.myspoti.extensions.Action.AUDIO_SOURCE
    immersiveGroup("sources:${action.key}",
        headerRes = if (audio) R.string.sources_audio_title else R.string.sources_download_title,
        footerRes = if (audio) R.string.sources_audio_footer else R.string.sources_download_footer) {
        row {
            com.music.spotui.ui.screens.SourceOrderList(action, spotifyLast = audio, look = ImmersiveSourceLook,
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
    val wifi = getStreamingQuality(ctx, false)
    val cell = getStreamingQuality(ctx, true)
    val label = { q: StreamingQuality -> StreamingChoices.first { it.first == q }.second }
    var headsetSkip by remember { mutableStateOf(app.myspoti.host.android.PlaybackService.skipsOnEpisodes(ctx)) }
    var keepPlaying by remember { mutableStateOf(app.myspoti.host.android.PlaybackService.keepsPlayingOnClose(ctx)) }
    var maxQuality by remember { mutableStateOf(com.music.spotui.data.preferences.isMaxQuality(ctx)) }
    val crossfade = com.music.spotui.data.preferences.CrossfadePref.seconds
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
                SourcesSetupBlock(ImmersiveSourceLook, onOpenOrder = { open(SettingsPage.Sources) },
                    onOpenExtension = { navController.navigate(com.music.spotui.ui.screens.installedRoute(it)) })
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
            if (!essentials) row {
                // Turning it on is when notifications are first needed: asked then, if not allowed yet.
                val notifyLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                ) { }
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_release_notify),
                    checked = com.music.spotui.data.NewReleaseNotifier.on,
                    onChecked = {
                        com.music.spotui.data.NewReleaseNotifier.setOn(ctx, it)
                        if (it && android.os.Build.VERSION.SDK_INT >= 33 &&
                            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) runCatching { notifyLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                    },
                    detail = stringResource(R.string.settings_release_notify_detail),
                )
            }
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.myspoti_shuffle_title),
                    checked = com.music.spotui.data.preferences.AppShufflePref.on,
                    onChecked = { com.music.spotui.data.preferences.AppShufflePref.set(ctx, it) },
                    detail = stringResource(R.string.myspoti_shuffle_detail),
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_transitions_title), detail = stringResource(R.string.settings_transitions_detail),
                    value = transitionValue(crossfade),
                    chevron = true, onClick = { open(SettingsPage.Crossfade) },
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
    ImmersivePage(
        title = stringResource(if (cellular) R.string.quality_streaming_cell_title else R.string.quality_streaming_wifi_title),
        onBack = back,
    ) {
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

/** Transitions: off, a crossfade of a chosen length, or AutoMix with its options. */
@Composable
private fun CrossfadePage(back: () -> Unit) {
    val ctx = LocalContext.current
    val transition = com.music.spotui.data.preferences.TransitionPref
    val automix = com.music.spotui.automix.AutoMix
    val mode = transition.mode
    val scope = rememberCoroutineScope()
    var intro by remember { mutableStateOf(false) }
    // Why the song playing will not mix into the next one, while that is so.
    val reason = if (mode == TransitionMode.AUTOMIX) com.music.spotui.ui.components.autoMixReasonText(automix.whyNot()) else null
    var cacheRefresh by remember { mutableStateOf(0) }
    val cacheBytes by androidx.compose.runtime.produceState<Long?>(null, cacheRefresh) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { automix.cacheBytes() }
    }
    ImmersivePage(title = stringResource(R.string.settings_transitions_title), onBack = back) {
        immersiveGroup("mode", footerRes = R.string.settings_transitions_detail) {
            for ((m, title, detail) in listOf(
                Triple(TransitionMode.OFF, R.string.settings_crossfade_off, R.string.settings_transition_off_detail),
                Triple(TransitionMode.CROSSFADE, R.string.settings_crossfade_title, R.string.settings_transition_crossfade_detail),
                Triple(TransitionMode.AUTOMIX, R.string.settings_automix_title, R.string.settings_transition_automix_detail),
            )) {
                row {
                    ImmersiveChoiceRow(stringResource(title), selected = mode == m, detail = stringResource(detail),
                        onClick = {
                            transition.set(ctx, m)
                            if (m == TransitionMode.AUTOMIX && !com.music.spotui.ui.components.AutoMixIntro.seen) intro = true
                        })
                }
            }
        }
        if (reason != null) immersiveGroup("automix-now") {
            row { ImmersiveGroupRow(stringResource(reason)) }
        }
        if (mode == TransitionMode.CROSSFADE) immersiveGroup("length", headerRes = R.string.settings_crossfade_length, footerRes = R.string.settings_crossfade_detail) {
            // Any length from 1 to 12 s on a slider (it was four fixed choices).
            row {
                com.music.spotui.ui.components.CrossfadeSlider(Immersive.Accent, Immersive.Text, Immersive.TextSecondary,
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
        // Gapless: the pairs meant to run on keep their own join, whatever the length above. A skip
        // is not that length either: it fades over its own short moment (see TransitionPolicy).
        if (mode == TransitionMode.CROSSFADE) immersiveGroup("gapless", footerRes = R.string.settings_crossfade_skip_line) {
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_gapless_title),
                    checked = com.music.spotui.data.preferences.GaplessPref.on,
                    onChecked = { com.music.spotui.data.preferences.GaplessPref.set(ctx, it) },
                    detail = stringResource(R.string.settings_gapless_detail),
                )
            }
        }
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix", headerRes = R.string.settings_automix_title, footerRes = R.string.settings_automix_detail) {
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_automix_segue), checked = automix.segue,
                    onChecked = automix::changeSegue, detail = stringResource(R.string.settings_automix_segue_detail))
                ImmersiveSwitchRow(stringResource(R.string.immersive_setting_mix_early), checked = automix.sessionDj,
                    onChecked = automix::changeSessionDj, detail = stringResource(R.string.settings_automix_session_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_automix_album_order), checked = automix.albumOrder,
                    onChecked = automix::changeAlbumOrder, detail = stringResource(R.string.settings_automix_album_order_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_automix_podcasts), checked = automix.mixPodcasts,
                    onChecked = automix::changeMixPodcasts, detail = stringResource(R.string.settings_automix_podcasts_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_automix_harmonic), checked = automix.harmonic,
                    onChecked = automix::changeHarmonic, detail = stringResource(R.string.settings_automix_harmonic_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.immersive_setting_mix_eq), checked = automix.djEq,
                    onChecked = automix::changeDjEq, detail = stringResource(R.string.settings_automix_eq_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_automix_show), checked = automix.showInPlayer,
                    onChecked = automix::changeShowInPlayer, detail = stringResource(R.string.settings_automix_show_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.settings_automix_mobile_data), checked = automix.analyzeOnMobileData,
                    onChecked = automix::changeAnalyzeOnMobileData, detail = stringResource(R.string.settings_automix_mobile_data_detail))
            }
        }
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix-style", headerRes = R.string.settings_automix_style, footerRes = R.string.settings_automix_style_detail) {
            listOf(R.string.settings_automix_style_blend, R.string.settings_automix_style_cut, R.string.settings_automix_style_fade).forEachIndexed { i, label ->
                row { ImmersiveChoiceRow(stringResource(label), selected = automix.style == i, onClick = { automix.changeStyle(i) }) }
            }
        }
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix-next", headerRes = R.string.settings_automix_on_next, footerRes = R.string.settings_automix_on_next_detail) {
            listOf(R.string.settings_automix_next_cut, R.string.settings_automix_next_quick, R.string.settings_automix_next_full).forEachIndexed { i, label ->
                row { ImmersiveChoiceRow(stringResource(label), selected = automix.nextStyle == i, onClick = { automix.changeNextStyle(i) }) }
            }
        }
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix-length", headerRes = R.string.settings_automix_length, footerRes = R.string.settings_automix_length_detail) {
            listOf(R.string.settings_automix_length_short, R.string.settings_automix_length_auto, R.string.settings_automix_length_long).forEachIndexed { i, label ->
                row { ImmersiveChoiceRow(stringResource(label), selected = automix.mixLength == i, onClick = { automix.changeMixLength(i) }) }
            }
        }
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix-tempo", headerRes = R.string.settings_automix_tempo, footerRes = R.string.settings_automix_tempo_detail) {
            listOf(R.string.settings_automix_tempo_strict, R.string.settings_automix_tempo_normal, R.string.settings_automix_tempo_wide).forEachIndexed { i, label ->
                row { ImmersiveChoiceRow(stringResource(label), selected = automix.tempoRange == i, onClick = { automix.changeTempoRange(i) }) }
            }
        }
        if (mode == TransitionMode.AUTOMIX && automix.showInPlayer) immersiveGroup("automix-pulse", headerRes = R.string.settings_automix_pulse) {
            listOf(R.string.settings_crossfade_off, R.string.settings_automix_pulse_subtle, R.string.settings_automix_pulse_strong).forEachIndexed { i, label ->
                row { ImmersiveChoiceRow(stringResource(label), selected = automix.pulseLevel == i, onClick = { automix.changePulseLevel(i) }) }
            }
        }
        // What AutoMix cannot touch: Spotify's own streams, and album tracks it leaves whole.
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix-limits") {
            row { ImmersiveGroupRow(stringResource(R.string.settings_automix_limits)) }
        }
        // The analyses kept on the phone: dropped, the songs are analysed again when they play.
        if (mode == TransitionMode.AUTOMIX) immersiveGroup("automix-cache") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_automix_cache),
                    detail = cacheBytes?.let { stringResource(R.string.settings_automix_cache_detail, android.text.format.Formatter.formatShortFileSize(ctx, it)) },
                    trailing = {
                        TextButton(enabled = (cacheBytes ?: 0L) > 0L, onClick = {
                            scope.launch {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { automix.clearCache() }
                                cacheRefresh++
                            }
                        }) { Text(stringResource(R.string.settings_automix_cache_clear), color = if ((cacheBytes ?: 0L) > 0L) Immersive.AccentInk else Immersive.TextSecondary) }
                    },
                )
            }
        }
    }
    if (intro) ImmersiveAlertDialog(
        onDismissRequest = { intro = false; com.music.spotui.ui.components.AutoMixIntro.markSeen() },
        title = { Text(stringResource(R.string.settings_automix_intro_title), style = Immersive.Headline) },
        text = { Text(stringResource(R.string.settings_automix_intro_text), style = Immersive.Subhead) },
        confirmButton = {
            TextButton(onClick = { intro = false; com.music.spotui.ui.components.AutoMixIntro.markSeen() }) {
                Text(stringResource(R.string.settings_automix_intro_ok), color = Immersive.AccentInk)
            }
        },
    )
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
    // The settings themselves, out and back in: a new install (Sonnet beside Myspoti) starts with
    // the look, the font, the equaliser and the rest only if they travel. Here rather than in the
    // page's own scope: that one is a lazy list, not a composition.
    var importing by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    var outcome by remember { mutableStateOf<String?>(null) }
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
        immersiveGroup("settings-backup", headerRes = R.string.settings_backup_title, footerRes = R.string.settings_backup_detail) {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_backup_export),
                    icon = androidx.compose.material.icons.Icons.Rounded.IosShare,
                    chevron = true,
                    onClick = {
                        val exported = com.music.spotui.data.settings.SettingsBackup.export(ctx)
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, ctx.getString(R.string.settings_backup_share_subject))
                            .putExtra(android.content.Intent.EXTRA_TEXT, exported.json)
                        ctx.startActivity(android.content.Intent.createChooser(send, ctx.getString(R.string.settings_backup_export)))
                    },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_backup_import),
                    icon = androidx.compose.material.icons.Icons.Rounded.ContentPaste,
                    value = outcome,
                    chevron = true,
                    onClick = { importing = true },
                )
            }
        }
    }
    // Over the page: what the import will do, and where the text goes. On the night plate in dark;
    // the light appearance's raised plate and ink in daylight, where the dialog would otherwise be
    // a dark card with its own dark words on it.
    if (importing) androidx.compose.material3.AlertDialog(
        onDismissRequest = { importing = false },
        containerColor = if (Immersive.light) Immersive.Raised else com.music.spotui.ui.theme.tone(0xFF282828),
        title = { Text(stringResource(R.string.settings_backup_import), color = if (Immersive.light) Immersive.Text else com.music.spotui.ui.theme.AppText) },
        text = {
            Column {
                Text(
                    stringResource(R.string.settings_backup_import_detail),
                    color = if (Immersive.light) Immersive.TextSecondary else com.music.spotui.ui.theme.AppMuted,
                    fontSize = 13.sp,
                )
                androidx.compose.material3.OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 96.dp),
                    label = { Text(stringResource(R.string.settings_backup_paste)) },
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                outcome = runCatching { com.music.spotui.data.settings.SettingsBackup.apply(ctx, pasted) }
                    .map { ctx.getString(R.string.settings_backup_imported, it.count) }
                    .getOrElse {
                        app.myspoti.host.android.Logbook.log("settings import: ${it.message}")
                        ctx.getString(R.string.immersive_backup_not_imported)
                    }
                importing = false
            }) { Text(stringResource(R.string.settings_backup_apply), color = com.music.spotui.ui.theme.AppAccent) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { importing = false }) {
                Text(stringResource(R.string.cancel), color = if (Immersive.light) Immersive.Text else com.music.spotui.ui.theme.AppText)
            }
        },
    )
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
    ImmersivePage(title = stringResource(R.string.settings_section_display), onBack = back) {
        immersiveGroup("look") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.settings_look_title),
                    value = stringResource(if (look == com.music.spotui.data.preferences.Look.CLASSIC) R.string.look_classic else R.string.look_immersive),
                    chevron = true, onClick = { open(SettingsPage.Look) },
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
            immersiveGroup("home-screen", headerRes = R.string.settings_home_screen_section) {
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
            }
            immersiveGroup("artist-pages", headerRes = R.string.settings_artist_pages_section) {
                row { ArtistLikedSongsRow() }
            }
        }
        immersiveGroup("display") {
            row {
                val fullScreen = com.music.spotui.data.preferences.FullScreenPref
                ImmersiveSwitchRow(
                    stringResource(R.string.settings_full_screen_title),
                    checked = fullScreen.on,
                    onChecked = { fullScreen.set(ctx, it) },
                    detail = stringResource(R.string.settings_full_screen_detail),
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
            if (look == com.music.spotui.data.preferences.Look.IMMERSIVE) row { TransparencyRow() }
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
            row { PlayerStyleRow() }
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
                        .heightIn(min = 40.dp),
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
                    com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.UNSUPPORTED -> R.string.settings_transparency_no_glass
                    com.music.spotui.ui.immersive.shell.LiquidGlassAvailability.REDUCED -> R.string.settings_liquid_glass_reduced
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
                        .heightIn(min = 40.dp),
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
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 10.dp)) {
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
                    Modifier.size(38.dp)
                        .semantics { contentDescription = name; role = Role.RadioButton }
                        .clip(CircleShape).background(a.color)
                        .then(if (selected) Modifier.border(3.dp, Immersive.Text, CircleShape) else Modifier)
                        .clickable { com.music.spotui.data.api.SupportReminder.setAccent(ctx, look, a) },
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
        label(tag), selected = tag == current, detail = detail,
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
        immersiveGroup("choices") {
            full.forEach { tag ->
                row { choice(tag, if (tag == lang.SYSTEM) stringResource(R.string.language_auto_detail) else null) }
            }
        }
        if (partial.isNotEmpty()) immersiveGroup("partial", headerRes = R.string.language_partial_header, footerRes = R.string.language_partial_footer) {
            partial.forEach { tag ->
                row { choice(tag, stringResource(R.string.language_partial_percent, lang.coverage(tag))) }
            }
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
        immersiveGroup("choices", footerRes = R.string.lyrics_translation_detail) {
            com.music.spotui.data.AppLanguage.AVAILABLE.forEach { tag ->
                row {
                    ImmersiveChoiceRow(label(tag), selected = tag == current,
                        onClick = { current = tag; com.music.spotui.data.preferences.setLyricTranslateLang(ctx, tag) })
                }
            }
        }
    }
}

// ---------------------------------------------------------------- App

@Composable
private fun AppPage(navController: NavController, open: (SettingsPage) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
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
                    onClick = {
                        val file = runCatching { app.myspoti.host.android.Logbook.export(ctx) }.getOrNull()
                        if (file != null) shareDiagnosticReport(ctx, file)
                        else com.music.spotui.ui.feedback.Feedback.show(ctx, ctx.getString(R.string.diagnostic_export_failed))
                    },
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
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_player_style_title), style = Immersive.Body)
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
                        .clickable { com.music.spotui.data.preferences.PlayerStylePref.set(ctx, step) }
                        .heightIn(min = 40.dp),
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
