package com.music.spotui.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedMarket
import com.music.spotui.extensions.CuratedAppearance
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.screens.ArtistHeroFrame
import com.music.spotui.ui.theme.LookMuted
import com.music.spotui.ui.theme.LookText
import kotlinx.coroutines.launch

/** The curated lane never calls the legacy discovery, execution or package installer. */
@Composable
internal fun CuratedShelf(query: String) {
    val state = CuratedAppearance.selection
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var previewKey by rememberSaveable { mutableStateOf<String?>(null) }
    var queueDetail by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    fun change(action: suspend () -> Boolean, close: Boolean = false) {
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            try {
                failed = !action()
                if (!failed && close) {
                    previewKey = null
                    queueDetail = false
                }
            } finally {
                saving = false
            }
        }
    }
    val toolShown = query.trim().isEmpty() ||
        listOf("Queue Time", "tool", "extension").any { it.contains(query.trim(), ignoreCase = true) }
    val shown = CuratedMarket.palettes.filter {
        query.trim().isEmpty() || listOf(it.name, it.author, "palette", "theme", "look").any { value ->
            value.contains(query.trim(), ignoreCase = true)
        }
    }
    val immersive = com.music.spotui.ui.navigation.isImmersive()
    // The optional Material accent may be illegible on the actual Classic or Immersive page.
    val outlinedInk = ButtonDefaults.outlinedButtonColors(contentColor = LookText)
    val outline = BorderStroke(1.dp, LookText.copy(alpha = .50f))
    val textButtonInk = ButtonDefaults.textButtonColors(contentColor = LookText)
    val featured = shown.firstOrNull { it.id == "spotless.palette.rose-pine" }.takeIf { query.isBlank() }
    Column(Modifier.fillMaxWidth().testTag("curatedShelf")) {
        if (featured != null && immersive) {
            ApertureHero(featured, onPreview = { failed = false; previewKey = featured.key })
        } else {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 7.dp)) {
                Text(stringResource(R.string.curated_headline), color = LookText,
                    style = if (immersive) Immersive.Title else MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.curated_intro), color = LookMuted, fontSize = 13.sp)
            }
        }
        if (shown.isNotEmpty()) {
            Text(stringResource(R.string.curated_sleeves), color = LookText,
                style = if (immersive) Immersive.Title else MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 11.dp).semantics { heading() })
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shown, key = { it.key }) { palette ->
                    val accent = Color(palette.dark.accent)
                    Column(Modifier.width(154.dp)) {
                        Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(16.dp))) {
                            CuratedSleeveArtwork(lerp(accent, Color(0xFF171724), .34f), Modifier.matchParentSize())
                        }
                        Text(palette.name, color = LookText, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 7.dp))
                        OutlinedButton(onClick = { failed = false; previewKey = palette.key }, colors = outlinedInk, border = outline,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("preview:" + palette.id)) {
                            Text(stringResource(if (state.current == palette.key) R.string.curated_active else R.string.curated_preview))
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.isEmpty() && !toolShown) Text(stringResource(R.string.extensions_no_match), color = LookMuted)
            if (toolShown) {
                Text(stringResource(R.string.curated_tools), color = LookText,
                    style = if (immersive) Immersive.Title else MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() })
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(15.dp))) {
                        CuratedSleeveArtwork(Color(0xFF334E66), Modifier.matchParentSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.curated_queue_time), color = LookText, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.curated_queue_card), color = LookMuted, fontSize = 12.sp)
                        if (CuratedAppearance.queueTime) Text(stringResource(R.string.curated_tool_active), color = LookText, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { queueDetail = true }, colors = outlinedInk, border = outline, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.curated_view_tool))
                    }
                }
            }
            if (state.current != null) {
                Text(stringResource(R.string.curated_current, CuratedMarket.resolve(state.current)?.name.orEmpty()),
                    color = LookText, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = { change(CuratedAppearance::restore) }, enabled = !saving, colors = outlinedInk, border = outline, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.curated_restore))
                }
            }
            if (state.canUndo) TextButton(onClick = { change(CuratedAppearance::undo) }, enabled = !saving, colors = textButtonInk,
                modifier = Modifier.heightIn(min = 48.dp).testTag("curatedUndo")) {
                Text(stringResource(R.string.curated_undo))
            }
            if (failed) Text(stringResource(R.string.curated_error), color = LookText)
        }
    }
    if (queueDetail) QueueTimeDetail(
        saving = saving, error = failed, onClose = { if (!saving) { queueDetail = false; failed = false } },
        onChange = { change(CuratedAppearance::toggleQueueTime, close = true) },
    )
    CuratedMarket.resolve(previewKey)?.let { palette ->
        PaletteFittingRoom(palette, saving, failed, dismiss = { if (!saving) { previewKey = null; failed = false } }, apply = {
            change({ CuratedAppearance.apply(palette) }, close = true)
        })
    }
}

