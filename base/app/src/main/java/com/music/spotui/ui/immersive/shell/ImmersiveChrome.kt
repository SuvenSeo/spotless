/*
 * The minimizing chrome follows BitChord (https://github.com/kushagrasinghx/BitChord),
 * GPL-3.0-or-later, app/src/main/java/com/music/bitchord/ui/components/floatingtabbar/FloatingTabBar.kt
 * (FloatingTabBarScrollConnection, the inline bar) and GlassNavBar.kt at edc1e6f.
 * Written anew for Myspoti, 2026-10: a scroll connection pages attach to, and one layout that
 * morphs the tab bar into a pill with the mini player beside it.
 */
package com.music.spotui.ui.immersive.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp as lerpRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import app.myspoti.engine.R
import com.music.spotui.data.preferences.KeepTabsPref
import com.music.spotui.data.preferences.OneDockPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.studioHomeActive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.rememberLayerBackdrop
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.Routes
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign

/** How far a page has to scroll one way before the chrome folds or unfolds. */
private val FOLD_DISTANCE = 32.dp

/**
 * The floating chrome's fold, as iOS 26 does it: scrolling a page down minimizes the tab bar to a
 * pill (the mini player moving in beside it) and shrinks the top bar's controls; scrolling back up,
 * pulling past the top, tapping the pill or opening another page brings everything back.
 *
 * One instance for the app, provided by the host through [LocalImmersiveChrome]. Pages do not
 * talk to it: they attach its [scrollConnection] with [immersiveChromeScroll].
 */
@Stable
class ImmersiveChromeState internal constructor(private val foldDistancePx: Float) {
    /** True while the chrome is folded. */
    var minimized by mutableStateOf(false)
        private set

    private var travel = 0f

    /** Unfold now (the pill was tapped, another page opened). */
    fun expand() {
        travel = 0f
        minimized = false
    }

    /** Fold now, unless the tabs were asked to stay ([KeepTabsPref]). */
    fun minimize() {
        if (KeepTabsPref.on) return expand()
        travel = 0f
        minimized = true
    }

    /**
     * Reads what the page actually scrolled (never consumes anything): [FOLD_DISTANCE] of it
     * downwards folds the chrome, as much upwards unfolds it, and a pull down at the very top
     * (nothing left to scroll) unfolds it at once. A page too short to scroll never folds it.
     */
    val scrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val dy = consumed.y
            if (dy != 0f) {
                if (travel != 0f && sign(travel) != sign(dy)) travel = 0f
                travel += dy
                if (travel <= -foldDistancePx) minimize()
                else if (travel >= foldDistancePx) expand()
            } else if (available.y > 0f && minimized) {
                expand()
            }
            return Offset.Zero
        }
    }
}

/**
 * The app's [ImmersiveChromeState], or null outside the Immersive look (where
 * [immersiveChromeScroll] is then a no-op).
 */
val LocalImmersiveChrome = staticCompositionLocalOf<ImmersiveChromeState?> { null }

/** The app's chrome state, kept for the lifetime of the calling composition. Provide it with [LocalImmersiveChrome]. */
@Composable
fun rememberImmersiveChromeState(): ImmersiveChromeState {
    val px = with(LocalDensity.current) { FOLD_DISTANCE.toPx() }
    return remember(px) { ImmersiveChromeState(px) }
}

/**
 * Lets this page's scroll fold the floating chrome (tab bar to a pill with the mini player beside
 * it, the top bar's controls shrunk) the way iOS 26 does. Put it on the page's main scrolling
 * list, next to [immersiveHazeSource]:
 *
 * ```
 * LazyColumn(
 *     state = listState,
 *     modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
 * ) { ... }
 * ```
 *
 * Works the same on a `Column(Modifier.verticalScroll(...))`, a `LazyVerticalGrid` or anything
 * scrollable inside it (nested horizontal shelves are ignored: only vertical scroll counts). It
 * consumes nothing, so the page's own scroll, overscroll and top bar collapse are unchanged.
 * Classic look (no [LocalImmersiveChrome]): does nothing. Attach it once per page.
 */
@Composable
fun Modifier.immersiveChromeScroll(state: ImmersiveChromeState? = LocalImmersiveChrome.current): Modifier =
    if (state == null) this else this.nestedScroll(state.scrollConnection)

/** The minimized tab bar's pill (and the mini player's height beside it). */
private val PILL_SIZE = 48.dp

/** The gap between the folded buttons and the mini player, and above the tab bar when the two are apart. */
private val CHROME_GAP = 8.dp

