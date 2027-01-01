/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.data.ask.AskClause
import com.music.spotui.data.ask.AskLibrary
import com.music.spotui.data.home.HomeArrangementPref
import com.music.spotui.data.home.HomeShelfRef
import com.music.spotui.data.mix.LivingMix
import com.music.spotui.data.mix.LivingMixes
import com.music.spotui.data.mix.MixRules
import com.music.spotui.data.mix.MixSort
import com.music.spotui.data.mix.MixSource
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.screens.MixPlayButton
import com.music.spotui.ui.immersive.screens.labelRes
import com.music.spotui.ui.immersive.screens.mixCount
import com.music.spotui.ui.immersive.screens.mixRuleLine
import com.music.spotui.ui.immersive.screens.playMix
import com.music.spotui.ui.immersive.screens.rememberLivingMixes
import com.music.spotui.ui.immersive.screens.rememberMixesNow
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetOption
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import com.music.spotui.ui.navigation.LivingMixRoute
import com.music.spotui.ui.screens.ContextViewModel

/** A filter offered by name. [words] is what the mix keeps: a question in the words the parser reads. */
private enum class MixFilter(val words: String, @get:StringRes val labelRes: Int) {
    NONE("", R.string.mix_filter_none),
    QUIET_3_MONTHS("not played in 3 months", R.string.mix_filter_3_months),
    QUIET_YEAR("not played in 1 year", R.string.mix_filter_year),
    LONG("longer than 6 minutes", R.string.mix_filter_long),
    SHORT("shorter than 3 minutes", R.string.mix_filter_short),
}

/** The filter in the person's language: its name, the question read back, or the words as typed. */
@Composable
internal fun mixFilterLabel(words: String): String {
    MixFilter.entries.firstOrNull { it.words == words.trim() }?.let { return stringResource(it.labelRes) }
    val context = LocalContext.current
    return remember(words, context) {
        val query = AskLibrary.parse(words)
        if (query.clauses.any { it !is AskClause.Text }) describeQuery(context, query) else words.trim()
    }
}

private class MixPreset(@param:StringRes val name: Int, val rule: LivingMix)

private val Presets = listOf(
    MixPreset(R.string.mix_preset_unheard, LivingMix("", "", MixSource.LIKED, MixFilter.QUIET_3_MONTHS.words, MixSort.DAILY)),
    MixPreset(R.string.mix_preset_fresh, LivingMix("", "", MixSource.LIKED, "", MixSort.NEWEST)),
    MixPreset(R.string.mix_preset_unplayed, LivingMix("", "", MixSource.UNPLAYED, "", MixSort.DAILY)),
    MixPreset(R.string.mix_preset_long, LivingMix("", "", MixSource.EVERYTHING, MixFilter.LONG.words, MixSort.DAILY, limit = 10)),
    MixPreset(R.string.mix_preset_most, LivingMix("", "", MixSource.PLAYED, "", MixSort.MOST_PLAYED)),
)

/** The rule the editor opens a new mix with, taken once: a preset, or a question asked of the library. */
private var mixSeed: LivingMix? = null

private fun openNewMix(navController: NavController, seed: LivingMix) {
    mixSeed = seed
    navController.navigate(LivingMixRoute.of(LivingMixRoute.NEW)) { launchSingleTop = true }
}

/** The editor on a question typed in "Ask your library". */
internal fun openMixFor(navController: NavController, question: String) {
    val words = question.trim()
    val most = AskLibrary.parse(words).mostPlayed
    openNewMix(navController, LivingMix("", words, words = words, sort = if (most) MixSort.MOST_PLAYED else MixSort.DAILY))
}

@Composable
internal fun KeepAsMixRow(onClick: () -> Unit) {
    ImmersiveButton(
        text = stringResource(R.string.mix_keep_question), onClick = onClick, icon = Icons.Rounded.Add,
        modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = 10.dp),
    )
}