@Composable
private fun ApertureHero(palette: CuratedMarket.Palette, onPreview: () -> Unit) {
    // Use the production Artist hero seam and the current app chrome rather than a new player rail.
    ArtistHeroFrame(
        tint = Color(0xFF99414E),
        artwork = {
            Image(
                painter = painterResource(R.drawable.curated_aperture_vinyl),
                modifier = Modifier.matchParentSize(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 21.dp)) {
            val artSpace = if (maxWidth > 520.dp) 132.dp else 218.dp
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Spacer(Modifier.height(artSpace))
                Text(stringResource(R.string.curated_spotless_selects), style = Immersive.Caption, color = Immersive.TextSecondary)
                Text(palette.name, style = Immersive.Title.copy(fontSize = 38.sp), color = Immersive.Text,
                    modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.curated_rose_description), style = Immersive.Subhead, color = Immersive.Text)
                val cue = Color(palette.accent(Immersive.light))
                Button(onClick = onPreview, colors = paletteButtonColors(cue),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("curatedFeaturedPreview")) {
                    Text(stringResource(R.string.curated_preview))
                }
            }
        }
    }
}

// Pick the higher-contrast text for an opaque palette swatch in either appearance.
@Composable
private fun paletteButtonColors(fill: Color) = ButtonDefaults.buttonColors(
    containerColor = fill,
    contentColor = if (fill.luminance() >= .179f) Color.Black else Color.White,
)

@Composable
private fun PaletteFittingRoom(
    palette: CuratedMarket.Palette, saving: Boolean, error: Boolean,
    dismiss: () -> Unit, apply: () -> Unit,
) {
    var original by rememberSaveable(palette.key) { mutableStateOf(false) }
    var light by rememberSaveable(palette.key) { mutableStateOf(Immersive.light) }
    val current = CuratedMarket.resolve(CuratedAppearance.selection.current)
    val selectedRoles = if (original) current?.roles(light) else palette.roles(light)
    val fill = selectedRoles?.background?.let { Color(it) }
        ?: if (light) Color(0xFFF7F7FA) else Color(0xFF121212)
    val ink = if (light) Color(0xFF181923) else Color(0xFFF6F4F9)
    val isImmersive = com.music.spotui.ui.navigation.isImmersive()
    val baseSample = current?.accent(light)?.let { Color(it) }
        ?: when {
            isImmersive && Immersive.light == light -> Immersive.Accent
            !isImmersive && !light -> com.music.spotui.ui.theme.AppAccent
            light -> Color(0xFFA91843)
            else -> Color(0xFFFF4F7B)
        }
    val accent = if (original) baseSample else Color(palette.accent(light))
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(fill).safeDrawingPadding().testTag("curatedFittingRoot")) {
            val wide = maxWidth > 580.dp && maxHeight < 535.dp
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.curated_fitting_room), color = ink, style = Immersive.Title,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    TextButton(onClick = dismiss, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.extensions_cancel), color = ink)
                    }
                }
                // Gallery content (including the comparison controls) can scroll independently.
                // Apply remains in view in small windows, landscape and with large text.
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (wide) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            FittingSleeve(palette.name, ink, fill, accent, Modifier.weight(1f), compact = true)
                            FittingActions(original, light, ink, { original = !original }, { light = !light },
                                Modifier.weight(1f))
                        }
                    } else {
                        FittingSleeve(palette.name, ink, fill, accent, Modifier.fillMaxWidth(), compact = false)
                        FittingActions(original, light, ink, { original = !original }, { light = !light })
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    if (error) {
                        Text(stringResource(R.string.curated_error), color = ink, style = Immersive.Caption,
                            modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Button(onClick = apply, enabled = !saving, colors = paletteButtonColors(accent),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .testTag("applyCuratedPalette"), contentPadding = PaddingValues(10.dp)) {
                        Text(stringResource(R.string.curated_apply))
                    }
                }
            }
        }
    }
}

