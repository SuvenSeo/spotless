/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/components/LiquidGlass.kt at edc1e6f, itself adapted
 * from EchoMusicApp/Echo-Music's GlassEffectConfig / Modifier.liquidGlass (GPL-3.0).
 * Modified for Myspoti, 2026-10: the switch is LiquidGlassPref, the fallback is Myspoti's Haze
 * frost, the page is recorded per page (each page's list) instead of around the whole app, and
 * a glass drawn inside the page it samples falls back to a plain fill, one in another window (a
 * sheet) samples the page by screen position. 2026-10 (later): the window-blur gate is gone, the
 * blur, lens and tint follow the surface size, and a surface can react to a press.
 *
 * The rendering itself is Kyant0/backdrop (Apache-2.0), vendored in ./backdrop.
 */
package com.music.spotui.ui.immersive.shell

import android.os.Build
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.GlassStrengthPref
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.backdrop.Backdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.rememberLayerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.drawBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.effects.AppleGlass
import com.music.spotui.ui.immersive.shell.backdrop.effects.GLASS_BLUR_SIGMA_DP
import com.music.spotui.ui.immersive.shell.backdrop.effects.blur
import com.music.spotui.ui.immersive.shell.backdrop.effects.glassMix
import com.music.spotui.ui.immersive.shell.backdrop.effects.colorControls
import com.music.spotui.ui.immersive.shell.backdrop.highlight.Highlight
import com.music.spotui.ui.immersive.shell.backdrop.highlight.HighlightStyle
import com.music.spotui.ui.immersive.shell.backdrop.effects.liquidLens
import com.music.spotui.ui.immersive.shell.backdrop.effects.scrollEdge
import com.music.spotui.ui.immersive.shell.backdrop.shadow.Shadow
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.LocalInsidePlayerOverlay

/** Whether Liquid Glass can run here, before the user's own switch is taken into account. */
enum class LiquidGlassAvailability {
    /** Android 12+ and nothing holding the phone back: the switch decides. */
    AVAILABLE,

    /** Battery saver, heat, little memory or high contrast text: a lighter material until it passes. */
    REDUCED,

    /** Before Android 12 there is no RenderEffect to blur the page live: solid, and the switch is greyed. */
    UNSUPPORTED,
}

/** Which glass the Immersive surfaces actually draw. */
enum class GlassPath {
    /** Android 13+: live blur of the page behind, lens refraction, chromatic aberration (AGSL). */
    LENS,

    /** Android 12/12L: live RenderEffect blur of the page behind, no lens (no RuntimeShader). */
    LIVE_BLUR,

    /** Plain blur and tint of the same recording: the switch off, or the phone saving its strength. */
    FROST,

    /** The opaque raised material: chosen, below Android 12, or [glassCeiling] asks for it. */
    SOLID,
}

/**
 * See [LiquidGlassAvailability]. The system's "window blurs" switch is deliberately not read: it
 * only governs blur-behind of whole windows (a dialog's backdrop). The RenderEffect and
 * RuntimeShader blur of a recorded layer does not depend on it, and Samsung/Xiaomi/Battery saver
 * turn it off on phones that render the effect perfectly well.
 */
fun liquidGlassAvailability(): LiquidGlassAvailability = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> LiquidGlassAvailability.UNSUPPORTED
    GlassDevice.ceiling != GlassTier.GLASS -> LiquidGlassAvailability.REDUCED
    else -> LiquidGlassAvailability.AVAILABLE
}

/** The path [tier] takes on this Android version; [rememberLiquidGlassActive] logs it. */
internal fun glassPathOf(tier: GlassTier, sdk: Int = Build.VERSION.SDK_INT): GlassPath = when (tier) {
    GlassTier.SOLID -> GlassPath.SOLID
    GlassTier.FROSTED -> GlassPath.FROST
    GlassTier.GLASS -> if (sdk >= Build.VERSION_CODES.TIRAMISU) GlassPath.LENS else GlassPath.LIVE_BLUR
}

/**
 * True when the Immersive surfaces should be Liquid Glass: it is the material chosen and the phone
 * can afford it now (see [glassTierOf]). Solid rules it out: nothing is refracted or blurred then,
 * so the page is not recorded either.
 */