/** The living mixes: the person's own with what each holds today, and a few rules to start from. */
@Composable
internal fun ImmersiveLivingMixesScreen(navController: NavController) {
    val mixes = rememberLivingMixes()
    val now = rememberMixesNow(mixes)
    val player: ContextViewModel = viewModel(key = "spotless:mixes")
    ImmersivePage(
        title = stringResource(R.string.mix_title),
        subtitle = stringResource(R.string.mix_intro),
        onBack = { navController.navigateUp() },
        actions = {
            ImmersiveBarAction(Icons.Rounded.Add, stringResource(R.string.mix_new), onClick = {
                openNewMix(navController, LivingMix("", ""))
            })
        },
    ) {
        items(mixes, key = { it.id }, contentType = { "mix" }) { mix ->
            val holds = now?.firstOrNull { it.mix == mix }
            MixCard(
                mix = mix,
                covers = holds?.covers.orEmpty(),
                state = when {
                    holds == null -> stringResource(R.string.mix_reading)
                    !mix.onHome -> stringResource(R.string.mix_off_home, mixCount(holds.songs.size))
                    else -> mixCount(holds.songs.size)
                },
                onOpen = { navController.navigate(LivingMixRoute.of(mix.id)) { launchSingleTop = true } },
                onPlay = holds?.takeIf { it.songs.isNotEmpty() }?.let { held -> { player.playMix(held, held.songs.first()) } },
            )
        }
        item(key = "mix-presets") { SectionHeader(stringResource(R.string.mix_presets), modifier = Modifier.padding(top = 18.dp)) }
        items(Presets, key = { "preset:" + it.name }, contentType = { "preset" }) { preset ->
            val name = stringResource(preset.name)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
                    .immersiveClickable(onClick = { openNewMix(navController, preset.rule.copy(name = name)) }, pressedScale = .985f)
                    .padding(horizontal = Immersive.Gutter, vertical = 10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = Immersive.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(mixRuleLine(preset.rule), style = Immersive.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.Add, contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.padding(start = 12.dp).size(22.dp))
            }
        }
    }
}

