package com.music.spotui.ui.immersive

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The Immersive look's tokens, shared by every Immersive screen so they read as one app:
 * a black page (or a near-white one in the light appearance: ThemeModePref), Inter by default,
 * large bold titles, rounded covers, and one glass material (see shell/ImmersiveGlass) for its
 * bars, sheets and plates.
 *
 * The appearance comes from ThemeModePref: DARK (the default) resolves every token to the value
 * the look has always had, byte for byte; LIGHT resolves them to the light palette below; SYSTEM
 * follows the phone. The tokens are Compose state, so flipping the setting redraws at once.
 */
object Immersive {
    // Colours.
    /** The light palette is in use: LIGHT, or SYSTEM on a phone in light mode. */
    val light: Boolean get() = com.music.spotui.data.preferences.ThemeModePref.light

    /** Black (or an extension's look background, unless the AMOLED setting is on); near-white in light. */
    val Page: Color get() = if (light)
        com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.BACKGROUND, light = true) ?: Color(0xFFF7F7FA)
        else if (app.myspoti.power.EnergySettings.oledBlack) Color.Black
        else com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.BACKGROUND) ?: Color.Black
    /**
     * A card, a row, a chip, a sheet: the plate that sits on the page. With the AMOLED setting on,
     * it is the page's own black — the look is then black, hairlines and glass edges only, which is
     * what an OLED panel needs to keep those pixels off. White in light.
     */
    val Raised: Color get() = if (light)
        com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.SURFACE, light = true) ?: Color.White
        else com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.SURFACE)
            // AMOLED: the page is pure black and a surface is the darkest grey that still reads as a
            // surface. Black on black was invisible — a row, a chip or a button with no plate at all.
            ?: if (app.myspoti.power.EnergySettings.oledBlack) Color(0xFF0E0E10) else Color(0xFF1C1C1E)
    val Separator: Color get() = if (light) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.10f)
    val Text: Color get() = if (light) Color(0xFF0B0B0C) else Color.White
    val TextSecondary: Color get() = if (light) Color(0xFF0B0B0C).copy(alpha = 0.60f) else Color.White.copy(alpha = 0.60f)
    // Real captions (counts, footnotes) are drawn in this: on the page it is 5.3:1 and on
    // Raised 5.2:1, above the 4.5:1 body text needs, and still quieter than TextSecondary (7.4:1).
    // At 0.38 it measured 3.4:1 on black. In light 0.55 of near-black measured 4.30:1 on the page
    // (a Settings footer), so light takes 0.58: 4.7:1 on the page, 4.9:1 on white.
    val TextTertiary: Color get() = if (light) Color(0xFF0B0B0C).copy(alpha = 0.58f) else Color.White.copy(alpha = 0.50f)
    /** The look's own accent while none is chosen in Settings. */
    val DefaultAccent = Color(0xFFFF4F7B)
    /**
     * The look's own pink until an Immersive accent colour is chosen in Settings, then that colour
     * (links, the selected tab, toggles). On the light page a colour too pale to be seen as a glyph
     * (a chosen green measures 1.7:1 on white) is taken deeper until it clears 3.1:1, which black
     * words on it still read on; the pink clears it as it is.
     */
    val Accent: Color get() {
        val chosen = com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.ACCENT, light = light)
            ?: com.music.spotui.data.api.SupportReminder.run { if (immersiveAccentChosen) immersiveAccent.color else DefaultAccent }
        return if (light) deepen(chosen, Raised, 3.1f) else chosen
    }
    /**
     * What sits on the accent: black, not white. White on the accent measures 3.15:1 on the default
     * pink and 1.7:1 on the green a user can pick, under the 4.5:1 body text needs; black on those
     * same accents is 6.16–10.94:1, which is why the explicit badge and the play pill already use it.
     */
    //
    // An extension's look can set a dark accent, where black would be unreadable: then whichever of
    // black or white reads better on it.
    val OnAccent: Color get() {
        val l = Accent.luminance()
        val onBlack = (l + 0.05f) / 0.05f
        val onWhite = 1.05f / (l + 0.05f)
        return if (onBlack >= 4.5f || onBlack >= onWhite) Color.Black else Color.White
    }
    /**
     * A label on an accent fill (the selected segment, a chosen filter, an install button): white in
     * dark on an accent as deep as the look's own pink; on a paler one (a chosen green, where white is
     * 1.7:1) and in light, [OnAccent].
     */
    val OnAccentLabel: Color get() = if (!light && 1.05f / (Accent.luminance() + 0.05f) >= 3f) Color.White else OnAccent
    /**
     * The accent as ink on the page (a link, a playing title, the Play and Shuffle words). The accent
     * is a fill colour: on the light page the pink measures 3.15:1 and a chosen green 1.7:1, under
     * the 4.5:1 body text needs, so in light it is the same hue taken deeper until it clears 5:1 on
     * [Raised] — headroom that keeps it at 4.7:1 and up over the page and the glass plates too.
     * Dark is the accent exactly, as it always was.
     */
    val AccentInk: Color get() = inkOf(Accent)
    /** [color] as ink on the page: the colour in dark; in light, taken deeper until it clears 5:1 on [Raised]. */
    fun inkOf(color: Color): Color = if (light) deepen(color, Raised, 5f) else color
    /** [color] as ink on an opaque [background] that is darker than [Raised] (a tinted plate): as [inkOf], measured there. */
    fun inkOn(color: Color, background: Color): Color = if (light) deepen(color, background, 5f) else color
    /** [color] as ink on pale glass standing over a dark theme (the chrome over a bright page). */
    fun inkOnPale(color: Color): Color = deepen(color, Color(0xFFF2F2F7), 4.5f)
    /**
     * What the glass is tinted with, opaque: a theme's own surface colour (kept dark or pale enough
     * for the words on it), so its bars and sheets belong to it; without a theme the look's near-black,
     * plain black under the AMOLED setting, white in light.
     */
    val GlassGround: Color get() = com.music.spotui.extensions.ExtensionLook.color(app.myspoti.extensions.UiStyle.SURFACE, light = light)
        ?.let { com.music.spotui.ui.immersive.shell.glassGroundOf(it, light) }
        ?: when {
            light -> Color.White
            app.myspoti.power.EnergySettings.oledBlack -> Color.Black
            else -> Color(0xFF1C1C22)
        }
    /** The flat glass body with nothing to sample: [GlassGround], a shade raised, nearly opaque. */
    val GlassFill: Color get() = androidx.compose.ui.graphics.lerp(GlassGround, if (light) Color.Black else Color.White, if (light) 0.03f else 0.07f)
        .copy(alpha = 0.92f)
    val GlassEdge: Color get() = if (light) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.12f)
    /** The red of a destructive swipe, menu entry or confirmation (Leave, Remove, an error). */
    val Destructive: Color get() = if (light) Color(0xFFD70015) else Color(0xFFFF453A)
    /**
     * A veil over artwork (the player's wash, a sleeve's foot, a cover's scrim): black in dark,
     * white in light. Use with the same alpha the dark look used.
     */
    val Scrim: Color get() = if (light) Color.White else Color.Black
    /**
     * Words and glyphs drawn over artwork or a scrim rather than on the page (the player's credits
     * and controls, a cover's title): white in dark, near-black in light.
     */
    val OnArtwork: Color get() = if (light) Color(0xFF0B0B0C) else Color.White
    /**
     * Words on the player's pale tint (the "E" badge, a lit control): black in dark, where the
     * tint is pale; white in light, where [com.music.spotui.ui.immersive.player.playerTintOf]
     * gives a deep one.
     */
    val OnPlayerTint: Color get() = if (light) Color.White else Color.Black
    /** A fill for a pressed/selected thing on the page or on glass: white at 12% in dark, black at 10% in light. */
    val PressedFill: Color get() = if (light) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.12f)
    /** A field inside a card (the rename dialog): white at 8% in dark, black at 5% in light. */
    val FieldFill: Color get() = if (light) Color.Black.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.08f)
    /** An off switch's track: dark grey in dark, the light grey iOS uses in light. */
    val SwitchTrack: Color get() = if (light) Color(0xFFE3E3E6) else Color(0xFF3A3A3F)
    /** An off, disabled switch's track. */
    val SwitchTrackOff: Color get() = if (light) Color(0xFFEFEFF1) else Color(0xFF2A2A2E)
    /** A hairline drawn on artwork or on a cover: white at 12% in dark, black at 12% in light. */
    val ArtworkEdge: Color get() = if (light) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.12f)

    // Shapes.
    val CoverSmall: Shape = RoundedCornerShape(6.dp)
    val CoverMedium: Shape = RoundedCornerShape(10.dp)
    val CoverLarge: Shape = RoundedCornerShape(14.dp)
    val Card: Shape = RoundedCornerShape(14.dp)
    val Button: Shape = RoundedCornerShape(14.dp)

    /*
     * Type: Apple's Dynamic Type ramp at the Large (default) size, in the app font (Inter by
     * default, or the phone's system font when chosen in the settings: AppFontPref). The style
     * names are the app's own and stay, so no call site moved; each is the ramp step the app had
     * been drawing itself as, at the app's weight:
     *
     *   LargeTitle 34/41  (was 32/38)      Apple's Large Title
     *   Title      22/28  (unchanged)      Title 2
     *   Headline   20/25  (unchanged)      Title 3, the app's semibold
     *   Body       16/21  (unchanged)      Callout
     *   Subhead    15/20  (was 14/19)      Subhead
     *   Caption    12/16  (unchanged)      Caption 1
     *   Lyric      30/36  (unchanged)      the app's own display size, not a ramp step
     *
     * The numbers live in [AppleTypeRamp] so they can be read and checked on their own; the
     * sizes and leading are sp, so the phone's font size scales all of them (Dynamic Type).
     */
    private class Type(
        val sans: androidx.compose.ui.text.font.FontFamily,
        val display: androidx.compose.ui.text.font.FontFamily,
        val light: Boolean,
    ) {
        private val base = TextStyle(fontFamily = sans, color = Text)
        private val shown = TextStyle(fontFamily = display, color = Text)
        private fun TextStyle.step(step: AppleTypeRamp.Step): TextStyle = copy(
            fontSize = step.size.sp,
            lineHeight = step.leading.sp,
            fontWeight = step.weight,
            letterSpacing = step.tracking.sp,
        )
        val largeTitle = shown.step(AppleTypeRamp.LARGE_TITLE)
        val title = shown.step(AppleTypeRamp.TITLE)
        val headline = shown.step(AppleTypeRamp.HEADLINE)
        val body = base.step(AppleTypeRamp.BODY)
        val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
        val subhead = base.step(AppleTypeRamp.SUBHEAD).copy(color = TextSecondary)
        val caption = base.step(AppleTypeRamp.CAPTION).copy(color = TextSecondary)
        val lyric = shown.step(AppleTypeRamp.LYRIC)
    }
    // The styles of the font in use, made again only when the font changes. Reading the font reads
    // its setting: a screen drawn with these styles redraws when it changes.
    @Volatile private var type: Type? = null
    private fun type(): Type {
        val families = com.music.spotui.ui.theme.families(
            com.music.spotui.data.preferences.AppFontPref.current(com.music.spotui.data.preferences.Look.IMMERSIVE),
        )
        // The styles carry the ink colour, so the appearance is part of what they are made for:
        // flipping Dark/Light makes them again, or every title would keep the old page's white.
        val isLight = light
        return type?.takeIf { it.sans === families.text && it.display === families.display && it.light == isLight }
            ?: Type(families.text, families.display, isLight).also { type = it }
    }
    val LargeTitle: TextStyle get() = type().largeTitle
    val Title: TextStyle get() = type().title
    val Headline: TextStyle get() = type().headline
    val Body: TextStyle get() = type().body
    val BodyStrong: TextStyle get() = type().bodyStrong
    val Subhead: TextStyle get() = type().subhead
    val Caption: TextStyle get() = type().caption
    val Lyric: TextStyle get() = type().lyric

    // Spacing.
    val Gutter = 20.dp
    val RowHeight = 60.dp
    /** Room the floating tab bar and mini player take at the bottom of every page. */
    val BottomChrome = 170.dp
}