@Composable
fun rememberLiquidGlassActive(): Boolean {
    ObserveGlassLoad()
    ObserveGlassLight()
    val load = GlassDevice.load
    val path = glassPathOf(GlassDevice.tier)
    // One line per change, so a diagnostic report says which glass runs and why.
    LaunchedEffect(path, load) {
        app.myspoti.host.android.Logbook.log("glass: $path (Android ${Build.VERSION.SDK_INT}, chosen ${TransparencyPref.current}, $load)")
    }
    return path == GlassPath.LENS || path == GlassPath.LIVE_BLUR
}

/** True when every glass surface is the opaque material now; the host then records nothing. */
fun glassIsSolid(): Boolean = GlassDevice.solid

/**
 * The recorded page the Liquid Glass surfaces refract. Provided by the host (App.kt) only while
 * [rememberLiquidGlassActive] is true; null means the bars fall back to the frost (which samples
 * the same recording through [LocalImmersiveFrostPage] on Android 12+, the solid plate below). Pages feed
 * it through [immersiveHazeSource], which records the page here as well when it is provided.
 */
val LocalImmersiveBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/** A page recording kept for the lifetime of the calling composition. */
@Composable
fun rememberImmersiveBackdrop(): LayerBackdrop = rememberLayerBackdrop()

/**
 * The glass around this content samples a backdrop that does not move (Home's wash: one fixed
 * gradient behind the whole feed), so a surface that scrolls over it keeps its recorded layer
 * until it has moved a blur's width — instead of re-running its colour matrix, blur and lens on
 * every frame of the scroll. The difference it can show is a sampling shift smaller than the
 * blur's own smoothing, over a gradient whose slope is a fraction of a level per pixel.
 */
val LocalGlassStaticSource = compositionLocalOf { false }

/** How far a surface over a changing page may move before its layer is recorded again: under half its blur. */
private val RecordShift = 6.dp

/**
 * The same for a [LocalGlassStaticSource] surface (Home's cards over their fixed wash): the wash
 * barely changes over this distance, so a scroll re-records a card far less often.
 */
private val StaticSourceShift = 24.dp

/**
 * Where a glass surface composed under it also records the glass it draws (without rim or
 * shadow), so the tab bar's selection lens can refract the bar rather than the page behind it.
 */
internal val LocalGlassExport = compositionLocalOf<LayerBackdrop?> { null }

/**
 * Resolution the floating chrome and round buttons record and process their backdrop at: a half,
 * so the bend at the edge stays crisp. The lens reads the page three times a pixel, not eight.
 */
internal const val GLASS_RESOLUTION_SCALE = 0.5f

/**
 * Cards, sheets and the frost: a third, as BitChord. They are large and many, and their heavier
 * blur hides the coarser upscale.
 */
private const val PANEL_RESOLUTION_SCALE = 0.33f

/** Surfaces up to this size (dp, smaller side) are "thin" glass: bars, pills, buttons. */
private const val THIN_DP = 56f

/** From this size on a surface is "large" glass: a sheet or a card, whose text must stay readable. */
private const val LARGE_DP = 200f

/**
 * The glass's own body over the refracted page: the theme's surface colour, dark so white text holds
 * on any artwork; pale in light, so near-black text holds instead.
 */
internal val GlassTint: Color get() = Immersive.GlassGround.copy(alpha = if (Immersive.light) 0.55f else 0.42f)

/** A clear glass plate for a control row on artwork; the readable floor applies to it like any other. */
internal val GlassClearTint: Color get() = GlassTint.copy(alpha = if (Immersive.light) 0.28f else 0.22f)

/** Alpha of the body on large glass: more opaque, there is text on it. */
private const val LARGE_TINT_ALPHA = 0.48f

/** Apple's floating glass casts a faint, close shadow. */
private val AppleShadow: Shadow get() =
    Shadow(radius = 12.dp, color = Color.Black.copy(alpha = if (Immersive.light) 0.035f else 0.18f))

/** How much of its ground a sheet or dialog lays over Apple's material, and of the sharp page it keeps. */
private const val THICK_VEIL = 0.45f
private const val THICK_DETAIL = 0.08f

private val GlassShadow: Shadow get() =
    Shadow(radius = 24.dp, color = Color.Black.copy(alpha = if (Immersive.light) 0.14f else 0.20f))

