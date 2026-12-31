/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.myspoti.engine.R
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.immersive.screens.SpotlessHomeGreen
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.theme.SpotlessBodyFont
import com.music.spotui.ui.theme.families
import com.music.spotui.ui.tv.Tv
import kotlin.math.roundToInt

private val WelcomeInk = Color(0xFFFAF7F3)
private val WelcomeBase = Color(0xFF120C0D)
private val WelcomeSecondaryInk = Color(0xFFE5D3CC)
private val WelcomeTypeface get() = families(AppFont.CAL_SANS)

@Composable
fun WelcomeScreen(visible: Boolean = true, onLogin: () -> Unit) {
    val context = LocalContext.current
    if (remember(context) { Tv.isTv(context) }) {
        WelcomeScreenTv(onLogin)
        return
    }
    val reduced = rememberReduceMotion()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var aboutOpen by rememberSaveable { mutableStateOf(false) }

    WelcomePhoneContent(
        animate = welcomeMotionActive(visible, reduced, aboutOpen, lifecycleState.isAtLeast(Lifecycle.State.RESUMED)),
        reduced = reduced,
        onLogin = onLogin,
        onAbout = { aboutOpen = true },
        // Pause the existing frame behind About/login; changing the reveal flag here
        // used to snap the controls bright and then dim them again on early dismissal.
        fluid = rememberFluidMotion(),
    )
    if (aboutOpen) {
        AlertDialog(
            onDismissRequest = { aboutOpen = false },
            containerColor = Color(0xFF2D1D1D),
            title = {
                Text(stringResource(R.string.welcome_intro_about), color = WelcomeInk,
                    fontFamily = WelcomeTypeface.display, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.welcome_intro_about_body), color = WelcomeSecondaryInk,
                        fontFamily = SpotlessBodyFont)
                    Text(stringResource(R.string.welcome_intro_credits), color = WelcomeInk,
                        fontFamily = SpotlessBodyFont, fontWeight = FontWeight.SemiBold)
                    ArtworkCredits()
                }
            },
            confirmButton = {
                TextButton(onClick = { aboutOpen = false }) {
                    Text(stringResource(R.string.done), color = WelcomeInk, fontFamily = SpotlessBodyFont)
                }
            },
        )
    }
}

/**
 * The phone entry controls, with independent actions. The platform dialog lives in
 * the host, so its real window is tested on signed Android rather than in a JVM shadow.
 */