/** [color] taken towards black, hue and saturation kept, until it reaches [target] on [background]. */
private fun deepen(color: Color, background: Color, target: Float): Color {
    fun ratio(c: Color): Float {
        val a = c.luminance()
        val b = background.luminance()
        return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    }
    if (ratio(color) >= target) return color
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(color.toArgb(), hsl)
    var lightness = hsl[2]
    while (lightness > 0f) {
        lightness = (lightness - 0.02f).coerceAtLeast(0f)
        val darker = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1], lightness)))
        if (ratio(darker) >= target) return darker
    }
    return Color.Black
}

/**
 * Apple's Dynamic Type ramp at the Large (default) content size (HIG > Typography), as data:
 * size and leading in points, tracking from Apple's SF Pro tracking table (points), and the
 * weight the app draws that step in. [Immersive]'s text styles are built from these, so the ramp
 * is written once; `AppleTypeRampTest` holds it to Apple's published table.
 *
 * Tracking is a U across the ramp, not a line: +0.40 at 34, -0.26 at 22, tightest at -0.45 around
 * 17-20, 0 at 12. Sizes are points and become sp, so the phone's font size scales them (Dynamic
 * Type); nothing here is a fixed height.
 */
internal object AppleTypeRamp {
    /** One step of the ramp: size and leading (points), tracking (points) and the app's weight. */
    class Step(val size: Float, val leading: Float, val tracking: Float, val weight: FontWeight)

    /** Large Title 34/41 (+0.40), drawn bold as the app's page titles always were. */
    val LARGE_TITLE = Step(34f, 41f, 0.40f, FontWeight.Bold)

    /** Title 2 22/28 (-0.26): the app's section headings. */
    val TITLE = Step(22f, 28f, -0.26f, FontWeight.Bold)

    /** Title 3 20/25 (-0.45): the app's headline, in semibold rather than the ramp's regular. */
    val HEADLINE = Step(20f, 25f, -0.45f, FontWeight.SemiBold)

    /** Callout 16/21 (-0.31): the app's body text. */
    val BODY = Step(16f, 21f, -0.31f, FontWeight.Normal)

    /** Subhead 15/20 (-0.23): the second line of a row, a caption's neighbour. */
    val SUBHEAD = Step(15f, 20f, -0.23f, FontWeight.Normal)

    /** Caption 1 12/16 (0): counts, footnotes. */
    val CAPTION = Step(12f, 16f, 0f, FontWeight.Normal)

    /** The lyrics' display line: the app's own 30/36, tracked as SF Pro is at 30 (+0.40). */
    val LYRIC = Step(30f, 36f, 0.40f, FontWeight.Bold)
}