/**
 * The specular rim: two arcs of light on the edges facing towards and away from [GlassLight], which
 * follow the phone as it tilts. Read while drawing, so a tilt redraws without recomposing.
 */
@Composable
internal fun rememberGlassRim(light: Boolean): () -> Highlight? = remember(light) {
    {
        val to = GlassLight.toLight
        Highlight(
            width = 0.8f.dp,
            alpha = if (light) 0.9f else 0.65f,
            style = HighlightStyle.Default(
                // Below Android 13 there is no shader to shape the arcs: a fainter, even ring.
                color = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Color.White else Color.White.copy(alpha = 0.35f),
                angle = Math.toDegrees(kotlin.math.atan2(to.y, to.x).toDouble()).toFloat(),
                falloff = 2.4f,
            ),
        )
    }
}

/**
 * The rim of the floating glass: a thin neutral line all round that brightens where it faces the
 * light and away from it. Controls drawn into a page keep [rememberGlassRim].
 */
@Composable
internal fun rememberMaterialRim(light: Boolean): () -> Highlight? = remember(light) {
    {
        val to = GlassLight.toLight
        Highlight(
            // On a pale page a white line is strong: thinner and quieter there.
            width = if (light) 0.7f.dp else 0.9f.dp,
            alpha = if (light) 0.72f else 0.6f,
            style = HighlightStyle.Default(
                color = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Color.White else Color.White.copy(alpha = 0.35f),
                angle = Math.toDegrees(kotlin.math.atan2(to.y, to.x).toDouble()).toFloat(),
                falloff = 3.2f,
                floor = if (light) 0.12f else 0.22f,
            ),
        )
    }
}

/**
 * The light for Apple's glass: straight down on to it while the phone is held as usual, as on iOS,
 * and still swinging with a tilt.
 */
internal fun appleLight(toLight: Offset): Offset = lightAt(lightAngle(toLight) - lightAngle(GlassLight.DEFAULT))

/**
 * Apple's material at [pale]: the ground that the Clear to Solid slider lays over it comes from the
 * theme, or from the other one's where the glass has turned. The default strength lays none.
 */
internal fun appleGlassAt(pale: Float, light: Boolean, themeGround: Color, strength: Float, unit: Float): AppleGlass {
    val turned = (pale > 0.5f) != light
    val ground = if (!turned) themeGround else if (pale > 0.5f) Color(0xFFF2F2F7) else Color(0xFF1C1C1E)
    val s = strength.coerceIn(0f, 1f)
    return AppleGlass(
        pale = pale,
        ground = ground.copy(alpha = 1f),
        veil = maxOf(0f, s - 0.5f) * 1.2f,
        clear = maxOf(0f, 0.5f - s) * 0.5f,
        unit = unit,
    )
}

/** Surfaces up to this size grow the most when pressed. */
private val PRESS_SMALL = 72.dp

/** How much the lens bulges while the glass is pressed (fraction of its refraction). */
private const val PRESS_BULGE = 0.35f

/** The curved edge of a thin bar or button, dp: a narrow rim, so the middle is left undistorted. */
internal const val CHROME_BEZEL_MAX_DP = 16f

/** How far the very edge of a thin surface reads inwards, in bezels. */
internal const val CHROME_BEND = 1.25f

/** How much richer than the page its colours come through the glass. */
internal fun glassSaturation(light: Boolean): Float = if (light) 1.2f else 1.35f

/** How far the glass diffuses the page behind it, on the Clear to Solid scale ([GlassStrengthPref]). */
internal fun diffusionAt(strength: Float): Float = mix(0.85f, 1.15f, strength.coerceIn(0f, 1f))

/**
 * The body's alpha for a surface of [minDimensionDp] on the scale: the [tint]'s own alpha, more
 * on a large surface where text sits on it, and all of it scaled by the strength setting.
 */