/** The one dock's corners: half the mini player's height, so parted from the tabs it is the same capsule. */
private val DockShape = RoundedCornerShape(PILL_SIZE / 2)

/** The tabs are gone this early in the fold (1 / this), before the mini player comes down over them. */
private const val DOCK_TABS_FADE = 2.5f

/** How much of a folded button shows [q] of the way through a fold: nothing until the tabs have gone. */
private fun discAlpha(q: Float): Float = ((q * DOCK_TABS_FADE - 1f) / (DOCK_TABS_FADE - 1f)).coerceIn(0f, 1f)

/**
 * Set around the phone's mini player where it shares the folded row with the tab and Search:
 * [openShare] (1 open, 0 folded) says how much room the row has to spare for its buttons, and
 * [drawsGlass] that the chrome draws its glass for it.
 */
@Stable
internal class MiniDock(val openShare: () -> Float, val drawsGlass: Boolean = true)

/** The dock the mini player is in, or null where it floats on its own glass. */
internal val LocalMiniDock = staticCompositionLocalOf<MiniDock?> { null }

/** Keep the compact dock at the mini player's existing maximum visible width. */
private val CompactDockMaxWidth = 424.dp
/** Large windows: the mini player beside the tab bar, never wider than this. */
private val LargeMiniPlayerWidth = 560.dp

/**
 * The Immersive look's bottom chrome. On a phone the mini player floats over the tab bar and Search,
 * and while [LocalImmersiveChrome] is minimized they fold into one row: the current tab, the mini
 * player, Search. With [OneDockPref] they are one glass dock that parts as a page scrolls: its glass
 * closes around the mini player as the other two bud off it. All of it hides on the player and queue
 * routes.
 *
 * @param miniPlayer the mini player, given the modifier to lay out with; it may draw nothing.
 */
