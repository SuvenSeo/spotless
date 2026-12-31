package com.music.spotui.ui.immersive.motion

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.Routes

/**
 * The motion constants of the Immersive look in one place, so screens share one feel instead of
 * each picking numbers. The springs are BitChord's (medium-low stiffness for moving things,
 * high for press feedback); pages push like a navigation stack, the old page sliding a third of
 * the way as the new one covers it.
 */
object ImmersiveMotion {
    /** Placement of rows in a list (reorder, insert, filter). */
    fun <T> placementSpring() = spring<T>(stiffness = Spring.StiffnessMediumLow)

    /**
     * The floating chrome folding and unfolding (the tab bar minimizing to a pill, the top bar's
     * controls shrinking): a soft spring with a hint of overshoot. Snaps under "reduce motion".
     */
    fun <T> chromeSpring(reduce: Boolean = false): androidx.compose.animation.core.FiniteAnimationSpec<T> =
        // A tap, not a throw: WWDC18's rule is 100% damping "because the tap doesn't have any
        // momentum", so the bar folds to its pill without overshooting the mark.
        if (reduce) androidx.compose.animation.core.snap() else spring<T>(response = 0.35f, damping = 1f)

    /**
     * The one set of durations and springs of the Immersive look (iOS 26 feel): everything that
     * moves on a finger uses a spring, everything that fades uses these. Screens pick from here
     * instead of writing their own numbers.
     */
    const val FADE_MS = 150
    const val MEDIUM_MS = 320
    const val LONG_MS = 420
    const val TINT_MS = 600

    /** A sheet warming into its cover's colours the first time it is seen: quicker than the player's [TINT_MS], as a sheet is brief. */
    const val SHEET_TINT_MS = 400

    /**
     * A spring written the way Apple writes it: [response] is the period of the undamped
     * oscillator in seconds and [damping] the damping fraction, exactly SwiftUI's
     * `spring(response:dampingFraction:)`. Compose takes a stiffness instead, and its simulator
     * reports the natural frequency squared, so `stiffness = (2π / response)²` — which is why the
     * numbers below are quoted as responses and not as stiffnesses nobody can reason about.
     * (WWDC18 "Designing Fluid Interfaces": 100% damping for a tap, ~80% for a swipe.)
     */
    fun <T> spring(response: Float, damping: Float): androidx.compose.animation.core.SpringSpec<T> {
        val omega = (2.0 * Math.PI / response).toFloat()
        return spring(dampingRatio = damping, stiffness = omega * omega)
    }

    /** Whether the interactions overshoot a little ("Bouncy motion", off by default). */
    private val bubbly: Boolean
        get() = com.music.spotui.data.preferences.BubblyMotionPref.on

    /** Press feedback (scale under the finger): stiff, with the smallest wobble on the way back. */
    fun <T> pressSpring() =
        if (bubbly) spring<T>(stiffness = 760f, dampingRatio = 0.62f) else spring<T>(stiffness = 900f)

    /**
     * Glass objects that travel (the tab selection pill, a lens). Response 0.35, damping 0.86 —
     * Apple's `interactiveSpring` damping, which is the driest value it documents, because these
     * move under a finger rather than being thrown.
     */
    fun <T> glassSpring() = spring<T>(response = 0.35f, damping = if (bubbly) 0.74f else 0.86f)

    /** Release of a glass surface after a press: 0.66, a visible little bounce as it settles back. */
    fun <T> releaseSpring() = spring<T>(response = 0.30f, damping = if (bubbly) 0.66f else 0.80f)

