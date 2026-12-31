package com.music.spotui.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.semantics.Role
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedMarket
import app.myspoti.extensions.CuratedTool
import app.myspoti.extensions.CuratedToolAction
import app.myspoti.extensions.CuratedToolState
import app.myspoti.extensions.CuratedToolKind
import com.music.spotui.extensions.CuratedAppearance
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import kotlinx.coroutines.launch

private enum class ShelfSection(val label: Int) {
    Discover(R.string.curated_tab),
    Themes(R.string.curated_filter_themes),
    Layouts(R.string.curated_filter_layouts),
    Tweaks(R.string.curated_filter_tweaks),
    Tools(R.string.curated_filter_tools),
    Installed(R.string.curated_filter_installed),
}

private val CuratedTool.label: Int get() = when (this) {
    CuratedTool.QueueTime -> R.string.curated_queue_time
    CuratedTool.QueueDuplicates -> R.string.curated_queue_duplicates
    CuratedTool.TextFirstQueue -> R.string.curated_text_first_queue
    CuratedTool.ManualQueueCount -> R.string.curated_manual_queue_count
}

private val CuratedTool.summary: Int get() = when (this) {
    CuratedTool.QueueTime -> R.string.curated_queue_card
    CuratedTool.QueueDuplicates -> R.string.curated_duplicates_card
    CuratedTool.TextFirstQueue -> R.string.curated_text_first_queue_card
    CuratedTool.ManualQueueCount -> R.string.curated_manual_queue_count_card
}

private val CuratedTool.shortSummary: Int get() = when (this) {
    CuratedTool.QueueTime -> R.string.curated_record_time_short
    CuratedTool.QueueDuplicates -> R.string.curated_record_duplicates_short
    else -> summary
}

private val CuratedToolKind.label: Int get() = when (this) {
    CuratedToolKind.Layout -> R.string.curated_filter_layouts
    CuratedToolKind.Tweak -> R.string.curated_filter_tweaks
    CuratedToolKind.Listening -> R.string.curated_tools
}

private val CuratedTool.tint: Color get() = when (this) {
    CuratedTool.QueueTime -> Color(0xFF794549)
    CuratedTool.QueueDuplicates -> Color(0xFF284249)
    CuratedTool.TextFirstQueue -> Color(0xFF2B5755)
    CuratedTool.ManualQueueCount -> Color(0xFF5B4934)
}

private val RecordShopCategories = listOf(ShelfSection.Themes, ShelfSection.Layouts, ShelfSection.Tweaks, ShelfSection.Tools)
private val FittingMasthead = Color(0xFF082229)

