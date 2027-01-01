/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/components/GlassNavBar.kt at edc1e6f
 * (and app/src/main/java/com/music/bitchord/ui/components/FloatingBottomBar.kt). Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import com.music.spotui.ui.look.ImmersiveSans
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.TabReselect

/**
 * How far the floating bars stand off the bottom edge: the navigation bar's own inset, less a
 * little, but never under a gesture bar's height. The bars already float on their own shadow and
 * pill, so the full system inset read as a bar hovering above the screen rather than sitting at
 * its foot; [BAR_LIFT] is what brings it down without putting it over the gesture line.
 */
internal val ImmersiveBarInsets: WindowInsets
    @Composable get() {
        val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // Only a gesture area can share its space. Never lower a target into Android's buttons.
        val buttons = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
        val cutout = WindowInsets.displayCutout.asPaddingValues().calculateBottomPadding()
        return WindowInsets(bottom = maxOf(system - BAR_LIFT, GESTURE_BAR_FLOOR, buttons, cutout))
    }

/**
 * How much of the system inset the bars give back, so they sit at the screen's foot. 14 dp rather
 * than 8: at 8 the bar still read as hovering a little above the gesture line, where Apple Music's
 * sits right down on it.
 */
private val BAR_LIFT = 14.dp

/** The least the bars may stand off the edge: Apple's bars stand this far up, over the home indicator. */
private val GESTURE_BAR_FLOOR = 23.dp

/** How wide the floating bars are ever allowed to get: on a tablet they stop growing and centre. */
val ImmersiveBarMaxWidth = 440.dp

/**
 * The room [ImmersiveTabBar] takes at the bottom of the screen (its own height, the gap under it
 * and the navigation bar inset). Stack the mini player above this.
 */
@Composable
fun immersiveTabBarHeight(): androidx.compose.ui.unit.Dp =
    tabBarContentHeight() + ImmersiveBarInsets.asPaddingValues().calculateBottomPadding()

@Composable
private fun tabBarContentHeight(): Dp = tabBarHeight(androidx.compose.ui.platform.LocalDensity.current.fontScale)

internal val TabLabel = TextStyle(
    fontFamily = ImmersiveSans,
    fontSize = 10.sp,
    lineHeight = 14.sp,
    fontWeight = FontWeight.SemiBold,
    // The whole 14 sp line stays, which is what the bar's 62 dp is measured from.
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/**
 * The Immersive look's floating tab bar: a frosted pill with Home, Library and Radio, and Search
 * in a circle of its own beside it. The selected tab's pill lifts, travels to the next tab on a spring
 * and settles; a horizontal drag across the pill picks it up the same way.
 *
 * Navigation is exactly [com.music.spotui.ui.navigation.MainBottomNavigation]'s: re-tapping the
 * tab you are on emits [TabReselect] (scroll to top, focus search); from one of its sub-pages it
 * pops back to the tab's root; otherwise it navigates with `popUpTo(start){saveState}`,
 * `launchSingleTop` and `restoreState` (Home always reopens itself). The bar hides itself on the
 * player, queue and SpotiFLAC routes.
 *
 * Usage: put it at the bottom of the app's Box, above the NavHost, and the mini player above it
 * (see [immersiveTabBarHeight]). Provide [LocalImmersiveHaze] and mark the NavHost with
 * [immersiveHazeSource] for the glass to blur the page behind; without it the glass is a plain
 * translucent fill.
 *
 * ```
 * Box(Modifier.fillMaxSize()) {
 *     MyNavHost(nav, Modifier.immersiveHazeSource())
 *     ImmersiveTabBar(nav, Modifier.align(Alignment.BottomCenter))
 * }
 * ```
 */
@Composable
fun ImmersiveTabBar(navController: NavController, modifier: Modifier = Modifier) {
    val tabs = rememberTabNavigation(navController)
    // No motion of its own: the bar sits above the pages, so sliding it while the player rises
    // (or collapses behind it) made one gesture look like two.
    if (tabs.fullScreen) return
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        TabBarContent(
            selectedTab = tabs.selectedTab,
            onTabClick = tabs.onTabClick,
            modifier = Modifier
                .windowInsetsPadding(ImmersiveBarInsets)
                .padding(horizontal = CHROME_MARGIN)
                .widthIn(max = ImmersiveBarMaxWidth),
        )
    }
}