@Composable
private fun MixCard(mix: LivingMix, covers: List<String>, state: String, onOpen: () -> Unit, onPlay: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().immersiveClickable(onClick = onOpen, pressedScale = .985f)
            .padding(horizontal = Immersive.Gutter, vertical = 10.dp),
    ) {
        // Three of its covers in a strip that touches, like the spine side of a small stack.
        Row(Modifier.width(84.dp)) {
            repeat(3) { i -> ImmersiveCover(covers.getOrNull(i), Modifier.width(28.dp).height(72.dp),
                shape = androidx.compose.ui.graphics.RectangleShape, border = false) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(mix.name, style = Immersive.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(mixRuleLine(mix), style = Immersive.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(state, style = Immersive.Caption.copy(color = Immersive.TextTertiary))
        }
        if (onPlay != null) MixPlayButton(mix.name, onClick = onPlay)
    }
}

private enum class MixPart { SOURCE, FILTER, SORT, LIMIT }

/**
 * One mix, written as four large lines: where from, only which, in what order, how many. A line
 * opens its choices, and the songs the rule gives today are listed underneath as it changes.
 */
@Composable
internal fun ImmersiveLivingMixScreen(navController: NavController, id: String) {
    val mixes = rememberLivingMixes()
    val existing = mixes.firstOrNull { it.id == id }
    // Kept across a rotation as its own text form; null until an existing mix has been read.
    var text by rememberSaveable { mutableStateOf(if (id == LivingMixRoute.NEW) encodeDraft(takeSeed()) else null) }
    if (text == null && existing != null) text = encodeDraft(existing)
    val draft = remember(text) { text?.let(::decodeDraft) }
    val fallbackName = stringResource(R.string.mix_unnamed)
    val context = LocalContext.current
    var asking by rememberSaveable { mutableStateOf<MixPart?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val edit: (LivingMix) -> Unit = { text = encodeDraft(it) }

    val asList = remember(draft?.copy(name = "", onHome = true)) { listOfNotNull(draft) }
    val shownName = draft?.name.orEmpty().trim().ifBlank { fallbackName }
    val now = rememberMixesNow(asList)?.firstOrNull()?.let { it.copy(mix = it.mix.copy(name = shownName)) }
    val player: ContextViewModel = viewModel(key = "spotless:mixes")
    val changed = existing != null && draft != null && draft != existing
    val save: () -> Unit = {
        draft?.let { mix ->
            val new = existing == null
            val kept = mix.copy(name = shownName)
            LivingMixes.save(kept)
            if (new && kept.onHome)
                HomeArrangementPref.set(context, HomeArrangementPref.current.withFirst(HomeShelfRef(kept.shelfKey, kept.name)))
            // A new mix is seen in the list of mixes, not on the page that made it.
            navController.navigateUp()
        }
    }
    BackHandler(enabled = changed) { leaving = true }

    ImmersivePage(
        title = stringResource(if (id == LivingMixRoute.NEW) R.string.mix_new else R.string.mix_edit),
        onBack = { if (changed) leaving = true else navController.navigateUp() },
        actions = {
            ImmersiveBarAction(Icons.Rounded.Check, stringResource(R.string.mix_save), onClick = save, tint = Immersive.AccentInk)
        },
    ) {
        if (draft == null) return@ImmersivePage
        item(key = "mix-name") { MixNameField(draft.name) { edit(draft.copy(name = it)) } }
        item(key = "mix-rule") {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp)) {
                RuleLine(stringResource(R.string.mix_line_from), stringResource(draft.source.labelRes)) { asking = MixPart.SOURCE }
                RuleLine(stringResource(R.string.mix_line_only), mixFilterLabel(draft.words)) { asking = MixPart.FILTER }
                RuleLine(stringResource(R.string.mix_line_order), stringResource(draft.sort.labelRes)) { asking = MixPart.SORT }
                RuleLine(stringResource(R.string.mix_line_limit), mixLimit(draft.limit)) { asking = MixPart.LIMIT }
            }
        }
        immersiveGroup("mix-home") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.mix_on_home), draft.onHome, { edit(draft.copy(onHome = it)) },
                    detail = stringResource(R.string.mix_on_home_detail))
            }
        }
        item(key = "mix-now") {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, end = Immersive.Gutter), verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(if (now == null) stringResource(R.string.mix_reading) else mixCount(now.songs.size), modifier = Modifier.weight(1f))
                if (now != null && now.songs.isNotEmpty()) MixPlayButton(shownName) { player.playMix(now, now.songs.first()) }
            }
        }
        if (now != null && now.songs.isEmpty()) item(key = "mix-none") { MixEmptyNote() }
        items(now?.songs.orEmpty(), key = { it.url }, contentType = { "song" }) { song ->
            ImmersiveSongRow(song = song, playing = false, onClick = { now?.let { player.playMix(it, song) } }, onMore = null, showDuration = true)
        }
        if (existing != null) item(key = "mix-delete") {
            Box(
                Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = 48.dp).immersiveClickable(onClick = { deleting = true }),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.mix_delete), style = Immersive.Body.copy(color = Immersive.Destructive)) }
        }
    }

    val part = asking
    if (part != null && draft != null) MixPartSheet(part, draft, onDismiss = { asking = null }) { edit(it) }
    if (deleting && existing != null) MixDialog(
        title = stringResource(R.string.mix_delete_title, existing.name), text = stringResource(R.string.mix_delete_detail),
        confirm = stringResource(R.string.mix_delete), dismiss = stringResource(R.string.add_to_playlist_button_cancel),
        onDismiss = { deleting = false },
    ) {
        deleting = false
        LivingMixes.delete(existing.id)
        HomeArrangementPref.set(context, HomeArrangementPref.current.without(existing.shelfKey))
        navController.navigateUp()
    }
    if (leaving) MixDialog(
        title = stringResource(R.string.mix_leave_title), text = stringResource(R.string.mix_leave_detail),
        confirm = stringResource(R.string.mix_save), dismiss = stringResource(R.string.mix_leave),
        onDismiss = { leaving = false }, onRefuse = { leaving = false; navController.navigateUp() },
    ) { leaving = false; save() }
}

private fun takeSeed(): LivingMix = (mixSeed ?: LivingMix("", "")).also { mixSeed = null }
/** A new mix gets its id here, before it is saved: the day's draw shown is then the one that is kept. */
private fun encodeDraft(mix: LivingMix): String =
    LivingMixes.encode(listOf(mix.copy(id = mix.id.ifBlank { java.util.UUID.randomUUID().toString() })))
private fun decodeDraft(text: String): LivingMix? = runCatching { LivingMixes.decode(text).firstOrNull() }.getOrNull()