/** The curated destination has no dependency on the legacy registry or music providers. */
@Composable
internal fun CuratedShelf(
    query: String,
    onBack: (() -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    search: (@Composable () -> Unit)? = null,
    inAppShell: Boolean = false,
) {
    val selection = CuratedAppearance.selection
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var previewKey by rememberSaveable { mutableStateOf<String?>(null) }
    var sectionName by rememberSaveable { mutableStateOf(ShelfSection.Discover.name) }
    val section = ShelfSection.entries.firstOrNull { it.name == sectionName } ?: ShelfSection.Discover
    val catalogScroll = rememberScrollState()
    val installedScroll = rememberScrollState()
    var toolKey by rememberSaveable { mutableStateOf<String?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    fun backFromItem() {
        if (!saving) { previewKey = null; toolKey = null; failed = false }
    }
    fun goTo(filter: ShelfSection) {
        if (section != filter) {
            sectionName = filter.name
            if (filter != ShelfSection.Installed) scope.launch { catalogScroll.scrollTo(0) }
        }
    }
    fun openTool(tool: CuratedTool) {
        failed = false
        toolKey = tool.key
    }
    fun change(action: suspend () -> Boolean, close: Boolean = false) {
        if (saving) return
        saving = true
        failed = false
        scope.launch {
            try {
                failed = !action()
                if (!failed && close) { previewKey = null; toolKey = null }
            } finally {
                saving = false
            }
        }
    }
    val tool = CuratedTool.resolve(toolKey)
    val palette = CuratedMarket.resolve(previewKey)
    BackHandler(enabled = tool != null || palette != null) { backFromItem() }
    if (tool != null) {
        val manage: (CuratedToolAction) -> Unit = { action ->
            change({ CuratedAppearance.manageTool(tool, action) }, close = action == CuratedToolAction.Remove)
        }
        RecordShopToolDetail(tool, saving, failed, ::backFromItem, manage, inAppShell)
        return
    }
    if (palette != null) {
        PaletteFittingRoom(
            palette, saving, failed, dismiss = ::backFromItem,
            apply = { change({ CuratedAppearance.apply(palette) }, close = true) },
            remove = { change({ CuratedAppearance.removePalette(palette) }, close = true) },
            inAppShell = inAppShell,
        )
        return
    }
    val term = query.trim()
    val featured = section == ShelfSection.Discover && term.isBlank() && search == null
    val installed = section == ShelfSection.Installed
    val toolsShown = CuratedTool.entries.filter { entry ->
        val included = when (section) {
            ShelfSection.Discover -> !featured || entry != CuratedTool.TextFirstQueue
            ShelfSection.Themes -> false
            ShelfSection.Layouts -> entry.kind == CuratedToolKind.Layout
            ShelfSection.Tweaks -> entry.kind == CuratedToolKind.Tweak
            ShelfSection.Tools -> entry.kind == CuratedToolKind.Listening
            ShelfSection.Installed -> entry in CuratedAppearance.installedTools
        }
        val values = listOf(stringResource(entry.label), stringResource(entry.summary), stringResource(entry.kind.label))
        included && (term.isBlank() || values.any { it.contains(term, ignoreCase = true) })
    }
    val palettesShown = CuratedMarket.palettes.filter {
        val included = section == ShelfSection.Discover || section == ShelfSection.Themes ||
            (installed && it.key in CuratedAppearance.installedPalettes)
        included && (term.isBlank() || listOf(it.name, it.author, stringResource(R.string.curated_filter_themes)).any { value ->
            value.contains(term, ignoreCase = true)
        })
    }
    val page = RecordShopPage()
    val ink = RecordShopInk()
    val quiet = RecordShopMuted()
    val toolbar = stringResource(R.string.curated_title)
    val showCollectionCover = installed && search == null
    Column(Modifier.fillMaxSize().background(page).recordShopChrome(inAppShell)
        .verticalScroll(if (installed) installedScroll else catalogScroll)
        .testTag("curatedShelf")) {
        when {
            featured -> RecordShopCover(page) {
                Column {
                    RecordShopToolbar(toolbar, true, onBack, onSearch)
                    RecordShopTabs(false, true, { goTo(ShelfSection.Discover) }, { goTo(ShelfSection.Installed) })
                    Column(Modifier.fillMaxWidth().padding(horizontal = 21.dp)) {
                        Spacer(Modifier.height(66.dp))
                        Text(stringResource(R.string.curated_record_layout), style = Immersive.Subhead,
                            color = Color(0xFFCAD8D4))
                        Text(stringResource(CuratedTool.TextFirstQueue.label), style = Immersive.Title.copy(fontSize = 31.sp),
                            color = RecordShopWhite, modifier = Modifier.padding(top = 4.dp).semantics { heading() })
                        Text(stringResource(R.string.curated_record_hero_summary), style = Immersive.Body,
                            color = Color(0xFFCAD8D4), modifier = Modifier.padding(top = 3.dp))
                        Spacer(Modifier.height(10.dp))
                        RecordShopPreviewButton({ openTool(CuratedTool.TextFirstQueue) }, "curatedFeaturedLayout")
                    }
                    Spacer(Modifier.height(21.dp))
                }
            }
            showCollectionCover -> RecordShopCover(page, strength = .84f) {
                Column {
                    RecordShopToolbar(toolbar, true, onBack, onSearch)
                    RecordShopTabs(true, true, { goTo(ShelfSection.Discover) }, { goTo(ShelfSection.Installed) })
                    Text(stringResource(R.string.curated_record_collection), color = RecordShopWhite,
                        style = Immersive.Title.copy(fontSize = 29.sp),
                        modifier = Modifier.padding(start = 21.dp, end = 21.dp, top = 23.dp, bottom = 25.dp)
                            .semantics { heading() })
                }
            }
            else -> {
                RecordShopToolbar(toolbar, false, onBack, onSearch, searchActive = search != null)
                RecordShopTabs(installed, false, { goTo(ShelfSection.Discover) }, { goTo(ShelfSection.Installed) })
                search?.invoke()
            }
        }
        if (!installed) {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxWidth().testTag("curatedShelfFilters")) {
                items(RecordShopCategories, key = { it.name }) { category ->
                    RecordShopTab(stringResource(category.label), section == category, false,
                        "curated-section:" + category.name) {
                        goTo(if (section == category) ShelfSection.Discover else category)
                    }
                }
            }
            RecordShopRule()
        }
        val listening = toolsShown.filter { it.kind == CuratedToolKind.Listening }
        if (listening.isNotEmpty()) {
            RecordShopSectionTitle(stringResource(R.string.curated_tools))
            listening.forEachIndexed { index, entry ->
                RecordShopCatalogueRow(entry, installed, { openTool(entry) })
                if (index != listening.lastIndex) RecordShopRule()
            }
        }
        if (palettesShown.isNotEmpty()) {
            RecordShopSectionTitle(stringResource(R.string.curated_filter_themes))
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("curatedPaletteShelf")) {
                items(palettesShown, key = { it.key }) { p ->
                    RecordShopPaletteTile(p, active = p.key == selection.current) {
                        failed = false; previewKey = p.key
                    }
                }
            }
        }
        for (kind in listOf(CuratedToolKind.Layout, CuratedToolKind.Tweak)) {
            val entries = toolsShown.filter { it.kind == kind }
            if (entries.isNotEmpty()) {
                RecordShopSectionTitle(stringResource(kind.label))
                entries.forEach { entry -> RecordShopCatalogueRow(entry, installed, { openTool(entry) }) }
            }
        }
        if (palettesShown.isEmpty() && toolsShown.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(if (installed && term.isBlank()) R.string.curated_installed_empty
                    else R.string.extensions_no_match), color = quiet, style = Immersive.Body)
                if (installed && term.isBlank()) TextButton(onClick = { goTo(ShelfSection.Discover) },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.curated_tab), color = ink)
                }
            }
        }
        if (installed || section == ShelfSection.Themes || !featured && term.isNotBlank()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                if (selection.current != null) {
                    Text(stringResource(R.string.curated_current, CuratedMarket.resolve(selection.current)?.name.orEmpty()),
                        color = ink, style = Immersive.BodyStrong)
                    OutlinedButton(onClick = { change(CuratedAppearance::restore) }, enabled = !saving,
                        border = BorderStroke(1.dp, ink.copy(alpha = .35f)), modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.curated_restore), color = ink)
                    }
                }
            }
        }
        if (selection.canUndo || failed) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                if (selection.canUndo) TextButton(onClick = { change(CuratedAppearance::undo) }, enabled = !saving,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("curatedUndo")) {
                    Text(stringResource(R.string.curated_undo), color = ink)
                }
                if (failed) Text(stringResource(R.string.curated_error), color = ink)
            }
        }
        RecordShopBottom(inAppShell)
    }
}

