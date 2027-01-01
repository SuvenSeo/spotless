/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/components/Common.kt (MessageState)
 * and sharedUi/.../ui/components/Skeletons.kt (the Play / Shuffle pair's metrics) at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.ui.components.GlyphSwap
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.player.LocalPlayerTint
import com.music.spotui.ui.immersive.player.drawControlSheen
import com.music.spotui.ui.immersive.player.glassSwell
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.shell.rememberGlassPress
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.LocalInsidePlayerOverlay

/**
 * The least height of the page action buttons (Play / Shuffle), and what their skeleton reserves.
 * A least, not a fixed height: at the phone's larger text sizes the label wraps and the button
 * grows with it (Dynamic Type).
 */
val ImmersiveActionButtonHeight = 50.dp

/** The curve of light on a filled button: fainter than on a clear plate, whose body shows less. */
private const val BUTTON_SHEEN = 0.6f

/**
 * A button of the Immersive look: an optional [icon] and a [text] on a [Immersive.Raised] fill in
 * the accent colour; [filled] swaps it for an accent fill with white content (the primary action).
 * It shrinks a little under the finger.
 */
@Composable
fun ImmersiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    filled: Boolean = false,
    shape: Shape = Immersive.Button,
    enabled: Boolean = true,
) {
    // Lighting up (Shuffle on) fades the fill and the content instead of swapping them in one frame.
    val reduce = rememberReduceMotion()
    val content by animateColorAsState(if (filled) Immersive.OnAccent else Immersive.AccentInk, stateFade(reduce), label = "buttonContent")
    val fill by animateColorAsState(if (filled) Immersive.Accent else Immersive.Raised, stateFade(reduce), label = "buttonFill")
    Row(
        modifier = modifier
            .immersiveClickable(onClick = onClick, enabled = enabled)
            // At the default text size the min height is what one line plus this padding wants
            // (21 + 2 x 12 = 45 < 50), so the button is the 50 dp it was.
            .heightIn(min = ImmersiveActionButtonHeight)
            .glassRim(shape)
            .clip(shape)
            .background(fill)
            .drawBehind { drawControlSheen(BUTTON_SHEEN) }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            // Play turning into Pause: the glyphs swap as the player's do.
            GlyphSwap(icon) { Icon(it, contentDescription = null, tint = content, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = Immersive.BodyStrong.copy(color = content, fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}

/** A round 44 dp icon button on [Immersive.Raised] (a download toggle, a follow, a share). */
@Composable
fun ImmersiveCircleButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Immersive.Accent,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    plate: Modifier? = null,
) {
    // A toggle (save, follow, download) changes glyph and colour in a short spring and fade
    // instead of in one frame; nothing runs on first display.
    val shownTint by animateColorAsState(tint, stateFade(rememberReduceMotion()), label = "circleTint")
    Box(
        modifier = modifier
            .immersiveClickable(onClick = onClick)
            .size(size)
            .then(if (plate == null) Modifier.glassRim(CircleShape) else Modifier)
            .clip(CircleShape)
            .then(plate ?: Modifier.background(Immersive.Raised).drawBehind { drawControlSheen(BUTTON_SHEEN) }),
        contentAlignment = Alignment.Center,
    ) {
        GlyphSwap(icon) { Icon(it, contentDescription = contentDescription, tint = shownTint, modifier = Modifier.size(22.dp)) }
    }
}

// The portrait full-bleed player opts in only beneath its inline panels. Separate sheets have
// a real source to sample and keep their existing glass. The value is a bright-art contrast shade.
internal val LocalInlinePlayerPlate = staticCompositionLocalOf<Float?> { null }

/** A round 36 dp Lyrics or Queue action. The selected disc stays lit; loading replaces its glyph. */
@Composable
fun ImmersiveToggleChip(
    icon: ImageVector,
    contentDescription: String,
    on: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val shade = LocalInlinePlayerPlate.current
    val matchPlayer = shade != null && LocalInsidePlayerOverlay.current &&
        LocalImmersiveBackdrop.current != null && !Immersive.light && !SolidSurfacesPref.on
    val playerTint = LocalPlayerTint.current
    // Lit and unlit are one button whose light comes up, not two that replace each other.
    val lit = animateFloatAsState(
        targetValue = if (on) 1f else 0f,
        animationSpec = if (rememberReduceMotion()) snap() else tween(ImmersiveMotion.FADE_MS),
        label = "chipLit",
    )
    val litFill = Immersive.Text
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(36.dp)
            .then(
                if (matchPlayer) {
                    // A child cannot refract its own player recording. Match the translucent
                    // plate used by Favorite and More instead of drawing the black fallback.
                    Modifier
                        .glassSwell(rememberGlassPress(source))
                        .glassRim(CircleShape)
                        .clip(CircleShape)
                        .drawBehind {
                            if (shade > 0f) drawRect(Color.Black.copy(alpha = shade))
                            drawRect(playerTint.value.copy(alpha = .18f))
                            drawControlSheen()
                        }
                } else {
                    Modifier
                        // A plate of its own under the glass: the material's body is a dark
                        // tint, so over a black page the chip was a rim and a glyph with no
                        // button in it. This lifts it enough to read as one on any ground.
                        .background(Immersive.Text.copy(alpha = 0.10f), CircleShape)
                        .immersiveGlassSurface(CircleShape, interactionSource = source)
                },
            )
            .drawBehind {
                val share = lit.value
                if (share > 0f) drawCircle(litFill, alpha = share.coerceAtMost(1f))
            }
            .clickable(
                interactionSource = source,
                indication = com.music.spotui.ui.components.FocusOnlyIndication,
                enabled = !loading,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        val ink = lerp(if (matchPlayer) playerTint.value else Immersive.Text, Immersive.Page, lit.value)
        if (loading) {
            CircularProgressIndicator(
                color = ink,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
        } else {
            // Shuffle to smart shuffle, repeat to repeat one: the glyphs swap as the player's do.
            GlyphSwap(icon) { Icon(it, contentDescription = contentDescription, tint = ink, modifier = Modifier.size(20.dp)) }
        }
    }
}

/** A colour changing with a control's state: a short fade, a cut under "reduce motion". */
private fun stateFade(reduce: Boolean): androidx.compose.animation.core.AnimationSpec<Color> =
    if (reduce) snap() else tween(ImmersiveMotion.FADE_MS)

/**
 * The Play / Shuffle pair under an album's or a playlist's header: two equal-width buttons, side
 * by side, inset by the page gutter. Hide it until there is something to play.
 *
 * `ImmersivePlayShuffleButtons(onPlay = { play(tracks) }, onShuffle = { play(tracks.shuffled()) })`
 */
@Composable
fun ImmersivePlayShuffleButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ImmersiveButton(
            text = stringResource(R.string.immersive_shell_play),
            icon = Icons.Rounded.PlayArrow,
            onClick = onPlay,
            modifier = Modifier.weight(1f),
        )
        ImmersiveButton(
            text = stringResource(R.string.immersive_shell_shuffle),
            icon = Icons.Rounded.Shuffle,
            onClick = onShuffle,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * An empty or error state: a centred [message] and, with [actionLabel] and [onAction], a button
 * under it ("Try again").
 */
@Composable
fun ImmersiveMessageState(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter + 6.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = message,
            style = Immersive.Body.copy(color = LocalPageInk.current?.secondary ?: Immersive.TextSecondary),
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            ImmersiveButton(text = actionLabel, onClick = onAction, filled = true)
        }
    }
}