internal fun glassBodyAlpha(minDimensionDp: Float, tint: Color, adaptive: Boolean, strength: Float): Float {
    val depth = ((minDimensionDp - THIN_DP) / (LARGE_DP - THIN_DP)).coerceIn(0f, 1f)
    return bodyAlphaAt(if (adaptive) mix(tint.alpha, LARGE_TINT_ALPHA, depth) else tint.alpha, strength)
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * Liquid Glass over [page]: vibrancy, a live blur and (Android 13+, rounded shapes) lens
 * refraction with a little chromatic aberration, a dark [tint], a rim of light and a soft shadow.
 * The blur, the lens depth and the body's opacity follow the surface's size: a thin bar blurs
 * little and bends hard at its edge, a sheet blurs more and is more opaque. The strength
 * setting scales both the body and the diffusion, and every path keeps the same readable floor:
 * measured pixel by pixel in the lens shader, a heavier body where there is no shader. Use through
 * [immersiveGlassSurface]; this one is for surfaces that need a different tint or no lens (the top bar's strip).
 *
 * @param press 0..1, how pressed the surface is (read in the draw phase): scales it a little and
 * bulges the lens. Null for a surface that is not touched.
 */
@Composable
internal fun Modifier.immersiveLiquidGlass(
    shape: Shape,
    page: LayerBackdrop,
    tint: Color = GlassTint,
    lens: Boolean = true,
    rim: Boolean = true,
    press: (() -> Float)? = null,
    touch: (() -> Offset)? = null,
    thick: Boolean = false,
    control: Boolean = false,
): Modifier = immersiveGlassMaterial(shape, page, tint, lens, rim, press, touch, chrome = false, thick = thick, control = control)

/** The floating chrome's adaptive body and edge live inside its existing lens shader. */
@Composable
internal fun Modifier.immersiveAdaptiveChrome(
    shape: Shape,
    page: LayerBackdrop,
    tint: Color,
    interactionSource: androidx.compose.foundation.interaction.InteractionSource?,
): Modifier = immersiveGlassMaterial(
    shape, page, tint, lens = true, rim = true,
    press = rememberGlassPress(interactionSource), touch = rememberGlassTouch(interactionSource), chrome = true,
)

@Composable
private fun Modifier.immersiveGlassMaterial(
    shape: Shape,
    page: LayerBackdrop,
    tint: Color,
    lens: Boolean,
    rim: Boolean,
    press: (() -> Float)?,
    touch: (() -> Offset)?,
    chrome: Boolean,
    thick: Boolean = false,
    control: Boolean = false,
): Modifier {
    // Solid wins over a page: the raised material, opaque, no lens and no blur.
    if (GlassDevice.solid) return this.immersiveSolidPlate(tint)
    val export = LocalGlassExport.current
    val backdrop = remember(page) { PageBackdrop(page) }
    // Over a backdrop that does not move, the recording is kept for a few pixels of scroll (see
    // LocalGlassStaticSource). Read in composition, so the modifier element stays the same one.
    // A redraw window for every glass over the page, not only the ones over a fixed wash: at 0 the
    // surface re-records the whole page — colour matrix, blur and lens — on every draw, and a sheet
    // invalidates its draw on every frame of its own scrolling, so scrolling a sheet over the player
    // re-ran a full-screen AGSL chain per scroll frame. The page's own version (LayerBackdrop.moves)
    // still re-records the instant the page actually changes, which is what the window was for.
    val window = if (LocalGlassStaticSource.current) StaticSourceShift else RecordShift
    val shiftPx = with(androidx.compose.ui.platform.LocalDensity.current) { window.toPx() }
    // The lens only knows rounded rectangles (it throws on anything else).
    val bend = lens && shape is CornerBasedShape && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val adaptive = tint == GlassTint
    val strength = GlassStrengthPref.value
    val diffusion = diffusionAt(strength)
    // Stable across recompositions: a new lambda per call would rebuild the effect chain.
    val lightGlass = Immersive.light
    // The floating chrome and controls, sheets, menus and dialogs are Apple's regular glass; the chrome may stand
    // pale in the dark theme and dim in the light one. The player's own controls stay as they were.
    val apple = bend && !LocalInsidePlayerOverlay.current && (chrome || thick || control || shape == CircleShape)
    val flip = if (chrome) LocalChromeFlip.current else null
    // Large glass takes on more of its ground, so a sheet's words read as Apple's do.
    val themeGround = if (thick) tint.copy(alpha = 1f) else Immersive.GlassGround
    val scale = if (chrome || shape == CircleShape) GLASS_RESOLUTION_SCALE else PANEL_RESOLUTION_SCALE
    val optics = if (bend) remember(tint, strength, lightGlass) {
        ChromeGlassOptics.forChrome(tint, strength, lightGlass)
    } else null
    val effects = remember(bend, press, touch, diffusion, lightGlass, optics, adaptive, strength, chrome, scale, flip, themeGround, apple, thick) {
        val block: com.music.spotui.ui.immersive.shell.backdrop.BackdropEffectScope.() -> Unit = {
            val k = scale
            val minDp = size.minDimension / k / density
            // The floating chrome is thin glass however tall it stands: clear, so the page
            // shows bending through it, not frosted like a sheet.
            val depth = if (chrome) 0f else ((minDp - THIN_DP) / (LARGE_DP - THIN_DP)).coerceIn(0f, 1f)
            if (apple) {
                val pale = flip?.pale?.value ?: if (lightGlass) 1f else 0f
                glassMix(GLASS_BLUR_SIGMA_DP * density * k * diffusion * (if (thick) 1.3f else 1f), pale,
                    detail = if (thick) THICK_DETAIL else 1f)
                val pressed = press?.invoke() ?: 0f
                val at = touch?.invoke()?.takeIf { it.isSpecified }?.let { it * k }
                    ?: Offset(size.width / 2f, size.height / 2f)
                liquidLens(
                    bezel = 0f, bend = 0f, zoom = 0f,
                    optics = optics!!,
                    light = appleLight(GlassLight.toLight),
                    lightStrength = 1f,
                    touch = at,
                    press = pressed,
                    apple = appleGlassAt(pale, lightGlass, themeGround, strength, density * k)
                        .let { if (thick) it.copy(veil = maxOf(it.veil, THICK_VEIL)) else it },
                )
            } else {
                // Vibrancy: the colours behind the glass come through a little richer than they are.
                colorControls(brightness = if (lightGlass) 0.1f else 0f, saturation = glassSaturation(lightGlass))
                blur(mix(5f, 15f, depth) * density * k * diffusion)
            }
            if (bend && !apple) {
                val pressed = press?.invoke() ?: 0f
                // Apple bends the page only at the rim: gently on bars, a little wider on sheets.
                val bezel = mix((minDp * 0.28f).coerceAtMost(CHROME_BEZEL_MAX_DP), 26f, depth)
                val reach = bezel * mix(CHROME_BEND, 1.1f, depth) * (1f + PRESS_BULGE * pressed)
                if (optics != null) {
                    // A surface's body follows its size.
                    val body = optics.copy(
                        baseAlpha = glassBodyAlpha(minDp, tint, adaptive, strength),
                        // A sheet lifts a touch more, so it reads as glass over a black page too.
                        lift = if (lightGlass) optics.lift else optics.lift + 0.035f * depth,
                    )
                    val at = touch?.invoke()?.takeIf { it.isSpecified }?.let { it * k }
                        ?: Offset(size.width / 2f, size.height / 2f)
                    liquidLens(
                        bezel = bezel * density * k,
                        bend = reach * density * k,
                        zoom = 0f,
                        optics = body,
                        // A tilt re-records the glass that reads it here, so only the bars and
                        // buttons do; every surface's rim still follows the light.
                        light = if (scale == GLASS_RESOLUTION_SCALE) GlassLight.toLight else GlassLight.DEFAULT,
                        lightStrength = if (lightGlass) 0.8f else 1f,
                        touch = at,
                        press = pressed,
                    )
                }
            }
        }
        block
    }
    val floor = readableBodyAlpha(tint, strength, lightGlass)
    val surface = remember(tint, adaptive, strength, floor) {
        val block: DrawScope.() -> Unit = {
            // No shader to measure the page with: the body alone has to carry the text.
            val alpha = maxOf(glassBodyAlpha(size.minDimension / density, tint, adaptive, strength), floor)
            drawRect(color = tint.copy(alpha = alpha), size = size)
        }
        block
    }
    val layerBlock = remember(press, chrome) {
        press?.let { p ->
            val block: GraphicsLayerScope.() -> Unit = {
                // Glass flexes up under a finger: a bar by a twentieth, as Apple's, a button more, a plate less.
                val grow = when {
                    chrome && size.width > size.height * 2 -> 0.05f
                    size.minDimension <= PRESS_SMALL.toPx() -> 0.10f
                    else -> 0.025f
                }
                val s = 1f + grow * p()
                scaleX = s
                scaleY = s
            }
            block
        }
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = effects,
        // Apple's glass draws its own bead and hairline in the shader.
        highlight = if (rim && !apple) rememberMaterialRim(lightGlass) else null,
        shadow = if (rim) (if (apple && !thick) ({ AppleShadow }) else ({ GlassShadow })) else null,
        layerBlock = layerBlock,
        onDrawSurface = if (optics == null) surface else null,
        exportedBackdrop = export,
        backdropScale = scale,
        redrawAfterPx = shiftPx,
    )
}

/**
 * The top bar's scroll edge: the page scrolling under the bar, blurred and washed into the page
 * colour, fading out at the bottom with no rim and no seam. The bar's buttons are the glass.
 */
@Composable
internal fun Modifier.immersiveScrollEdge(page: LayerBackdrop): Modifier {
    val backdrop = remember(page) { PageBackdrop(page) }
    val ground = Immersive.Page
    val effects = remember(ground) {
        val block: com.music.spotui.ui.immersive.shell.backdrop.BackdropEffectScope.() -> Unit = {
            blur(10.dp.toPx() * PANEL_RESOLUTION_SCALE)
            scrollEdge(ground)
        }
        block
    }
    // Below Android 13 there is no shader to fade it: a plain wash of the page colour over the blur.
    val wash = remember(ground) {
        val block: DrawScope.() -> Unit = { drawRect(color = ground.copy(alpha = 0.82f), size = size) }
        block
    }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { androidx.compose.ui.graphics.RectangleShape },
        effects = effects,
        highlight = null,
        shadow = null,
        onDrawSurface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) null else wash,
        backdropScale = PANEL_RESOLUTION_SCALE,
    )
}