@Composable
internal fun WelcomePhoneContent(
    animate: Boolean,
    reduced: Boolean,
    onLogin: () -> Unit,
    onAbout: () -> Unit,
    fluid: Boolean = false,
) {
    val elapsed = remember { mutableLongStateOf(0L) }
    // Anchor motion to showing the screen, never the variable time of IO completion.
    // The first decoded frame lands at the same phase as an already cached atlas.
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        val alreadyVisibleFor = elapsed.longValue
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { elapsed.longValue = alreadyVisibleFor + (it - start) }
        }
    }

    // Reuse the marquee's visible time: no second clock, no replay after About or sign-in.
    // Release the controls layer after the single entrance. Nothing delays or gates either tap.
    val reveal = fluid && !reduced
    val entering = reveal && remember { derivedStateOf { elapsed.longValue < WelcomeRevealNanos } }.value
    val controls = if (!entering) Modifier else Modifier.graphicsLayer {
        val progress = welcomeArrival(elapsed.longValue)
        alpha = .55f + progress * .45f
        translationY = 4.dp.toPx() * (1f - progress)
    }
    Box(Modifier.fillMaxSize().background(WelcomeBase)) {
        WelcomeArtwork(
            elapsed = elapsed,
            fluid = reveal,
            modifier = Modifier.fillMaxSize(),
        )
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp)) {
            val largeText = LocalDensity.current.fontScale > 1.25f
            val shortWide = maxHeight < 428.dp && maxWidth >= 500.dp
            val shade = remember {
                Brush.verticalGradient(0f to WelcomeBase.copy(alpha = .76f),
                    .45f to WelcomeBase.copy(alpha = .82f), 1f to WelcomeBase.copy(alpha = .88f))
            }
            if (shortWide) {
                // The sign-in action should never be pushed below the artwork in landscape.
                // Only the descriptive pane needs to scroll at the largest system text sizes.
                Row(
                    modifier = Modifier.align(Alignment.Center).then(controls).widthIn(max = 820.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp)).background(shade).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1.15f).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        WelcomeIdentity(compact = true)
                        WelcomePrivacy()
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        WelcomeGlassButton(stringResource(R.string.welcome_intro_continue), primary = true,
                            reduced = reduced, onClick = onLogin)
                        WelcomeGlassButton(stringResource(R.string.welcome_intro_about), primary = false,
                            reduced = reduced, onClick = onAbout)
                    }
                }
            } else Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.BottomCenter).then(controls)
                    .widthIn(max = 420.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .then(if (largeText) Modifier.clip(RoundedCornerShape(24.dp)).background(shade).padding(horizontal = 5.dp)
                        else Modifier)
                    .padding(top = if (largeText) 15.dp else 22.dp, bottom = if (largeText) 12.dp else 22.dp),
            ) {
                WelcomeIdentity(compact = largeText)
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    WelcomeGlassButton(stringResource(R.string.welcome_intro_continue), primary = true,
                        reduced = reduced, onClick = onLogin)
                    WelcomeGlassButton(stringResource(R.string.welcome_intro_about), primary = false,
                        reduced = reduced, onClick = onAbout)
                }
                WelcomePrivacy()
            }
        }
    }
}

@Composable
private fun WelcomeIdentity(compact: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.myspoti_brand_tile), null, Modifier.size(25.dp))
        Text(stringResource(R.string.app_name), color = WelcomeInk, fontFamily = WelcomeTypeface.display,
            fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
    Text(
        stringResource(R.string.welcome_intro_headline),
        color = WelcomeInk,
        fontFamily = WelcomeTypeface.display,
        fontSize = if (compact) 33.sp else 42.sp,
        lineHeight = if (compact) 35.sp else 42.sp,
        letterSpacing = (-1.6).sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = if (compact) 9.dp else 14.dp),
    )
    Text(
        stringResource(R.string.welcome_intro_description),
        color = WelcomeSecondaryInk,
        fontFamily = SpotlessBodyFont,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 284.dp).padding(top = if (compact) 8.dp else 11.dp, bottom = if (compact) 12.dp else 21.dp),
    )
}