/** The tab the user is in, how to switch tabs, and whether the bar hides (player, queue). */
internal class TabNavigation(
    val selectedTab: String,
    val onTabClick: (Routes) -> Unit,
    val fullScreen: Boolean,
)

/** The tab bar's navigation, shared by [ImmersiveTabBar] and the minimizing [ImmersiveBottomChrome]. */
@Composable
internal fun rememberTabNavigation(navController: NavController): TabNavigation {
    // Visibility follows the screen actually shown, not flags each screen sets.
    val navStack by navController.currentBackStackEntryAsState()
    val currentRoute = navStack?.destination?.route
    val fullScreen = currentRoute == Routes.Player.route ||
        currentRoute == Routes.Queue.route

    // The tab the user is in, even on one of its sub-pages (album, artist...). Kept whether or
    // not the bar shows, so it survives the bar being hidden on the player.
    var selectedTab by rememberSaveable { mutableStateOf(Routes.Home.route) }
    if (currentRoute in tabRoutes()) selectedTab = currentRoute!!

    val onTabClick: (Routes) -> Unit = { item ->
        // Standard bottom-tab navigation: each tab keeps its state (no reload, scroll kept).
        // A second tap can arrive before currentBackStackEntryAsState has recomposed.
        // Read the live route, or that tap may re-navigate and reset the visible page.
        val liveRoute = navController.currentDestination?.route
        val liveTab = liveRoute?.takeIf { it in tabRoutes() } ?: selectedTab
        if (item.route == liveTab) {
            if (liveRoute == item.route) {
                // Already on the tab's own page: nothing to reload, only the re-tap shortcut.
                TabReselect.emit(item.route)
            } else if (!navController.popBackStack(item.route, inclusive = false)) {
                // On one of its sub-pages: back to its root page first.
                navController.navigate(item.route) { launchSingleTop = true }
            }
        } else {
            selectedTab = item.route
            navController.navigate(item.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                // Home always opens Home itself (its scroll kept), not the page last left
                // open from it (a playlist, an artist...).
                restoreState = item.route != Routes.Home.route
            }
        }
    }
    return TabNavigation(selectedTab, onTabClick, fullScreen)
}

// Friend activity is not a tab any more: it opens from Home's header, as in Spotify.
// Radio is a tab only while "Radio tab" is on (Settings > Display): off, the bar is the three it
// always had.
private fun tabRoutes(): List<String> =
    if (com.music.spotui.data.preferences.RadioTabPref.on) listOf(Routes.Home.route, Routes.Search.route, Routes.Library.route, Routes.Radio.route)
    else listOf(Routes.Home.route, Routes.Search.route, Routes.Library.route)

/** The tabs the bar shows: the pill's in order, then Search in its own circle. */
internal fun tabItems(): List<Routes> =
    if (com.music.spotui.data.preferences.RadioTabPref.on) listOf(Routes.Home, Routes.Library, Routes.Radio, Routes.Search)
    else listOf(Routes.Home, Routes.Library, Routes.Search)

/**
 * The tab bar itself (pill and Search circle), filling the width [modifier] leaves it.
 *
 * The pill carries every tab but Search, which keeps its own circle. A tab lays out a 25 dp slot over
 * its label; when the pill is too narrow for the labels at the system's text size (a 320 dp phone,
 * a large "Display size" or text scale, a long translation), the labels step aside and the bar
 * keeps the glyphs alone, each still named for TalkBack. That is the same width behaviour as the
 * minimised chrome: the bar folds to what fits rather than shrinking the type or cutting words.
 *
 * @param dockGlass set when the bar sits in the phone's one dock: the dock draws the glass (and
 * records it here for the selection lens), so the pill and the Search circle draw none.
 */
