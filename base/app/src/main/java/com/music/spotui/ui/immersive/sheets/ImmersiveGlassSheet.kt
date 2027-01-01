package com.music.spotui.ui.immersive.sheets

import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.ui.components.FocusOnlyIndication
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.rememberImmersiveOverscrollFactory
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.GlassHold
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.launch

/**
 * A bottom sheet on the look's glass: [ImmersiveSheetShape] drawn with the shared
 * `immersiveGlassSurface`, so it takes whatever the glass looks like (Liquid Glass, the frost, or
 * the fallback below Android 12), with the grab handle on it. The sheet opens and settles on
 * Material's own spring-anchored drag. The content brings its own rows, its own scrolling and its
 * insets (the Classic sheets' contents work unchanged on it).
 *
 * The sheet never scrolls the content itself: almost every content here already scrolls (a
 * `verticalScroll` column, a list), and two scrollers nested in the same direction is not a layout
 * Compose can measure — it throws "Vertically scrollable component was measured with an infinity
 * maximum height constraints" and takes the app down with it. Only the song sheets, whose rows are
 * plain and come with no scroll of their own, take the sheet's scroll ([ImmersiveSheetOnGlass]
 * with `scrollable = true`); this one keeps that out of reach.
 *
 * The material is the whole ground, so the page behind it reads through and it is the same object
 * as the tab bar and the mini player. Over a page that has taken its cover's colour, the glass
 * carries a light tint of it ([rememberSheetTint]).
 *
 * The sheet floats: [SHEET_EDGE_INSET] of the page shows down each side, and a further
 * [SHEET_EDGE_INSET] over the navigation bar, which it also consumes, so a sheet opened from the
 * player still samples the player it was opened over and no longer sits on the bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveGlassSheet(
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    ImmersiveSheetOnGlass(onDismiss = onDismiss, sheetState = sheetState, scrollable = false, content = content)
}

/**
 * The same sheet for the song sheets, which cap its height and whose rows take a cover's accent.
 *
 * @param accent what the rows' values, ticks and highlights take.
 * @param maxHeight null lets the sheet take the height of its content; otherwise it is capped (or,
 * with [expand], held at exactly that height).
 * @param scrollable false for content that scrolls itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImmersiveSheetOnGlass(
    onDismiss: () -> Unit,
    accent: State<Color> = LocalImmersiveSheetAccent.current,
    maxHeight: Dp? = null,
    expand: Boolean = false,
    scrollable: Boolean = true,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    // The page behind stops animating for the glass while a sheet covers it (see GlassHold): its
    // playing bars and seek bar redrew it fifteen times a second, and every one of those frames
    // re-ran the sheet's own blur and lens on top of whatever the sheet was scrolling.
    DisposableEffect(Unit) {
        GlassHold.enter()
        onDispose { GlassHold.exit() }
    }
    // Read here, where the page's own colour is still in scope: the sheet clears it below.
    val pageColour = sheetPageColour()
    val tint = rememberSheetTint(pageColour)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // The material paints the sheet, its corners, rim and shadow: a transparent container has
        // nothing to clip or to hang a handle on, which is why they are drawn below.
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        // A lighter dim than Material's, so the page still shows through the sheet's glass.
        scrimColor = Color.Black.copy(alpha = if (Immersive.light) 0.18f else 0.24f),
        dragHandle = null,
        contentWindowInsets = { WindowInsets.displayCutout },
    ) {
        com.music.spotui.ui.components.FullScreenDialogEffect()
        // A sheet whose content grows or shrinks while it is open (a section opened, a row added,
        // an option turning into a second line) travels to its new height on the look's spring:
        // the glass edge moves with it, and nothing below it snaps to its new place.
        val reduceMotion = rememberReduceMotion()
        val page = Immersive.Page
        val solid = animateFloatAsState(
            targetValue = if (sheetState.hasPartiallyExpandedState && sheetState.targetValue == SheetValue.Expanded) FULL_SHEET_SOLID else 0f,
            animationSpec = if (reduceMotion) snap() else tween(ImmersiveMotion.MEDIUM_MS),
            label = "fullSheet",
        )
        CompositionLocalProvider(
            LocalImmersiveSheetAccent provides accent,
            // The sheet is its own ground: a tinted page's ink stays with the page behind it.
            com.music.spotui.ui.immersive.components.LocalPageInk provides null,
            com.music.spotui.ui.immersive.screens.LocalEditorialArtwork provides null,
            // A sheet opened from this one stays in the same light.
            LocalSheetPageColour provides pageColour,
            LocalOverscrollFactory provides rememberImmersiveOverscrollFactory(),
        ) {
            Column(
                modifier
                    .fillMaxWidth()
                    // A tray floating over the page rather than a drawer filling the width: the
                    // window's edges, then the navigation bar's own band, then its air.
                    .padding(horizontal = SHEET_EDGE_INSET)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = SHEET_EDGE_INSET)
                    .then(
                        when {
                            maxHeight == null -> Modifier
                            expand -> Modifier.height(maxHeight)
                            else -> Modifier.heightIn(max = maxHeight)
                        },
                    )
                    .immersiveGlassSurface(ImmersiveSheetShape, tint = tint, thick = true)
                    // As iOS's sheets: pulled up to full height the glass turns more solid, so a long
                    // list reads on its own ground.
                    .drawBehind {
                        val a = solid.value
                        if (a > 0f) drawOutline(ImmersiveSheetShape.createOutline(size, layoutDirection, this), page.copy(alpha = a))
                    }
                    .animateContentSize(if (reduceMotion) snap() else ImmersiveMotion.sizeSpring()),
            ) {
                // Drawn rather than taken from BottomSheetDefaults, whose handle carries 22 dp of
                // padding each side. Outside the scrolling rows so it stays put as a grab target.
                SheetHandle(sheetState, onDismiss, Modifier.align(Alignment.CenterHorizontally))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = expand)
                        .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    content = content,
                )
            }
        }
    }
}

/** How much of the page colour a sheet pulled to full height takes on over its glass. */
private const val FULL_SHEET_SOLID = 0.55f

/**
 * The grab handle, as a control: a tap opens a half-open sheet and closes an open one, and TalkBack
 * can expand, collapse and close from it. Drawn small; it answers taps over 48 dp.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetHandle(state: SheetState, onDismiss: () -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val name = stringResource(R.string.sheet_handle)
    val expand = stringResource(R.string.sheet_handle_expand)
    val shrink = stringResource(R.string.sheet_handle_collapse)
    val close = stringResource(R.string.sheet_handle_close)
    val half = state.currentValue == SheetValue.PartiallyExpanded
    fun leave() { scope.launch { state.hide() }.invokeOnCompletion { if (!state.isVisible) onDismiss() } }
    fun open() { scope.launch { state.expand() } }
    Box(
        modifier
            .size(width = 72.dp, height = 20.dp)
            .clickable(
                interactionSource = null,
                indication = FocusOnlyIndication,
                onClickLabel = if (half) expand else close,
                role = Role.Button,
                onClick = { if (half) open() else leave() },
            )
            .semantics {
                contentDescription = name
                customActions = buildList {
                    if (half) add(CustomAccessibilityAction(expand) { open(); true })
                    else if (state.hasPartiallyExpandedState) {
                        add(CustomAccessibilityAction(shrink) { scope.launch { state.partialExpand() }; true })
                    }
                    add(CustomAccessibilityAction(close) { leave(); true })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 34.dp, height = 4.dp)
                .clip(CircleShape)
                .background(Immersive.Text.copy(alpha = 0.45f)),
        )
    }
}