/** Who the app is not, and whose page the password goes to. */
@Composable
private fun WelcomePrivacy() {
    Column(Modifier.padding(top = 13.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        WelcomeNote(stringResource(R.string.entry_welcome_independent))
        WelcomeNote(stringResource(R.string.welcome_privacy))
    }
}

@Composable
private fun WelcomeNote(text: String) {
    Text(text, color = WelcomeSecondaryInk, fontFamily = SpotlessBodyFont, fontSize = 12.sp, lineHeight = 16.sp,
        textAlign = TextAlign.Center)
}

@Composable
private fun ArtworkCredits() {
    val caption = stringResource(R.string.welcome_intro_artwork_changes)
    val links = remember(caption) {
        buildAnnotatedString {
            val style = TextLinkStyles(style = SpanStyle(color = WelcomeInk, textDecoration = TextDecoration.Underline))
            withLink(LinkAnnotation.Url("https://archive.org/details/kenny-mehler-from-the-vault-live-vol.-1-cl", style)) {
                append("Kenny Mehler / AEG Music")
            }
            append(" · ")
            withLink(LinkAnnotation.Url("https://creativecommons.org/licenses/by-sa/4.0/", style)) {
                append("CC BY-SA 4.0")
            }
            append("\n")
            withLink(LinkAnnotation.Url("https://commons.wikimedia.org/wiki/File:Vi,_album_cover.jpg", style)) {
                append("Sain (Records) Ltd")
            }
            append(" / ")
            withLink(LinkAnnotation.Url("https://commons.wikimedia.org/wiki/File:WO!_album_cover.jpg", style)) {
                append("LUKSAR")
            }
            append(" · ")
            withLink(LinkAnnotation.Url("https://creativecommons.org/licenses/by-sa/3.0/", style)) {
                append("CC BY-SA 3.0")
            }
            append("\n")
            withLink(LinkAnnotation.Url("https://commons.wikimedia.org/wiki/File:NO_FACE_ALBUM_COVER.jpg", style)) {
                append("FaceLessApollo")
            }
            append(" · ")
            withLink(LinkAnnotation.Url("https://creativecommons.org/publicdomain/zero/1.0/", style)) {
                append("CC0")
            }
            append("\n" + caption)
        }
    }
    Text(links, color = WelcomeSecondaryInk, fontFamily = SpotlessBodyFont,
        fontSize = 11.sp, lineHeight = 16.sp)
}

@Composable
private fun WelcomeGlassButton(label: String, primary: Boolean, reduced: Boolean, onClick: () -> Unit) {
    val labelInk = if (primary) Color(0xFF241512) else WelcomeInk
    val body = if (primary) listOf(Color(0xFFFAF6EF), Color(0xFFF3E8DF), Color(0xFFE4CABB))
        else listOf(Color(0x3AFFE2D7), Color(0x30B87B64), Color(0x4AFBC1A4))
    val border = if (primary) Color(0xDAFFF5ED) else Color(0x65F7DBD3)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = if (primary) 58.dp else 55.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(body))
            .border(1.dp, border, CircleShape)
            .drawWithCache {
                val rim = Brush.linearGradient(
                    0f to Color.White.copy(alpha = if (primary) 0.76f else 0.43f),
                    0.35f to Color.Transparent,
                    0.70f to Color.Transparent,
                    1f to Color(0x75F8DCCE),
                    start = Offset.Zero, end = Offset(size.width, size.height),
                )
                val inset = 1.35.dp.toPx()
                val radius = (size.height / 2f - inset).coerceAtLeast(0f)
                onDrawBehind {
                    drawRoundRect(rim, topLeft = Offset(inset, inset),
                        size = androidx.compose.ui.geometry.Size(
                            (size.width - 2f * inset).coerceAtLeast(0f), 2f * radius,
                        ), cornerRadius = CornerRadius(radius), style = Stroke(1.dp.toPx()))
                }
            }
            .then(if (reduced) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.pressable(0.98f, onClick = onClick))
            .padding(vertical = 8.dp),
    ) {
        Text(label, color = labelInk, fontFamily = SpotlessBodyFont, fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = if (primary) 47.dp else 20.dp))
        if (primary) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = labelInk, modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .size(20.dp)
                .padding(1.dp))
        }
    }
}

private const val Tile = 320
private val CoverColumns = listOf(
    listOf(1, 6, 7, 2), listOf(2, 4, 3, 0), listOf(6, 5, 0, 1), listOf(3, 7, 4, 5),
)
private val Offsets = floatArrayOf(0.12f, 0.49f, 0.23f, 0.62f)
private val TravelNanos = longArrayOf(42_000_000_000L, 46_000_000_000L, 44_000_000_000L, 40_000_000_000L)

/** Wraps a complete cover cycle rather than a viewport, so neither column direction jumps. */
internal fun welcomeMarqueePhase(phase: Float, initial: Float, reversing: Boolean): Float {
    val progress = initial + if (reversing) -phase else phase
    return progress - kotlin.math.floor(progress)
}

internal fun welcomeMotionActive(visible: Boolean, reduced: Boolean, aboutOpen: Boolean, resumed: Boolean) =
    visible && !reduced && !aboutOpen && resumed