@Composable
private fun Modifier.recordShopChrome(inAppShell: Boolean): Modifier =
    if (inAppShell && com.music.spotui.ui.navigation.isImmersive())
        immersiveHazeSource().immersiveChromeScroll() else this

@Composable
private fun RecordShopBottom(inAppShell: Boolean) {
    if (inAppShell) Spacer(Modifier.height(if (com.music.spotui.ui.navigation.isImmersive())
        Immersive.BottomChrome else 132.dp))
}

@Composable
private fun RecordShopRule() {
    Spacer(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp)
        .background(RecordShopInk().copy(alpha = .21f)))
}

@Composable
private fun RecordShopSectionTitle(title: String) {
    Text(title, color = RecordShopInk(), style = Immersive.Title.copy(fontSize = 23.sp),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 4.dp)
            .semantics { heading() })
}

@Composable
private fun RecordShopCatalogueRow(entry: CuratedTool, installed: Boolean, open: () -> Unit) {
    val ink = RecordShopInk()
    val quiet = RecordShopMuted()
    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).testTag("curated-tool:" + entry.id)
        .clickable(role = Role.Button, onClick = open).padding(horizontal = 20.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
        RecordShopGlyph(entry)
        Column(Modifier.weight(1f)) {
            Text(stringResource(entry.label), color = ink, style = Immersive.BodyStrong)
            Text(stringResource(entry.shortSummary), color = quiet, style = Immersive.Subhead)
            if (installed) CuratedAppearance.installedTools[entry]?.let { state ->
                Text(stringResource(if (state == CuratedToolState.Enabled) R.string.curated_tool_active
                    else R.string.curated_tool_disabled), color = RecordShopAccent(), style = Immersive.Caption)
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun RecordShopGlyph(tool: CuratedTool, size: androidx.compose.ui.unit.Dp = 46.dp) {
    val shape = RoundedCornerShape(10.dp)
    val icon = when (tool) {
        CuratedTool.QueueDuplicates -> Icons.Outlined.ContentCopy
        CuratedTool.QueueTime -> Icons.Outlined.AccessTime
        CuratedTool.TextFirstQueue -> Icons.AutoMirrored.Outlined.QueueMusic
        CuratedTool.ManualQueueCount -> Icons.Outlined.Tune
    }
    Box(Modifier.size(size).clip(shape).background(tool.tint), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = RecordShopWhite, modifier = Modifier.size(size * .50f))
    }
}

@Composable
private fun RecordShopPaletteTile(palette: CuratedMarket.Palette, active: Boolean, preview: () -> Unit) {
    val tint = when (palette.id) {
        "spotless.palette.nord" -> Color(0xFF365365)
        "spotless.palette.catppuccin" -> Color(0xFF51456E)
        else -> Color(0xFF6C474A)
    }
    Column(Modifier.width(115.dp).testTag("preview:" + palette.id)
        .clickable(role = Role.Button, onClick = preview).padding(vertical = 8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.07f).clip(RoundedCornerShape(9.dp)).background(tint)) {
            Image(painterResource(R.drawable.curated_record_shop_sleeve), null,
                contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd,
                colorFilter = ColorFilter.tint(tint, BlendMode.Color),
                modifier = Modifier.matchParentSize())
        }
        Text(palette.name, color = RecordShopInk(), style = Immersive.BodyStrong, modifier = Modifier.padding(top = 6.dp))
        Text(stringResource(if (active) R.string.curated_active else R.string.curated_preview_short),
            color = RecordShopMuted(), style = Immersive.Caption)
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
    dismiss: () -> Unit, apply: () -> Unit, remove: () -> Unit, inAppShell: Boolean,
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
            light -> Color(0xFF00802C)
            else -> com.music.spotui.ui.immersive.screens.SpotlessHomeGreen
        }
    val accent = if (original) baseSample else Color(palette.accent(light))
    BoxWithConstraints(Modifier.fillMaxSize().background(fill).recordShopChrome(inAppShell).testTag("curatedFittingRoot")) {
        val wide = maxWidth > 580.dp && maxHeight < 535.dp
        val compactHeight = maxHeight < 565.dp || LocalDensity.current.fontScale > 1.45f
        val sample: @Composable () -> Unit = {
            if (wide) {
                Row(Modifier.fillMaxWidth()) {
                    FittingSleeve(palette.name, ink, fill, accent, Modifier.weight(1f), compact = true)
                    FittingActions(original, light, ink, { original = !original }, { light = !light },
                        Modifier.weight(1f).align(Alignment.CenterVertically))
                }
            } else {
                FittingSleeve(palette.name, ink, fill, accent, Modifier.fillMaxWidth(), compact = false)
                FittingActions(original, light, ink, { original = !original }, { light = !light })
            }
        }
        val actions: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                if (error) Text(stringResource(R.string.curated_error), color = ink, style = Immersive.Caption,
                    modifier = Modifier.padding(bottom = 6.dp))
                Button(onClick = apply, enabled = !saving, colors = paletteButtonColors(accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("applyCuratedPalette"),
                    contentPadding = PaddingValues(10.dp)) {
                    val installed = palette.key in CuratedAppearance.installedPalettes
                    Text(stringResource(if (installed) R.string.curated_apply else R.string.curated_palette_install))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = dismiss, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.extensions_cancel), color = ink)
                    }
                    if (palette.key in CuratedAppearance.installedPalettes) TextButton(
                        onClick = remove, enabled = !saving,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("curated-remove-palette:" + palette.id),
                    ) { Text(stringResource(R.string.curated_tool_remove), color = ink) }
                }
            }
        }
        Column(Modifier.fillMaxSize()) {
            // Fade in the one sample sleeve from this masthead; never fade to a light page and
            // immediately restart different artwork. Keep the Back control fixed while scrolling.
            Column(Modifier.fillMaxWidth().background(FittingMasthead)) {
                RecordShopToolbar(stringResource(R.string.curated_fitting_room), true, dismiss)
                Spacer(Modifier.height(5.dp))
            }
            // At short heights or large text, scroll the actions with the sample and chrome inset
            // rather than leaving no viewport for the settings between fixed controls.
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                sample()
                if (compactHeight) {
                    actions()
                    RecordShopBottom(inAppShell)
                }
            }
            if (!compactHeight) {
                actions()
                RecordShopBottom(inAppShell)
            }
        }
    }
}