@Composable
fun ImmersiveBottomChrome(
    navController: NavController,
    miniPlayer: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = rememberTabNavigation(navController)
    if (tabs.fullScreen) return
    // The keyboard is up (a search, a name to type): the bar and the mini player would sit on it or
    // over the results right above it, so they step aside until it goes.
    if (WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0) return
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    // Studio Home has its own accessible navigation menu and uses the full-width capsule.
    // Other pages keep the exact existing tab bar, including when Spotless 13 is selected.
    if (route == Routes.Home.route && studioHomeActive()) {
        Box(
            modifier.fillMaxWidth().windowInsetsPadding(ImmersiveBarInsets)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.BottomCenter,
        ) { miniPlayer(Modifier) }
        return
    }
    // Large windows (tablets, foldables, DeX): the tabs are in the rail on the left edge
    // (ImmersiveNavRail), so only the mini player floats here, centred at its capped width. From
    // 840 dp, while something plays, it sits at the foot of the now-playing pane instead.
    if (com.music.spotui.ui.components.windowSize().large) {
        if (Spotless13LookPref.on) {
            // 13.0.1's single floating row rather than a left rail and side queue.
            // On a 600 dp foldable, giving the tabs all 440 dp would leave only
            // 124 dp for the mini player. Reserve its controls and some title room.
            BoxWithConstraints(
                modifier.fillMaxWidth().windowInsetsPadding(ImmersiveBarInsets)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = CHROME_MARGIN).padding(bottom = 2.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val tabWidth = (maxWidth - CHROME_GAP - 240.dp).coerceIn(0.dp, ImmersiveBarMaxWidth)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CHROME_GAP),
                ) {
                    Box(Modifier.widthIn(max = tabWidth)) {
                        TabBarContent(selectedTab = tabs.selectedTab, onTabClick = tabs.onTabClick, modifier = Modifier)
                    }
                    Box(Modifier.weight(1f, fill = false).widthIn(max = LargeMiniPlayerWidth)) { miniPlayer(Modifier) }
                }
            }
            return
        }
        if (immersiveSidePaneShown(navController)) return
        Box(
            modifier.fillMaxWidth().windowInsetsPadding(ImmersiveBarInsets)
                .padding(start = immersiveRailWidth(navController), end = CHROME_MARGIN).padding(bottom = 2.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.widthIn(max = LargeMiniPlayerWidth)) { miniPlayer(Modifier) }
        }
        return
    }
    val chrome = LocalImmersiveChrome.current
    val reduceMotion = rememberReduceMotion()
    val minimized = chrome?.minimized == true

    // A new page starts at its top, with everything showing.
    LaunchedEffect(route) { chrome?.expand() }
    // Asked to stay while folded: the bar comes back at once.
    val keepTabs = KeepTabsPref.on
    LaunchedEffect(keepTabs) { if (keepTabs) chrome?.expand() }

    val progress = remember { Animatable(if (minimized) 1f else 0f) }
    LaunchedEffect(minimized) {
        progress.animateTo(if (minimized) 1f else 0f, ImmersiveMotion.chromeSpring(reduceMotion))
    }
    val showTabs by remember { derivedStateOf { progress.value < 0.999f } }
    val showPill by remember { derivedStateOf { progress.value > 0.001f } }
    val moving by remember { derivedStateOf { progress.value > 0.001f && progress.value < 0.999f } }
    // Set as the dock is laid out: there is a mini player for the glass to close around.
    var miniPresent by remember { mutableStateOf(false) }
    val parting = remember { PartingGlass() }

    val density = LocalDensity.current
    val pillPx = with(density) { PILL_SIZE.roundToPx() }
    val gapPx = with(density) { CHROME_GAP.roundToPx() }
    val marginPx = with(density) { PARTING_MARGIN.roundToPx() }
    // The one dock is a choice; Spotless 13 and Studio keep the mini player and the tabs apart.
    val ownBar = Spotless13LookPref.on || studioHomeActive()
    val joined = OneDockPref.on && !ownBar
    // Search has a button of its own in the folded row. On Search itself the current tab's button
    // already is Search.
    val searchButton = !ownBar && tabs.selectedTab != Routes.Search.route
    // Apart, the folded button takes over from the bar's own Search circle as soon as it moves.
    val searchHandedOver = remember { { progress.value > 0.001f } }
    // The dock's glass, recorded for the tabs' selection lens to refract.
    val dockGlass = rememberLayerBackdrop()
    // Over bright content the whole chrome turns pale, over dim content dark (see GlassFlip).
    val spot = remember { ChromeSpot() }
    val flip = rememberChromeFlip(LocalImmersiveBackdrop.current, spot)
    // While it folds or parts, one piece of liquid glass draws every shape, so one becomes another as
    // Apple's does instead of fading across.
    val liquid = canPartAsLiquid() && !ownBar && moving
    val flowing = liquid && (miniPresent || !joined)
    // The folded mini player also gives its glass up while the flowing piece draws it.
    val glassGiven = joined || flowing
    val miniDock = remember(glassGiven, searchButton) {
        if (glassGiven || searchButton) MiniDock({ 1f - progress.value }, drawsGlass = glassGiven) else null
    }
    CompositionLocalProvider(LocalChromeFlip provides flip) { Box(
        modifier.fillMaxWidth().windowInsetsPadding(ImmersiveBarInsets)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Layout(
            contents = listOf<@Composable () -> Unit>(
                {
                    if (flowing) {
                        LiquidPartingPlate(parting)
                    } else if (joined) {
                        DockPlate(dockGlass.takeIf { LocalImmersiveBackdrop.current != null && !reduceMotion })
                    }
                },
                {
                    if (showTabs) TabBarContent(
                        selectedTab = tabs.selectedTab,
                        onTabClick = tabs.onTabClick,
                        modifier = Modifier,
                        useCompactGlyphs = true,
                        dockGlass = if (joined) dockGlass else null,
                        searchHidden = searchHandedOver.takeIf { searchButton && !joined },
                        bare = flowing && !joined,
                    )
                },
                {
                    if (showPill) MinimizedTabPill(tabs.selectedTab, glass = !flowing, onClick = { chrome?.expand() })
                },
                {
                    if (showPill && searchButton) FoldedDisc(
                        item = Routes.Search,
                        description = barLabel(Routes.Search),
                        tint = chromeText(),
                        role = Role.Tab,
                        glass = !flowing,
                        onClick = {
                            com.music.spotui.di.Haptics.pick()
                            tabs.onTabClick(Routes.Search)
                        },
                    )
                },
                // In one dock the capsule sits right on the tabs. Apart,
                // the gap above the bar goes with the capsule rather than being the layout's own:
                // the room it takes then opens and closes with it, and the bar glides instead of
                // stepping the last 8 dp once the capsule has gone.
                {
                    CompositionLocalProvider(LocalMiniDock provides miniDock) {
                        miniPlayer(if (joined) Modifier else Modifier.padding(bottom = CHROME_GAP))
                    }
                },
            ),
            modifier = Modifier
                .widthIn(max = CompactDockMaxWidth + CHROME_MARGIN * 2)
                .fillMaxWidth()
                .padding(horizontal = CHROME_MARGIN)
                .onGloballyPositioned(spot::at),
        ) { (plateSlot, tabSlot, pillSlot, searchSlot, miniSlot), constraints ->
            val p = progress.value
            val width = constraints.maxWidth
            val tab = tabSlot.firstOrNull()?.measure(Constraints(maxWidth = width))
            val pill = pillSlot.firstOrNull()?.measure(Constraints.fixed(pillPx, pillPx))
            val search = searchSlot.firstOrNull()?.measure(Constraints.fixed(pillPx, pillPx))
            val inlineX = pillPx + gapPx
            // The folded mini player stops short of Search, when that has a button of its own.
            val inlineWidth = width - inlineX - (if (searchButton) inlineX else 0)
            val miniWidth = lerp(width.toFloat(), inlineWidth.toFloat(), p).roundToInt().coerceIn(0, width)
            val mini = miniSlot.firstOrNull()?.measure(Constraints(minWidth = miniWidth, maxWidth = miniWidth))

            // The tab bar's height whether or not it is still composed, so nothing jumps when it goes.
            val tabHeight = tab?.height ?: pillPx
            // Includes the gap under the capsule: it collapses with the capsule (see the slot above).
            val miniHeight = mini?.height ?: 0
            val height = max(max(tabHeight, pillPx), if (miniHeight > 0) tabHeight + miniHeight else 0)
            // The gap the capsule carries under it.
            val miniGap = if (joined) 0 else gapPx
            val miniX = lerp(0f, inlineX.toFloat(), p).roundToInt()
            val miniY = lerp((height - tabHeight - miniHeight).toFloat(), (height - miniHeight + miniGap).toFloat(), p).roundToInt()
            // The dock's glass: around everything at rest, around the mini player alone once parted.
            // With nothing playing it is the tab bar's, and fades as the two buttons take over.
            miniPresent = miniHeight > 0
            val plateHeight = lerp((tabHeight + miniHeight).toFloat(), miniHeight.toFloat(), p).roundToInt()
            val plate = plateSlot.firstOrNull()?.measure(
                when {
                    flowing -> Constraints.fixed(width + 2 * marginPx, height + 2 * marginPx)
                    miniHeight > 0 -> Constraints.fixed(miniWidth, plateHeight.coerceAtLeast(0))
                    else -> Constraints.fixed(width, tabHeight)
                },
            )
            if (flowing) {
                val q = p.coerceIn(0f, 1f)
                val y = height - pillPx / 2f
                parting.apart = !joined
                if (joined) {
                    // The buttons as they are placed below: growing about their own centres.
                    val radius = pillPx / 2f * lerp(0.7f, 1f, q)
                    parting.plate = Rect(miniX.toFloat(), miniY.toFloat(), (miniX + miniWidth).toFloat(), (miniY + plateHeight).toFloat())
                    parting.left = Rect(Offset(pillPx / 2f, y), radius)
                    parting.right = if (search != null) Rect(Offset(width - pillPx / 2f, y), radius) else Rect.Zero
                } else {
                    // The tabs' pill draws in to the folded disc, and the Search circle to its own.
                    parting.plate = if (miniHeight > 0) {
                        Rect(miniX.toFloat(), miniY.toFloat(), (miniX + miniWidth).toFloat(), (miniY + miniHeight - miniGap).toFloat())
                    } else Rect.Zero
                    val pillEnd = width - tabHeight - TAB_COMPONENT_SPACING.toPx()
                    val tabTop = (height - tabHeight).toFloat()
                    val discTop = (height - pillPx).toFloat()
                    parting.left = lerpRect(
                        Rect(0f, tabTop, pillEnd, height.toFloat()),
                        Rect(0f, discTop, pillPx.toFloat(), height.toFloat()), q,
                    )
                    val circle = Rect((width - tabHeight).toFloat(), tabTop, width.toFloat(), height.toFloat())
                    parting.right = lerpRect(
                        circle,
                        if (search != null) Rect((width - pillPx).toFloat(), discTop, width.toFloat(), height.toFloat())
                        else Rect(circle.center, 0f),
                        q,
                    )
                }
                parting.parted = q
            }
            layout(width, height) {
                if (plate != null) {
                    if (flowing) plate.place(-marginPx, -marginPx, zIndex = -2f)
                    else if (miniHeight > 0) plate.place(miniX, miniY, zIndex = -2f)
                    else if (p == 0f) plate.place(0, height - plate.height, zIndex = -2f)
                    else if (p < 0.999f) plate.placeWithLayer(0, height - plate.height, zIndex = -2f) {
                        alpha = 1f - progress.value.coerceIn(0f, 1f)
                    }
                }
                // At rest the bar is placed plainly, like the mini player: a glass inside a placement
                // layer (even an identity one) is not sampled correctly. Only while it folds does it
                // get the layer for its alpha and scale.
                if (tab != null && p == 0f) {
                    tab.place(0, height - tab.height)
                } else if (joined || flowing) {
                    // No glass of their own in the dock or in the flowing piece: they only step aside.
                    tab?.placeWithLayer(0, height - tab.height) {
                        alpha = (1f - DOCK_TABS_FADE * progress.value).coerceIn(0f, 1f)
                    }
                } else {
                    tab?.placeWithLayer(0, height - tab.height) {
                        val q = progress.value.coerceIn(0f, 1f)
                        alpha = 1f - q
                        // Shrinks into the pill's corner.
                        transformOrigin = TransformOrigin(0f, 1f)
                        scaleX = lerp(1f, pillPx / tab.width.coerceAtLeast(1).toFloat(), q)
                        scaleY = lerp(1f, pillPx / tab.height.coerceAtLeast(1).toFloat(), q)
                    }
                }
                // Where the tabs only fade, the folded glyphs wait until they have gone, so there is
                // never one house over another.
                val waits = joined || flowing
                pill?.placeWithLayer(0, height - pill.height) {
                    val q = progress.value.coerceIn(0f, 1f)
                    alpha = if (waits) discAlpha(q) else q
                    // The flowing glass does the moving: the glyph on it keeps its size.
                    scaleX = if (flowing) 1f else lerp(0.7f, 1f, q)
                    scaleY = scaleX
                }
                search?.placeWithLayer(width - search.width, height - search.height) {
                    val q = progress.value.coerceIn(0f, 1f)
                    if (flowing) {
                        alpha = discAlpha(q)
                        scaleX = 1f
                    } else if (joined) {
                        alpha = discAlpha(q)
                        scaleX = lerp(0.7f, 1f, q)
                    } else {
                        // Starts where the bar's own circle stood, at its size, and settles to the pill's.
                        transformOrigin = TransformOrigin(1f, 1f)
                        scaleX = lerp(tabHeight / search.height.toFloat(), 1f, q)
                    }
                    scaleY = scaleX
                }
                // Apart, its own height carries the gap under the capsule, so beside the pill it sits
                // that much lower: flush with the pill, as the capsule is flush with the bar.
                // In the dock it is under the tabs' layer, whose lifted selection stands past their row.
                mini?.place(miniX, miniY, zIndex = if (joined) -1f else 0f)
            }
        }
    } }
}

