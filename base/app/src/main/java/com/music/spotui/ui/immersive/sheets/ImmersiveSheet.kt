/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/components/SongActionsSheet.kt (TintedSheet, ActionRow,
 * SheetTrackHeader, SheetHeading, GroupSeparator) and ArtworkBackdrop.kt at edc1e6f.
 * Modified for Myspoti, 2026-10. 2026-12: the sheet's own ground and its blurred cover wash are
 * gone: every sheet is drawn on the look's one material (ImmersiveGlassSheet), and only the
 * cover's accent is kept from the song.
 */
package com.music.spotui.ui.immersive.sheets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveSongTitle
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.look.rememberArtworkColors
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * The sheets' corners (BitChord's `SHEET_SHAPE`, now on all four): a sheet is a tray floating an
 * [SHEET_EDGE_INSET] above the bottom of the window, so its bottom corners are seen.
 */
val ImmersiveSheetShape = RoundedCornerShape(34.dp)

/** How far a sheet floats from the sides of the window, and its corner radius' own air. */
val SHEET_EDGE_INSET = 8.dp

/**
 * The accent the sheet being drawn gives its values, ticks and highlights. The ground is never a
 * colour of its own any more: it is the look's glass, and the accent is what still comes from the
 * song (see [rememberImmersiveSheetAccent]).
 *
 * A [State], not a colour: the accent warms in over [ImmersiveMotion.SHEET_TINT_MS] when a sheet
 * opens, and as a colour it recomposed every row of the sheet — and the glass it is drawn on — on
 * every frame of that fade. Read where it is painted, only what paints it follows.
 */
val LocalImmersiveSheetAccent = staticCompositionLocalOf<State<Color>> { NoSheetAccent }

private val NoSheetAccent = mutableStateOf(Immersive.Accent)

/** How a row is drawn: the sheet's full-width list, or the compact rows of a held item's popup. */
enum class ImmersiveRowStyle { Sheet, Menu }

/** Set by whichever surface the rows are drawn on; see [ImmersiveHeldContextMenu]. */
val LocalImmersiveRowStyle = staticCompositionLocalOf { ImmersiveRowStyle.Sheet }

/**
 * A cover's accent: its dominant colour brightened. Without a cover ([imageUrl] null) Myspoti's
 * own accent. The first sight of a cover warms in; a known one is right on the first frame, and
 * "reduce motion" turns the fade into a cut.
 */
@Composable
fun rememberImmersiveSheetAccent(imageUrl: String?): State<Color> {
    val hasCover = !imageUrl.isNullOrBlank()
    val colors = rememberArtworkColors(if (hasCover) spotifyImageUrl(imageUrl) ?: imageUrl else null).colors
    val seed = colors.firstOrNull() ?: Immersive.AccentInk
    val target = remember(seed, hasCover, Immersive.light) {
        if (!hasCover) return@remember Immersive.AccentInk
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(seed.toArgb(), hsl)
        // The sheet's own accent is ink on its glass: in light it is held to 4.5:1 like the look's.
        Immersive.inkOf(Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1].coerceIn(0.55f, 1f), 0.68f))))
    }
    val spec = if (rememberReduceMotion()) snap<Color>() else tween(ImmersiveMotion.SHEET_TINT_MS)
    return animateColorAsState(target, spec, label = "sheetAccent")
}

/**
 * The song sheets of the Immersive look — song options, meaning, the sleep timer: a modal sheet
 * that drags, flings and settles like Material's, painted on the look's glass ([ImmersiveGlassSheet])
 * rather than on a ground of its own. With an [imageUrl] the rows take that cover's accent,
 * without one the look's own.
 *
 * The rows scroll inside, capped at [maxHeightFraction] of the screen (or exactly that when
 * [expand] is set, for lists that bring their own scrolling), with the iOS rubber band.
 * [content] is a column; use [ImmersiveSheetRow] and friends for what goes in it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    maxHeightFraction: Float = 0.85f,
    expand: Boolean = false,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    ImmersiveSheetOnGlass(
        onDismiss = onDismiss,
        accent = rememberImmersiveSheetAccent(imageUrl),
        // Straight to full height, as the song sheets have always opened.
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        maxHeight = LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction,
        expand = expand,
        scrollable = scrollable,
        modifier = modifier,
        content = content,
    )
}

/** The sheet's heading: [title] in the page-title face, an optional quiet [subtitle] under it. */
@Composable
fun ImmersiveSheetTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Immersive.TextSecondary,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Immersive.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = Immersive.Subhead.copy(color = subtitleColor), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