@Composable
internal fun TabBarContent(
    selectedTab: String,
    onTabClick: (Routes) -> Unit,
    modifier: Modifier,
    useCompactGlyphs: Boolean = false,
    dockGlass: LayerBackdrop? = null,
    /** True while another button stands for the Search circle, which then draws nothing. */
    searchHidden: (() -> Boolean)? = null,
    /** True while one flowing piece of glass is drawn for the whole chrome, so the bar draws none. */
    bare: Boolean = false,
) {
    // Held for the same reason the content lambda below is keyed: it is captured once per key.
    val currentOnTabClick by androidx.compose.runtime.rememberUpdatedState(onTabClick)
    val pillShape = remember { RoundedCornerShape(percent = 50) }
    val reduceMotion = rememberReduceMotion()
    // Keyed on the setting: turning Radio on or off rebuilds the bar with it.
    val radio = com.music.spotui.data.preferences.RadioTabPref.on
    val pillTabs = remember(radio) { tabItems().filter { it != Routes.Search } }
    val labels = pillTabs.map { barLabel(it) }

    // A factory, not a value: each of the surfaces gets its own glass modifier.
    val glassSurface: @Composable () -> Modifier =
        if (dockGlass != null || bare) ({ Modifier }) else ({ Modifier.immersiveBrowsingChromeSurface(pillShape) })
    // In the dock Search has no circle of glass, so being on it shows as it does on the other tabs.
    val selection = chromeSelection()
    val searchFill = if (selectedTab == Routes.Search.route) selection else Color.Transparent
    // The selected Search circle carries the same bubble, 4 dp inside its glass, as Apple's.
    val searchMark = Modifier.drawBehind { drawCircle(searchFill, radius = (size.minDimension / 2f - PILL_INSET.toPx()).coerceAtLeast(0f)) }
    val searchSurface: @Composable () -> Modifier = when {
        dockGlass != null || bare -> ({ searchMark })
        // A draw modifier, not a layer: a glass inside a layer is not sampled correctly at rest.
        searchHidden != null -> ({
            Modifier.drawWithContent { if (!searchHidden()) drawContent() }.then(glassSurface()).then(searchMark)
        })
        else -> ({ glassSurface().then(searchMark) })
    }

    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.BottomCenter) {
        val showLabels = rememberShowTabLabels(labels)
        FloatingTabBar(
            selectedTabKey = selectedTab,
            modifier = Modifier.fillMaxWidth(),
            tabBarContentModifier = glassSurface,
            standaloneTabModifier = searchSurface,
            sharedGlass = dockGlass,
            colors = FloatingTabBarDefaults.colors(
                backgroundColor = Color.Transparent,
                indicatorColor = selection,
            ),
            sizes = FloatingTabBarDefaults.sizes(
                tabBarContentPadding = PaddingValues(PILL_INSET),
                tabExpandedContentPadding = PaddingValues(vertical = TAB_VERTICAL_PADDING),
                componentSpacing = TAB_COMPONENT_SPACING,
            ),
            reduceMotion = reduceMotion,
            // Keyed on the label decision too: gaining or losing the labels rebuilds the tabs,
            // where a width or text-scale change would otherwise leave the first answer in place.
            contentKey = selectedTab to showLabels,
        ) {
            // Search is the odd one out: a circle of its own beside the pill.
            pillTabs.forEach { item ->
                tab(
                    key = item.route,
                    icon = {
                        TabIcon(item, tabInk(selectedTab == item.route), named = !showLabels, selected = selectedTab == item.route, useCompactGlyphs = useCompactGlyphs)
                    },
                    title = {
                        if (showLabels) {
                            Text(
                                text = barLabel(item),
                                style = TabLabel,
                                color = tabInk(selectedTab == item.route),
                                // One line, never shrunk: the pill's height follows the label at
                                // whatever system text size is set (11 sp, 22 sp at fontScale 2),
                                // and a label too long for its tab drops the labels altogether
                                // (see [rememberShowTabLabels]) rather than being made small.
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(top = TAB_ICON_LABEL_GAP)
                                    .padding(horizontal = TAB_LABEL_SIDE_PADDING),
                            )
                        }
                    },
                    onClick = { currentOnTabClick(item) },
                )
            }
            standaloneTab(
                key = Routes.Search.route,
                icon = {
                    TabIcon(
                        Routes.Search,
                        tabInk(selectedTab == Routes.Search.route),
                        named = true,
                        selected = selectedTab == Routes.Search.route,
                        useCompactGlyphs = useCompactGlyphs,
                    )
                },
                onClick = { currentOnTabClick(Routes.Search) },
            )
        }
    }
}