/**
 * The frost, drawn from the page recording ([LocalImmersiveFrostPage]): a
 * [blur] (dp) under [tint], nothing else. It follows a page or tab transition frame by frame like
 * the Liquid Glass does. Clip it to its shape before this.
 */
@Composable
internal fun Modifier.immersivePageFrost(page: LayerBackdrop, tint: Color, blur: Float): Modifier {
    val backdrop = remember(page) { PageBackdrop(page) }
    val effects = remember(blur) {
        val block: com.music.spotui.ui.immersive.shell.backdrop.BackdropEffectScope.() -> Unit = {
            blur(blur * density * PANEL_RESOLUTION_SCALE)
        }
        block
    }
    val surface = remember(tint) {
        val block: DrawScope.() -> Unit = { drawRect(color = tint, size = size) }
        block
    }
    // A redraw window for every glass over the page, not only the ones over a fixed wash: at 0 the
    // surface re-records the whole page — colour matrix, blur and lens — on every draw, and a sheet
    // invalidates its draw on every frame of its own scrolling, so scrolling a sheet over the player
    // re-ran a full-screen AGSL chain per scroll frame. The page's own version (LayerBackdrop.moves)
    // still re-records the instant the page actually changes, which is what the window was for.
    val shiftPx = with(androidx.compose.ui.platform.LocalDensity.current) { RecordShift.toPx() }
    return drawBackdrop(
        backdrop = backdrop,
        shape = { androidx.compose.ui.graphics.RectangleShape },
        effects = effects,
        highlight = null,
        shadow = null,
        onDrawSurface = surface,
        backdropScale = PANEL_RESOLUTION_SCALE,
        redrawAfterPx = shiftPx,
    )
}