/** The phone dock's glass. What lands between its controls stays in it, not on the page underneath. */
@Composable
private fun DockPlate(export: LayerBackdrop?) {
    CompositionLocalProvider(LocalGlassExport provides export) {
        Box(Modifier.immersiveBrowsingChromeSurface(DockShape).pointerInput(Unit) { detectTapGestures { } })
    }
}

/** The folded tab bar: the current tab's glyph on a glass disc; a tap unfolds it. */
@Composable
private fun MinimizedTabPill(selectedTab: String, glass: Boolean, onClick: () -> Unit) {
    val item = tabItems().firstOrNull { it.route == selectedTab } ?: Routes.Home
    val current = barLabel(item)
    FoldedDisc(
        item = item,
        description = stringResource(R.string.immersive_expand_tab_bar),
        tint = chromeAccent(),
        role = Role.Button,
        glass = glass,
        onClick = onClick,
        // TalkBack says which section is open, then what a tap does.
        modifier = Modifier.semantics { stateDescription = current },
    )
}

/** One round glass button beside the folded mini player. */
@Composable
private fun FoldedDisc(
    item: Routes,
    description: String,
    tint: Color,
    role: Role,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glass: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    // The same filled glyph the open bar shows.
    val glyph = compactTabGlyph(item, selected = true)
    Box(
        modifier = Modifier
            .size(PILL_SIZE)
            // Without its own glass while the parting draws one piece for all.
            .then(if (glass) Modifier.immersiveBrowsingChromeSurface(CircleShape, interactionSource = source) else Modifier)
            .clickable(
                interactionSource = source,
                indication = com.music.spotui.ui.components.FocusOnlyIndication,
                role = role,
                onClick = onClick,
            )
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (glyph != null) {
            Icon(glyph, contentDescription = description, tint = tint, modifier = Modifier.size(COMPACT_TAB_GLYPH_DP.dp))
        } else {
            Icon(painterResource(item.icon), contentDescription = description, tint = tint, modifier = Modifier.size(25.dp))
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