/**
 * Whether the pill's labels fit their tabs at this width and text scale.
 *
 * The layout mirrors [FloatingTabBar]'s own ([tabLabelRoom]). A label is measured at its own
 * style, so the answer follows the system font scale and the language rather than a guessed
 * threshold; the bar height used is the one with the labels on, which is the one a bar holding
 * them would have.
 */
@Composable
private fun BoxWithConstraintsScope.rememberShowTabLabels(labels: List<String>): Boolean {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val barHeight = tabBarContentHeight()
    return remember(labels, maxWidth, density, barHeight) {
        val room = with(density) { tabLabelRoom(maxWidth, barHeight, labels.size).toPx() }
        val widest = labels.maxOfOrNull { measurer.measure(it, TabLabel, maxLines = 1).size.width } ?: 0
        room > 0f && widest <= room
    }
}

@Composable
private fun tabLabel(item: Routes): String =
    if (item.labelRes != 0) stringResource(item.labelRes) else item.label

/**
 * The tab's label in the bar itself. Library says "Your Library" as a page title and in TalkBack,
 * but the bar has three of them beside Search's circle: the short word is what Apple's bar says too,
 * and it is what keeps the labels on a 320 dp phone.
 */
@Composable
internal fun barLabel(item: Routes): String =
    if (item == Routes.Library) stringResource(R.string.aa_library) else tabLabel(item)

/**
 * A tab's words and glyph on the chrome's glass as it is now, pale or dark: at rest in the full label
 * colour, as Apple's bars, so only the accent sets the current one apart.
 */
@Composable
private fun tabInk(selected: Boolean): Color = if (selected) chromeAccent() else chromeText()

private const val TAB_GLYPH_SLOT_DP = 25f
internal const val COMPACT_TAB_GLYPH_DP = 31f

@Composable
private fun TabIcon(item: Routes, tint: Color, named: Boolean, selected: Boolean, useCompactGlyphs: Boolean) {
    val glyph = if (useCompactGlyphs) compactTabGlyph(item, selected) else null
    // The label below names the tab for TalkBack. Give the glyph a name only when the
    // visible label is dropped, or on the standalone Search which never has a label.
    val description = if (named) tabLabel(item) else null
    val slot = Modifier.size(TAB_GLYPH_SLOT_DP.dp)
    if (glyph == null) {
        Icon(painterResource(item.icon), contentDescription = description, tint = tint, modifier = slot)
    } else {
        Icon(
            imageVector = glyph,
            contentDescription = description,
            tint = tint,
            modifier = slot.drawWithContent {
                // Grow only the drawn artwork, keeping the measured label and target in place.
                val scale = COMPACT_TAB_GLYPH_DP / TAB_GLYPH_SLOT_DP
                translate(top = if (named) 0f else -0.7.dp.toPx()) {
                    scale(scale, scale) { this@drawWithContent.drawContent() }
                }
            },
        )
    }
}