/**
 * The 0..1 press of a glass surface for [source], on the Immersive press spring (a touch of
 * overshoot on release). Constant 0 under "reduce motion". Read it in the draw phase.
 */
@Composable
internal fun rememberGlassPress(source: androidx.compose.foundation.interaction.InteractionSource?): (() -> Float)? {
    if (source == null || rememberReduceMotion()) return null
    val pressed by source.collectIsPressedAsState()
    val progress = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) ImmersiveMotion.pressSpring<Float>() else ImmersiveMotion.releaseSpring<Float>(),
        label = "glassPress",
    )
    return remember(progress) { { progress.value } }
}

/** Where the finger last came down on [source], in the surface's px: where a pressed glass lights up. */
@Composable
internal fun rememberGlassTouch(source: androidx.compose.foundation.interaction.InteractionSource?): (() -> Offset)? {
    if (source == null) return null
    val at = remember(source) { androidx.compose.runtime.mutableStateOf(Offset.Unspecified) }
    androidx.compose.runtime.LaunchedEffect(source) {
        source.interactions.collect {
            if (it is androidx.compose.foundation.interaction.PressInteraction.Press) at.value = it.pressPosition
        }
    }
    return remember(at) { { at.value } }
}

/**
 * The page under the glass, laid on the page colour so the blur never runs into transparency
 * (where it does, the sharp page shows through the glass). Draws nothing but [Immersive.GlassFill]
 * when it cannot sample the page: the glass is inside the recorded page itself (it would draw the
 * page into itself). A glass in another window (a sheet) samples the page by screen position.
 */