@Composable
private fun FittingSleeve(name: String, ink: Color, page: Color, accent: Color, modifier: Modifier, compact: Boolean) {
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (compact) 1.55f else 1.18f)
            .clipToBounds().testTag("curatedFittingArtwork")) {
            // The selected palette recolours the same Record Shop sleeve; the sample never changes live playback.
            Image(painterResource(R.drawable.curated_record_shop_sleeve), contentDescription = null,
                contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd,
                colorFilter = ColorFilter.tint(lerp(Color(0xFF142D34), accent, .44f), BlendMode.Color),
                modifier = Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to FittingMasthead, .03f to FittingMasthead, .23f to Color.Transparent,
                    .52f to Color.Transparent, .92f to page, 1f to page,
                ),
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
private fun RecordShopToolDetail(
    tool: CuratedTool,
    saving: Boolean,
    error: Boolean,
    close: () -> Unit,
    manage: (CuratedToolAction) -> Unit,
    inAppShell: Boolean,
) {
    val page = RecordShopPage()
    val ink = RecordShopInk()
    val quiet = RecordShopMuted()
    Column(Modifier.fillMaxSize().background(page).recordShopChrome(inAppShell)
        .verticalScroll(rememberScrollState()).testTag("curatedItem:" + tool.id)) {
        RecordShopCover(page, strength = .92f) {
            Column {
                RecordShopToolbar(stringResource(R.string.curated_title), true, close)
                Row(Modifier.fillMaxWidth().padding(start = 21.dp, end = 21.dp, top = 20.dp, bottom = 27.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    RecordShopGlyph(tool, 64.dp)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(tool.kind.label), color = Color(0xFFD3DDD8), style = Immersive.Subhead)
                        Text(stringResource(tool.label), color = RecordShopWhite,
                            style = Immersive.Title.copy(fontSize = 29.sp), modifier = Modifier.semantics { heading() })
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.curated_tool_sample), color = quiet, style = Immersive.Caption)
            when (tool) {
                CuratedTool.QueueTime -> {
                    val sample = remember { app.myspoti.extensions.CuratedQueueTime.length(listOf(195000, 180000, 195000)) }
                    Text(stringResource(R.string.curated_duration_short, sample.knownMs / 60000, sample.knownMs / 1000 % 60),
                        style = Immersive.Title.copy(fontSize = 48.sp), color = ink)
                    Text(stringResource(R.string.curated_tool_example, sample.occurrences), style = Immersive.Subhead, color = quiet)
                }
                CuratedTool.QueueDuplicates -> {
                    Text(stringResource(R.string.curated_duplicates_sample), style = Immersive.Headline, color = ink)
                    Text(stringResource(R.string.curated_duplicates_occurrence, stringResource(R.string.curated_demo_track), 2),
                        color = quiet, style = Immersive.Body)
                }
                CuratedTool.TextFirstQueue, CuratedTool.ManualQueueCount -> RecordShopQueueSample(tool)
            }
            Text(stringResource(tool.summary), color = ink, style = Immersive.Body)
            Text(stringResource(when (tool) {
                CuratedTool.QueueTime -> R.string.curated_queue_why
                CuratedTool.QueueDuplicates -> R.string.curated_duplicates_access
                else -> R.string.curated_presentation_access
            }), color = quiet, style = Immersive.Subhead)
            if (tool == CuratedTool.QueueTime) Text(stringResource(R.string.curated_queue_credit),
                color = quiet, style = Immersive.Caption)
            if (error) Text(stringResource(R.string.curated_tool_save_error), color = ink)
            val tag = when (tool) {
                CuratedTool.QueueTime -> "toggleCuratedQueueTime"
                CuratedTool.QueueDuplicates -> "toggleCuratedQueueDuplicates"
                else -> "curated-presentation:" + tool.id
            }
            CuratedToolControls(tool, saving, tag, manage)
        }
        RecordShopBottom(inAppShell)
    }
}

@Composable
private fun RecordShopQueueSample(tool: CuratedTool) {
    var newLook by rememberSaveable(tool.key) { mutableStateOf(true) }
    val title = stringResource(R.string.next_in_queue)
    val ink = RecordShopInk()
    val quiet = RecordShopMuted()
    Text(if (newLook && tool == CuratedTool.ManualQueueCount)
        stringResource(R.string.curated_queue_count_heading, title, 2) else title,
        style = Immersive.Headline, color = ink)
    repeat(2) { i ->
        Row(Modifier.fillMaxWidth().heightIn(min = 61.dp)
            .background(ink.copy(alpha = .055f), RoundedCornerShape(8.dp)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!newLook || tool != CuratedTool.TextFirstQueue) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(5.dp))) {
                    RecordShopArtwork(Modifier.matchParentSize())
                }
                Spacer(Modifier.width(12.dp))
            }
            Column {
                Text(stringResource(if (i == 0) R.string.curated_demo_track else R.string.curated_preview_second_track),
                    style = Immersive.BodyStrong, color = ink)
                Text(stringResource(R.string.curated_preview_queue_artist), style = Immersive.Subhead, color = quiet)
            }
        }
    }
    OutlinedButton(onClick = { newLook = !newLook }, border = BorderStroke(1.dp, ink.copy(alpha = .35f)),
        modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(if (newLook) R.string.curated_compare else R.string.curated_show_package_preview), color = ink)
    }
}