@Composable
private fun FittingSleeve(name: String, ink: Color, page: Color, accent: Color, modifier: Modifier, compact: Boolean) {
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (compact) 1.55f else 1.18f)
            .clipToBounds().testTag("curatedFittingArtwork")) {
            // Canvas strokes may extend beyond their bounds. Clip them before the footer starts,
            // and finish the fade early enough that the seam is exactly the page color in both modes.
            CuratedSleeveArtwork(Color(0xFF3D5576), Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(
                Brush.verticalGradient(.52f to Color.Transparent, .92f to page, 1f to page),
            ))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(name, color = ink, style = Immersive.Title)
            Text(stringResource(R.string.curated_demo), color = ink, style = Immersive.Subhead)
            Text(stringResource(R.string.curated_demo_track), color = ink,
                style = Immersive.Headline, modifier = Modifier.padding(top = 14.dp))
            Box(Modifier.fillMaxWidth(0.66f).height(4.dp).clip(RoundedCornerShape(50))
                .background(accent))
            Text("1:42 / 3:15", color = ink, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun FittingActions(
    original: Boolean, light: Boolean, ink: Color, compare: () -> Unit, brightness: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(if (original) R.string.curated_original_preview else R.string.curated_palette_preview),
            color = ink, style = Immersive.Subhead)
        Text(stringResource(R.string.curated_notice), color = ink, style = Immersive.Caption)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = compare, border = BorderStroke(1.dp, ink.copy(alpha = .50f)),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(if (original) R.string.curated_palette else R.string.curated_compare), color = ink)
            }
            TextButton(onClick = brightness, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(stringResource(if (light) R.string.curated_dark else R.string.curated_light), color = ink)
            }
        }
    }
}


@Composable
private fun QueueTimeDetail(saving: Boolean, error: Boolean, onClose: () -> Unit, onChange: () -> Unit) {
    val example = remember { app.myspoti.extensions.CuratedQueueTime.length(listOf(195000, 180000, 195000)) }
    val page = Immersive.Page
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(page).safeDrawingPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.curated_queue_time), style = Immersive.Title,
                    modifier = Modifier.weight(1f).semantics { heading() }, color = Immersive.Text)
                TextButton(onClick = onClose, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.extensions_cancel))
                }
            }
            ArtistHeroFrame(tint = Color(0xFF263E58),
                artwork = { CuratedSleeveArtwork(Color(0xFF263E58), Modifier.matchParentSize()) }) {
                Column(Modifier.fillMaxWidth().padding(21.dp)) {
                    Text(stringResource(R.string.curated_tool_sample), style = Immersive.Caption, color = Immersive.TextSecondary)
                    Text(stringResource(R.string.curated_duration_short, example.knownMs / 60000, example.knownMs / 1000 % 60),
                        style = Immersive.Title.copy(fontSize = 50.sp), color = Immersive.Text,
                        modifier = Modifier.padding(top = 14.dp))
                    Text(stringResource(R.string.curated_tool_example, example.occurrences), color = Immersive.Text)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.curated_queue_info), color = Immersive.Text)
                Text(stringResource(R.string.curated_queue_why), color = Immersive.TextSecondary)
                Text(stringResource(R.string.curated_queue_credit), style = Immersive.Caption)
                if (error) Text(stringResource(R.string.curated_error), color = Immersive.Text)
                Button(onClick = onChange, enabled = !saving,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("toggleCuratedQueueTime")) {
                    Text(stringResource(if (CuratedAppearance.queueTime) R.string.curated_disable_tool else R.string.curated_enable_tool))
                }
            }
        }
    }
}