internal class PageBackdrop(private val page: LayerBackdrop) : Backdrop {
    override val isCoordinatesDependent: Boolean = true

    /** The source's version ([LayerBackdrop.moves]): a glass that kept its recording re-records when it changes. */
    internal fun version(): Int = page.moves

    /** A page under this glass is mid fade, so each frame of it must be recorded. */
    internal fun fading(): Boolean = page.fading()

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        val source = page.layerCoordinates
        page.moves // read: a page sliding or arriving redraws this glass on every frame
        val connected = coordinates != null && source != null && source.isAttached && coordinates.isAttached
        val surfaceRoot = if (connected) page.surfaceRoot(coordinates) else null
        val attached = surfaceRoot != null
        val sameWindow = attached && source!!.findRoot() === surfaceRoot
        // Another window (the sheet's dialog): each recorded layer is drawn at the surface's
        // position on the screen, which is what both windows share.
        val usable = attached && (sameWindow || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        report(usable, source, coordinates, connected && !attached, sameWindow, page)
        drawRect(if (usable) Immersive.Page else Immersive.GlassFill, topLeft = FAR_TOP_LEFT, size = FAR_SIZE)
        if (!usable) return
        if (sameWindow) {
            with(page) { drawBackdrop(density, coordinates, layerBlock) }
        } else {
            val surface = coordinates!!.positionOnScreen()
            with(page) { drawSources { src -> surface - src.positionOnScreen() } }
        }
    }

    /**
     * One Logbook line per change of state (at most a handful per run): whether the shared page
     * recording is attached and non-empty, which a diagnostic report then proves or disproves.
     */
    private fun report(
        usable: Boolean,
        source: LayoutCoordinates?,
        coordinates: LayoutCoordinates?,
        insidePage: Boolean,
        sameWindow: Boolean,
        page: LayerBackdrop,
    ) {
        if (reports >= 14) return
        val recorded = page.recordedSize()
        val line = buildString {
            append("glass: ")
            append(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "LENS" else "LIVE_BLUR")
            if (recorded.width > 0 && recorded.height > 0) append(" backdrop recorded ${recorded.width}x${recorded.height}")
            else append(" backdrop empty (0x0)")
            append(if (usable) ", sampled" else ", NOT sampled")
            if (coordinates != null && coordinates.isAttached) append(" for a ${coordinates.size.width}x${coordinates.size.height} surface")
            if (!usable) {
                append(" [page coordinates ").append(if (source == null) "null" else if (source.isAttached) "attached" else "detached")
                append(", surface ").append(if (coordinates == null) "null" else if (coordinates.isAttached) "attached" else "detached")
                append(", same window ").append(sameWindow)
                append(", surface inside page ").append(insidePage)
                append("]")
            }
        }
        if (line == lastReport) return
        lastReport = line
        reports++
        app.myspoti.host.android.Logbook.log(line)
    }

    private companion object {
        @Volatile var lastReport: String? = null
        @Volatile var reports = 0

        // Past every edge, whatever the scale and padding of the recording.
        val FAR_TOP_LEFT = Offset(-20_000f, -20_000f)
        val FAR_SIZE = Size(40_000f, 40_000f)
    }
}

private fun LayoutCoordinates.findRoot(): LayoutCoordinates {
    var c = this
    while (true) c = c.parentCoordinates ?: return c
}