@Composable
private fun CuratedToolControls(
    tool: CuratedTool,
    saving: Boolean,
    primaryTag: String,
    manage: (CuratedToolAction) -> Unit,
) {
    val state = CuratedAppearance.installedTools[tool]
    val next = when (state) {
        null -> CuratedToolAction.Install
        CuratedToolState.Enabled -> CuratedToolAction.Disable
        CuratedToolState.Disabled -> CuratedToolAction.Enable
    }
    val label = when (next) {
        CuratedToolAction.Install -> R.string.curated_tool_install
        CuratedToolAction.Disable -> R.string.curated_tool_disable
        CuratedToolAction.Enable -> R.string.curated_tool_enable
        CuratedToolAction.Remove -> error("Remove has its own action")
    }
    val ink = RecordShopInk()
    Text(stringResource(R.string.curated_tool_version, tool.version), color = RecordShopMuted(),
        modifier = Modifier.padding(vertical = 5.dp))
    Button(onClick = { manage(next) }, enabled = !saving,
        colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = RecordShopPage()),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(primaryTag)) {
        Text(stringResource(label))
    }
    if (state != null) TextButton(onClick = { manage(CuratedToolAction.Remove) }, enabled = !saving,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("curated-remove:" + tool.id)) {
        Text(stringResource(R.string.curated_tool_remove), color = ink)
    }
}