@Composable
private fun WelcomeArtwork(elapsed: LongState, fluid: Boolean, modifier: Modifier) {
    val atlas = com.music.spotui.ui.components.rememberArrivalArtwork(R.drawable.welcome_artwork_atlas).value
    Box(modifier.drawWithCache {
        val gap = 7.dp.toPx()
        val leftGutter = size.width * 0.075f
        val colWidth = (size.width + 2f * leftGutter - 3f * gap) / 4f
        val coverHeight = (size.width * 0.375f).coerceAtMost(190.dp.toPx())
        val stride = coverHeight + gap
        val cycle = stride * 4f
        val cropWidth = (Tile * (colWidth / coverHeight)).roundToInt().coerceIn(1, Tile)
        val cropHeight = (Tile * (coverHeight / colWidth)).roundToInt().coerceIn(1, Tile)
        val srcSize = IntSize(cropWidth, cropHeight)
        val dstSize = IntSize(colWidth.roundToInt().coerceAtLeast(1), coverHeight.roundToInt().coerceAtLeast(1))
        val srcOffsets = List(8) { i -> IntOffset(
            (i % 4) * Tile + (Tile - cropWidth) / 2, (i / 4) * Tile + (Tile - cropHeight) / 2,
        ) }
        val radius = CornerRadius(13.dp.toPx())
        val coverClip = Path().apply { addRoundRect(RoundRect(Rect(0f, 0f, colWidth, coverHeight), radius)) }
        val scrim = Brush.verticalGradient(
            0.0f to Color(0x29120C0D), 0.27f to Color(0x20120C0D), 0.41f to Color(0x70120C0D),
            0.56f to Color(0xEF120C0D), 0.66f to WelcomeBase, 1f to WelcomeBase,
        )
        val warmth = Brush.radialGradient(
            listOf(Color(0xFFA1462D), Color(0x704C2020), Color.Transparent),
            center = Offset(size.width * 0.96f, size.height * 1.03f),
            radius = (size.width * .97f).coerceAtLeast(1f),
        )
        val band = (size.height * .055f).coerceAtLeast(1f)
        val glint = if (fluid) Brush.verticalGradient(
            colors = listOf(Color.Transparent, SpotlessHomeGreen.copy(alpha = .035f), Color.Transparent),
            startY = 0f, endY = band,
        ) else null
        onDrawBehind {
            if (colWidth <= 0f || coverHeight <= 0f) return@onDrawBehind
            val elapsedNanos = elapsed.longValue
            if (atlas != null) rotate(-6f, pivot = Offset(size.width / 2f, size.height * 0.18f)) {
                CoverColumns.forEachIndexed { column, covers ->
                    val x = -leftGutter + column * (colWidth + gap)
                    val period = TravelNanos[column]
                    val phase = (elapsedNanos % period).toFloat() / period
                    val shifted = welcomeMarqueePhase(phase, Offsets[column], column % 2 != 0) * cycle
                    for (slot in -1..8) {
                        val y = slot * stride - shifted
                        if (y + coverHeight < -size.width * 0.12f || y > size.height * 0.69f) continue
                        val tile = covers[(slot + 4) % 4]
                        translate(x, y) {
                            clipPath(coverClip) {
                                drawImage(atlas, srcOffset = srcOffsets[tile], srcSize = srcSize, dstSize = dstSize)
                            }
                        }
                    }
                }
            }
            // The band passes once, behind the scrim, not across the buttons or text.
            if (glint != null && atlas != null) {
                val position = welcomeGlintPosition(elapsedNanos)
                if (position in 0f..1f) {
                    translate(top = (size.height * .64f + band) * position - band) {
                        drawRect(glint, size = androidx.compose.ui.geometry.Size(size.width, band))
                    }
                }
                if (elapsedNanos < WelcomeRevealNanos) {
                    drawRect(WelcomeBase, alpha = .65f * (1f - welcomeArrival(elapsedNanos)))
                }
            }
            drawRect(scrim)
            drawRect(warmth)
        }
    })
}