/**
 * What a sheet is about, at its head: a 52 dp cover, the [title] (with the explicit badge) and a
 * [subtitle]. BitChord's `SheetTrackHeader`; the cover is a rounded square, or a circle for artists.
 */
@Composable
fun ImmersiveSheetHeader(
    title: String,
    subtitle: String?,
    coverUrl: String?,
    modifier: Modifier = Modifier,
    explicit: Boolean = false,
    round: Boolean = false,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ImmersiveCover(coverUrl, Modifier.size(52.dp), if (round) CircleShape else RoundedCornerShape(8.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            ImmersiveSongTitle(title, explicit, Immersive.BodyStrong, Immersive.Text)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The hairline under a header. */
@Composable
fun ImmersiveSheetDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 0.5.dp, color = Immersive.Separator)
}

/**
 * One line of a sheet's menu (BitChord's `ActionRow`): glyph, [label] and an optional [value] on
 * the right in the sheet's accent. [tint] is for rows whose glyph carries state (a filled heart);
 * [leading] replaces the glyph (a download badge). In the popup of a held item the label leads and
 * the glyph sits at the far edge, as in context menus. Press shrinks it, no ripple.
 */
@Composable
fun ImmersiveSheetRow(
    icon: ImageVector?,
    label: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    tint: Color? = null,
    /** Paints the glyph in the sheet's accent, read where it is drawn (a lyrics translation, a timer). */
    tinted: Boolean = false,
    accent: State<Color> = LocalImmersiveSheetAccent.current,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val menu = LocalImmersiveRowStyle.current == ImmersiveRowStyle.Menu
    val alpha = if (enabled) 1f else 0.4f
    // Read only by a row that paints in the accent, so the others never follow its fade.
    val glyphTint = tint?.copy(alpha = alpha) ?: if (tinted) accent.value.copy(alpha = alpha) else null
    val glyph: @Composable () -> Unit = {
        Box(Modifier.size(if (menu) 20.dp else 24.dp), contentAlignment = Alignment.Center) {
            when {
                leading != null -> leading()
                icon != null -> Icon(
                    icon, contentDescription = null,
                    tint = glyphTint ?: Immersive.Text.copy(alpha = alpha),
                    modifier = Modifier.size(if (menu) 20.dp else 22.dp),
                )
            }
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .immersiveClickable(onClick = onClick, enabled = enabled, pressedScale = 0.98f)
            .then(
                if (menu) Modifier.heightIn(min = 46.dp).padding(horizontal = 18.dp, vertical = 11.dp)
                else Modifier.padding(horizontal = 22.dp, vertical = 15.dp),
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!menu) {
            glyph()
            Spacer(Modifier.width(18.dp))
        }
        Text(
            text = label,
            style = Immersive.Body.copy(color = Immersive.Text.copy(alpha = alpha)),
            maxLines = if (menu) 2 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(value, style = Immersive.Body.copy(color = accent.value.copy(alpha = alpha)), maxLines = 1)
        }
        if (menu) {
            Spacer(Modifier.width(14.dp))
            glyph()
        }
    }
}

/**
 * A choice in a list: [label] (and an optional [detail]) with a tick in the sheet's accent when
 * [selected]. For the sleep timer, sort orders, quality pickers.
 */
@Composable
fun ImmersiveSheetOption(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    detail: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val accent = LocalImmersiveSheetAccent.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .immersiveClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(horizontal = 22.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Immersive.Body.copy(color = if (danger) Immersive.AccentInk else Immersive.Text))
            if (!detail.isNullOrBlank()) Text(detail, style = Immersive.Subhead)
        }
        // The tick arrives and leaves on its own beat instead of between two frames: it fades and
        // scales from the row's line. "Remove animations": it is simply there, as before.
        val reduceMotion = rememberReduceMotion()
        val tick = tween<Float>(ImmersiveMotion.FADE_MS)
        AnimatedVisibility(
            visible = selected,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tick) + scaleIn(tick, initialScale = 0.6f),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tick) + scaleOut(tick, targetScale = 0.6f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(12.dp))
                Icon(Icons.Rounded.Check, contentDescription = null, tint = accent.value, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** A grey line of explanation or an empty state inside a sheet. */
@Composable
fun ImmersiveSheetNote(text: String, modifier: Modifier = Modifier, style: TextStyle = Immersive.Subhead) {
    Text(text, style = style, modifier = modifier.padding(horizontal = 22.dp, vertical = 14.dp))
}
