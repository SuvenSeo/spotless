package com.music.spotui.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.myspoti.engine.R
import com.music.spotui.data.preferences.AppFont

/*
 * The app's typefaces: one entry per choice in Settings > Display > App font, all under the SIL
 * Open Font License 1.1 (base/licenses/). Each is a single variable font file whose "wght" axis
 * gives every weight in [weights]; the files are the weights and glyphs the app draws, not the
 * whole upstream cut. Inter also has an optical-size axis, so it is cut twice, as its designer
 * intends: [AppFamilies.text] at opsz 14, [AppFamilies.display] at opsz 32 for titles. Cal Sans similarly uses separate optical sizes for text and display.
 * The others use one cut for both.
 *
 * Each family is built on first use, so a font nobody picks is never parsed.
 */

/** A font's two families: [text] for body copy, [display] for titles. */
internal class AppFamilies(val text: FontFamily, val display: FontFamily)

/** Every weight the type scales ask for. A font whose axis stops earlier gets its lightest or heaviest cut. */
private val weights = listOf(400, 500, 600, 700, 800, 900)

/**
 * Inter's weights, mapped onto SF Pro's stroke widths, measured rather than guessed: Inter 390
 * draws the same stem as SF Regular (87 units), 570 as SF Semibold (123.5 against 124.5), 685 as
 * SF Bold (146.5 against 146). The steps between are interpolated. Only Inter is remapped — the
 * other choices are their own typefaces and keep the weight they are asked for.
 */
private val interWeight = mapOf(400 to 390, 500 to 480, 600 to 570, 700 to 685, 800 to 780, 900 to 900)

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int, opticalSize: Float? = null, axisWeight: Int = weight): Font = Font(
    res,
    weight = FontWeight(weight),
    variationSettings = if (opticalSize == null) {
        FontVariation.Settings(FontVariation.weight(axisWeight))
    } else {
        FontVariation.Settings(FontVariation.weight(axisWeight), FontVariation.Setting("opsz", opticalSize))
    },
)

private fun family(res: Int, opticalSize: Float? = null, axisWeights: Map<Int, Int>? = null) = FontFamily(
    weights.map { variable(res, it, opticalSize, axisWeights?.get(it) ?: it) },
)

/** Manrope, the app's own: Latin, Cyrillic and Greek, weights 200-800 (900 asks for 800). */
private val manrope by lazy { AppFamilies(family(R.font.app_sans), family(R.font.app_sans)) }

/** Inter, the Immersive look's own (the closest open face to SF Pro: 0.887 glyph overlap): Latin only. */
private val inter by lazy {
    AppFamilies(family(R.font.inter, 14f, interWeight), family(R.font.inter, 32f, interWeight))
}

/** Official Cal Sans v2: use the Text UI optical size for labels and a display size for titles. */
private val calSans by lazy {
    val axisWeights = mapOf(800 to 700, 900 to 700)
    AppFamilies(family(R.font.cal_sans, 10f, axisWeights), family(R.font.cal_sans, 32f, axisWeights))
}

/** Google Sans Flex: Latin only, weights 400-800. */
private val googleSansFlex by lazy { AppFamilies(family(R.font.google_sans_flex), family(R.font.google_sans_flex)) }

/** Plus Jakarta Sans for the Spotless preset and the branded Home and welcome screens. */
internal val SpotlessBodyFont by lazy {
    family(R.font.plus_jakarta_sans, axisWeights = mapOf(900 to 800))
}

/** The named preset pairs the existing display and body families without reloading either font. */
private val spotless by lazy { AppFamilies(SpotlessBodyFont, calSans.display) }

/** The phone's own font: nothing bundled for it. */
private val system = AppFamilies(FontFamily.Default, FontFamily.Default)

internal fun families(font: AppFont): AppFamilies = when (font) {
    AppFont.MANROPE -> manrope
    AppFont.INTER -> inter
    AppFont.CAL_SANS -> calSans
    AppFont.GOOGLE_SANS_FLEX -> googleSansFlex
    AppFont.SYSTEM -> system
    AppFont.SPOTLESS -> spotless
}

/** The name of [font] in the picker. */
internal val AppFont.nameRes: Int get() = when (this) {
    AppFont.MANROPE -> R.string.settings_font_manrope
    AppFont.INTER -> R.string.settings_font_inter
    AppFont.CAL_SANS -> R.string.settings_font_cal_sans
    AppFont.GOOGLE_SANS_FLEX -> R.string.settings_font_google_sans_flex
    AppFont.SYSTEM -> R.string.settings_system_font_title
    AppFont.SPOTLESS -> R.string.settings_font_spotless
}

/** The mixed preset shows both families in its sample; existing samples stay as before. */
internal val AppFont.previewTitleFamily: FontFamily
    get() = families(this).let { if (this == AppFont.SPOTLESS) it.display else it.text }

internal val AppFont.sampleRes: Int
    get() = if (this == AppFont.SPOTLESS) R.string.settings_font_spotless_sample else R.string.settings_font_sample