    /** Content that resizes inside a floating container (controls opening in a pill). */
    fun <T> sizeSpring() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    /**
     * The full player rising from the mini player and going back: critically damped with a long
     * soft landing. Snaps under "reduce motion".
     */
    fun slideSpring(reduce: Boolean = false): androidx.compose.animation.core.AnimationSpec<Float> =
        if (reduce) androidx.compose.animation.core.snap()
        // Response 0.45, critically damped: the player rises and settles without a bounce.
        else spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 195f, // (2π / 0.45)²
            visibilityThreshold = 0.5f,
        )

    /** A page pushed or popped by the nav host. */
    private const val PAGE_MS = 380

    /**
     * The mini player's arrival over the tab bar and its departure: one beat for both, and for
     * the room it takes up, so the two never drift apart.
     */
    private const val MINI_PLAYER_MS = 250

    /** The one curve and length of the arrival and the departure: fade, travel and room agree. */
    private fun <T> miniPlayerSpec(): androidx.compose.animation.core.FiniteAnimationSpec<T> =
        tween(MINI_PLAYER_MS, easing = FastOutSlowInEasing)

    /**
     * The mini player arriving over the tab bar, and leaving it: a fade behind a rise (or sink)
     * of [risePx], with the height it occupies opening or closing on the same beat — the bar
     * underneath then glides instead of jumping the moment a song starts or stops. A cut under
     * "reduce motion".
     */
    fun miniPlayerEnter(reduce: Boolean, risePx: Int): EnterTransition =
        if (reduce) EnterTransition.None
        else fadeIn(miniPlayerSpec()) +
            slideInVertically(miniPlayerSpec()) { risePx } +
            expandVertically(miniPlayerSpec(), expandFrom = Alignment.Bottom)

    fun miniPlayerExit(reduce: Boolean, risePx: Int): ExitTransition =
        if (reduce) ExitTransition.None
        else fadeOut(miniPlayerSpec()) +
            slideOutVertically(miniPlayerSpec()) { risePx } +
            shrinkVertically(miniPlayerSpec(), shrinkTowards = Alignment.Bottom)

    /**
     * Enter/exit specs for `NavHost` in the Immersive look. Switching between the three tabs is
     * a short fade, as in Classic (tabs are siblings, not a stack): the tab arriving fades in
     * over the one leaving, which fades out on the same beat instead of vanishing between two
     * frames. With "reduce motion" a page change is a cut. Pass them as `enterTransition`,
     * `exitTransition`, `popEnterTransition`, `popExitTransition`.
     *
     * Page transitions: the slides here, the fades run by the page itself ([PageFade], see
     * MyNavHost's `page`), so the Liquid Glass sampling a page fades with it frame by frame
     * instead of jumping once the transition is over.
     */
    object Pages {
        private val tabOrder = listOf(Routes.Home.route, Routes.Search.route, Routes.Library.route)
        private val tabRoutes = tabOrder.toSet()
        // Matches the Immersive dock: Search is separate, at the far end.
        private val springOrder = listOf(Routes.Home.route, Routes.Library.route, Routes.Radio.route, Routes.Search.route)
        private val springRoutes = springOrder.toSet()

        internal fun isSpringTab(route: String?) = route in springRoutes

        internal fun springTabStep(from: String?, to: String?): Int =
            step(springOrder, from, to)

        private fun step(order: List<String>, from: String?, to: String?): Int {
            val a = order.indexOf(from)
            val b = order.indexOf(to)
            return if (a < 0 || b < 0) 0 else b.compareTo(a)
        }

        private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(springTabs: Boolean): Boolean {
            val routes = if (springTabs) springRoutes else tabRoutes
            return initialState.destination.route in routes && targetState.destination.route in routes
        }

        /**
         * Which way the tabs moved: +1 when the new one sits after the old in the bar (it comes in
         * from the right, the old one leaves to the left), -1 the other way, 0 for the same tab.
         * The bar's pill slides with the finger, so the page behind it now moves with it instead of
         * dissolving under it.
         */
        private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabStep(springTabs: Boolean): Int =
            step(if (springTabs) springOrder else tabOrder, initialState.destination.route, targetState.destination.route)

        /**
         * A tab switch: one sheet of pages moving together, [TAB_MOVE_MS] on the Standard curve and
         * no fade at all. Both pages stay opaque and move the same short step, so the new one slides
         * in over the old — a cross-fade under a sliding pill read as a dissolve, which is what was
         * there before (and, with the fade finishing early, as nothing at all).
         */
        private const val TAB_MOVE_MS = 300
        private const val TAB_SHIFT = 0.20f
        private val Standard = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)

        private const val SPRING_TAB_SHIFT = 0.32f
        private fun tabSpring() = spring<IntOffset>(
            dampingRatio = 0.73f, stiffness = 550f, visibilityThreshold = IntOffset(1, 1),
        )
        private fun tabIn(step: Int, springTabs: Boolean): EnterTransition =
            if (springTabs) slideInHorizontally(tabSpring()) { (it * SPRING_TAB_SHIFT * step).toInt() }
            else slideInHorizontally(tween(TAB_MOVE_MS, easing = Standard)) { (it * TAB_SHIFT * step).toInt() }

        private fun tabOut(step: Int, springTabs: Boolean): ExitTransition =
            if (springTabs) slideOutHorizontally(tabSpring()) { (-it * SPRING_TAB_SHIFT * step).toInt() }
            else slideOutHorizontally(tween(TAB_MOVE_MS, easing = Standard)) { (-it * TAB_SHIFT * step).toInt() }

        // Navigation owns the gesture, including cancellation and the final pop. Geometry,
        // the page layer and the artwork all seek on the same clock; no extra Back callback.
        internal val fluidCurve = Easing { FluidPage.travel(it) }
        private fun glide() = tween<IntOffset>(FluidPage.DURATION_MS, easing = fluidCurve)
        private fun gentleTab() = spring(
            dampingRatio = .91f, stiffness = 495f, visibilityThreshold = IntOffset(1, 1),
        )

        private fun fluidIn(step: Int?, pop: Boolean, direction: Int): EnterTransition = when {
            step == 0 -> EnterTransition.None
            step != null -> slideInHorizontally(gentleTab()) { (it * FluidPage.TAB_SHIFT * step).toInt() }
            pop -> slideInHorizontally(glide()) { (-direction * it * FluidPage.DEPTH).toInt() }
            else -> slideInHorizontally(glide()) { (direction * it * FluidPage.DEPTH).toInt() }
        }

        private fun fluidOut(step: Int?, pop: Boolean, direction: Int): ExitTransition = when {
            step == 0 -> ExitTransition.None
            step != null -> slideOutHorizontally(gentleTab()) { (-it * FluidPage.TAB_TRAIL * step).toInt() }
            pop -> slideOutHorizontally(glide()) { (direction * it * FluidPage.REVEAL).toInt() }
            else -> slideOutHorizontally(glide()) { (-direction * it * FluidPage.DEPTH).toInt() }
        }

        fun enter(reduce: Boolean, springTabs: Boolean = false, fluid: Boolean = false, direction: Int = 1): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
            val tab = isTabSwitch(springTabs)
            // A tab move is a slide, not a fade: the page stays opaque for the whole of it.
            PageFade.enterMs = if (reduce) 1 else if (tab) 1 else PAGE_MS / 2
            when {
                // "Remove animations": nothing moves, and nothing fades either — a 150 ms fade up
                // from the page's own colour was a visible dip on every navigation for the people
                // who asked for no motion.
                reduce -> EnterTransition.None
                // Tabs: the page moves with the bar. Without an enter transition Compose detaches
                // the outgoing tab immediately (#172), so there is always one.
                fluid -> fluidIn(if (tab) tabStep(springTabs) * direction else null, pop = false, direction = direction)
                tab -> (tabStep(springTabs) * direction).let { step -> if (step == 0) fadeIn(tween(FADE_MS)) else tabIn(step, springTabs) }
                else -> slideInHorizontally(spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1))) { direction * it }
            }
        }

        fun exit(reduce: Boolean, springTabs: Boolean = false, fluid: Boolean = false, direction: Int = 1): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
            val tab = isTabSwitch(springTabs)
            PageFade.exitMs = if (reduce) 1 else if (tab) 1 else PAGE_MS
            when {
                reduce -> ExitTransition.None
                fluid -> fluidOut(if (tab) tabStep(springTabs) * direction else null, pop = false, direction = direction)
                tab -> (tabStep(springTabs) * direction).let { step -> if (step == 0) fadeOut(tween(FADE_MS)) else tabOut(step, springTabs) }
                else -> slideOutHorizontally(tween(PAGE_MS)) { -direction * it / 3 }
            }
        }

        fun popEnter(reduce: Boolean, springTabs: Boolean = false, fluid: Boolean = false, direction: Int = 1): AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
            val tab = isTabSwitch(springTabs)
            PageFade.enterMs = if (reduce) 1 else if (tab) 1 else PAGE_MS
            when {
                reduce -> EnterTransition.None
                fluid -> fluidIn(if (tab) tabStep(springTabs) * direction else null, pop = true, direction = direction)
                tab -> (tabStep(springTabs) * direction).let { step -> if (step == 0) fadeIn(tween(FADE_MS)) else tabIn(step, springTabs) }
                else -> slideInHorizontally(tween(PAGE_MS)) { -direction * it / 3 }
            }
        }

        fun popExit(reduce: Boolean, springTabs: Boolean = false, fluid: Boolean = false, direction: Int = 1): AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
            val tab = isTabSwitch(springTabs)
            PageFade.exitMs = if (reduce) 1 else if (tab) 1 else PAGE_MS / 2
            when {
                reduce -> ExitTransition.None
                fluid -> fluidOut(if (tab) tabStep(springTabs) * direction else null, pop = true, direction = direction)
                tab -> (tabStep(springTabs) * direction).let { step -> if (step == 0) fadeOut(tween(FADE_MS)) else tabOut(step, springTabs) }
                else -> slideOutHorizontally(tween(PAGE_MS)) { direction * it }
            }
        }
    }

    /**
     * A panel replacing another inside the player (lyrics <-> queue, artwork <-> lyrics): brisk,
     * and a cut under "Remove animations" — the two panels it holds are the two heaviest lists in
     * the app (a lyric clock and a reorderable queue), so a fade is also two of them composed.
     */
    @Composable
    fun panelFadeSpec(): androidx.compose.animation.core.FiniteAnimationSpec<Float> =
        if (rememberReduceMotion()) androidx.compose.animation.core.snap()
        else tween(220, easing = FastOutSlowInEasing)

    /**
     * How long the page coming in fades in, and the one leaving fades out, in the transition
     * starting: set by [Pages] when the navigation picks its transition, read by the pages.
     */
    object PageFade {
        @Volatile var enterMs: Int = PAGE_MS / 2
        @Volatile var exitMs: Int = PAGE_MS
    }
}

/**
 * Items of a lazy list glide to their new place (no cross-fade, the list stays readable), and
 * stay put under "reduce motion". Use on every row of an Immersive list.
 */
@Composable
fun LazyItemScope.immersiveItemPlacement(): Modifier {
    if (rememberReduceMotion()) return Modifier
    return Modifier.animateItem(
        fadeInSpec = null,
        fadeOutSpec = null,
        placementSpec = ImmersiveMotion.placementSpring(),
    )
}