/** The mix's name, written where a page has its title. */
@Composable
private fun MixNameField(name: String, onName: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.mix_name)
    // The field's own text: the draft follows it, and must not hand an older one back mid-word.
    var typed by remember { mutableStateOf(name) }
    Box(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(top = 6.dp)
        .immersiveGlassPlate(Immersive.Button, Immersive.FieldFill).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (typed.isEmpty()) Text(label, style = Immersive.Title.copy(color = Immersive.TextTertiary))
        BasicTextField(
            value = typed,
            onValueChange = { typed = it.take(60); onName(typed) },
            singleLine = true,
            textStyle = Immersive.Title,
            cursorBrush = SolidColor(Immersive.Accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

/** One line of the rule: a quiet word saying what it is, and the choice in the page's largest type. */
@Composable
private fun RuleLine(label: String, value: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().immersiveClickable(onClick = onClick, pressedScale = .985f)
            .padding(horizontal = Immersive.Gutter, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(label, style = Immersive.Caption)
        Text(value, style = Immersive.Title.copy(color = Immersive.AccentInk), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun mixLimit(limit: Int): String =
    androidx.compose.ui.res.pluralStringResource(R.plurals.mix_limit, limit, limit)

/** Why a rule gives nothing: the library still being read, nothing on the phone yet, or no match. */
@Composable
private fun MixEmptyNote() {
    val status by AskLibrary.status.collectAsState()
    Text(
        stringResource(when {
            status.running -> R.string.ask_library_index_reading
            status.songs == 0 -> R.string.ask_library_index_empty
            else -> R.string.mix_none
        }),
        style = Immersive.Body.copy(color = Immersive.TextSecondary),
        modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 8.dp),
    )
}

@Composable
private fun MixPartSheet(part: MixPart, mix: LivingMix, onDismiss: () -> Unit, onChange: (LivingMix) -> Unit) {
    val choose: (LivingMix) -> Unit = { onChange(it); onDismiss() }
    ImmersiveSheet(onDismiss = onDismiss, imageUrl = null) {
        when (part) {
            MixPart.SOURCE -> {
                ImmersiveSheetTitle(stringResource(R.string.mix_line_from), subtitle = stringResource(R.string.mix_source_note))
                MixSource.entries.forEach { source ->
                    ImmersiveSheetOption(stringResource(source.labelRes), mix.source == source) { choose(mix.copy(source = source)) }
                }
            }
            MixPart.FILTER -> {
                ImmersiveSheetTitle(stringResource(R.string.mix_line_only))
                MixFilter.entries.forEach { filter ->
                    ImmersiveSheetOption(stringResource(filter.labelRes), mix.words.trim() == filter.words) { choose(mix.copy(words = filter.words)) }
                }
                OwnWords(mix.words.takeIf { w -> MixFilter.entries.none { it.words == w.trim() } }.orEmpty()) { choose(mix.copy(words = it)) }
            }
            MixPart.SORT -> {
                ImmersiveSheetTitle(stringResource(R.string.mix_line_order))
                MixSort.entries.forEach { sort ->
                    ImmersiveSheetOption(stringResource(sort.labelRes), mix.sort == sort) { choose(mix.copy(sort = sort)) }
                }
            }
            MixPart.LIMIT -> {
                ImmersiveSheetTitle(stringResource(R.string.mix_line_limit))
                MixRules.LIMITS.forEach { limit ->
                    ImmersiveSheetOption(mixLimit(limit), mix.limit == limit) { choose(mix.copy(limit = limit)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** A filter in the person's own words, read as "Ask your library" reads a question, and read back. */
@Composable
private fun OwnWords(initial: String, onUse: (String) -> Unit) {
    var words by rememberSaveable { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.mix_own_words), style = Immersive.Caption)
        ImmersiveSearchField(
            query = words, onQueryChange = { words = it }, onSubmit = { if (words.isNotBlank()) onUse(words.trim()) },
            placeholder = stringResource(R.string.mix_own_words_hint),
        )
        if (words.isNotBlank()) {
            Text(stringResource(R.string.ask_library_understood, mixFilterLabel(words)), style = Immersive.Caption)
            ImmersiveButton(stringResource(R.string.mix_use_words), onClick = { onUse(words.trim()) }, filled = true, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MixDialog(
    title: String, text: String, confirm: String, dismiss: String,
    onDismiss: () -> Unit, onRefuse: () -> Unit = onDismiss, onConfirm: () -> Unit,
) {
    ImmersiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = Immersive.Headline) },
        text = { Text(text, style = Immersive.Body.copy(color = Immersive.TextSecondary)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, style = Immersive.BodyStrong.copy(color = Immersive.AccentInk)) } },
        dismissButton = { TextButton(onClick = onRefuse) { Text(dismiss, style = Immersive.BodyStrong) } },
    )
}
