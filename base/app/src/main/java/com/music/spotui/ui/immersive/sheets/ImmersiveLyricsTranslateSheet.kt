/*
 * Myspoti, 2026-12: the lyrics' translation, romanisation and language as one sheet, the way
 * Apple Music's "Translate & Pronounce" gathers them. It writes the same preferences the round
 * toggles over the lyrics write (the lyrics' own translation state in LyricsViewModel,
 * LyricsRomanizationPref and the chosen translation language), so nothing new is stored and both
 * roads stay in step.
 */
package com.music.spotui.ui.immersive.sheets

import com.music.spotui.ui.immersive.components.ImmersiveGlassSwitch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.music.spotui.data.AppLanguage
import com.music.spotui.data.preferences.LyricsRomanizationPref
import com.music.spotui.data.preferences.getLyricTranslateLang
import com.music.spotui.data.preferences.setLyricTranslateLang
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.viewmodel.LyricsViewModel
import java.util.Locale

/**
 * "Hide the original line" of the translate sheet: the lyrics panel draws the translation in
 * place of the line it came from, which is what makes a translated song readable at the same size
 * as the original. A way of reading, not a setting, so it lives for the session only — like the
 * meaning sheet's own original/translated switch — and both looks' prefs are untouched.
 */
object LyricsTranslateDisplay {
    var hideOriginal by mutableStateOf(false)
}

/**
 * The lyrics' one sheet: the translation, the romanisation, the original line and the language it
 * all speaks. The translation is the same switch the round button over the lyrics moves (the
 * lyrics' model), the romanisation the same preference both looks' settings write, and the
 * language the one Settings > Lyrics picks — nothing here is stored anywhere new.
 */
@Composable
fun ImmersiveLyricsTranslateSheet(
    lyrics: Lyrics,
    sourceLanguage: String?,
    coverUrl: String?,
    onDismiss: () -> Unit,
    vm: LyricsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    val loaded = (state as? LyricsViewModel.State.Loaded)?.takeIf { it.lyrics == lyrics }
    // The language the sheet offers, as the app names it ("Automatic" is the phone's).
    var chosen by remember { mutableStateOf(getLyricTranslateLang(context)) }
    val target = chosen.ifBlank { java.util.Locale.getDefault().language.ifBlank { "en" } }
    var picking by remember { mutableStateOf(false) }

    ImmersiveSheet(onDismiss = onDismiss, imageUrl = coverUrl) {
        if (!picking) {
            ImmersiveSheetTitle(stringResource(R.string.immersive_lyrics_translate_title))
            TranslateSwitchRow(
                label = stringResource(R.string.immersive_lyrics_show_translation),
                checked = loaded?.showTranslation == true,
                // Nothing to ask for when the words are already in that language.
                enabled = loaded != null && (!LyricsViewModel.sameLanguage(sourceLanguage, target) || loaded.showTranslation),
                detail = stringResource(R.string.lyrics_meaning_translating).takeIf { loaded?.translating == true },
            ) { vm.toggleTranslation(target) }
            val romanizable = lyrics.hasRomanization
            TranslateSwitchRow(
                label = stringResource(R.string.lyrics_romanization),
                checked = romanizable && LyricsRomanizationPref.on,
                enabled = romanizable,
                detail = if (romanizable) null else stringResource(R.string.immersive_lyrics_no_romanization),
            ) { LyricsRomanizationPref.set(context, !LyricsRomanizationPref.on) }
            TranslateSwitchRow(
                label = stringResource(R.string.immersive_lyrics_hide_original),
                checked = LyricsTranslateDisplay.hideOriginal,
                // Only meaningful with a translation under the line.
                enabled = loaded?.showTranslation == true,
            ) { LyricsTranslateDisplay.hideOriginal = !LyricsTranslateDisplay.hideOriginal }
            ImmersiveSheetDivider()
            ImmersiveSheetRow(
                icon = Icons.Rounded.Language,
                label = stringResource(R.string.lyrics_translation_title),
                value = languageLabel(chosen),
                enabled = loaded != null,
            ) { picking = true }
        } else {
            ImmersiveSheetRow(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                label = stringResource(R.string.lyrics_translation_title),
            ) { picking = false }
            ImmersiveSheetDivider()
            Column(Modifier.fillMaxWidth()) {
                AppLanguage.AVAILABLE.forEach { tag ->
                    ImmersiveSheetOption(
                        label = languageLabel(tag),
                        selected = tag == chosen,
                    ) {
                        val before = target
                        chosen = tag
                        setLyricTranslateLang(context, tag)
                        val after = tag.ifBlank { Locale.getDefault().language.ifBlank { "en" } }
                        // Shown in one language and asked for another: the model turns the old
                        // translation off, then fetches the new one and shows it. Choosing a
                        // language with the translation off only remembers it.
                        if (before != after && loaded?.showTranslation == true) {
                            vm.toggleTranslation(before)
                            vm.toggleTranslation(after)
                        }
                        picking = false
                    }
                }
            }
        }
    }
}

/** A language as the settings show it: "Automatic" for the phone's, else its own name. */
@Composable
private fun languageLabel(tag: String): String =
    if (tag.isBlank()) stringResource(R.string.language_auto) else AppLanguage.nativeName(tag)

/**
 * A switch of this sheet: the sheet's own row rhythm (22 dp, as the rows around it), the look's
 * switch, and the whole row a target. The switch is the sheet's accent while it is on, as a tick
 * is.
 */
@Composable
private fun TranslateSwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    detail: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    // The sheet's accent is a State: read where the switch paints it, so only this row follows its fade.
    val accent = LocalImmersiveSheetAccent.current
    val source = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, interactionSource = source, indication = LocalIndication.current, onValueChange = onCheckedChange)
            .heightIn(min = 52.dp)
            .padding(horizontal = 22.dp, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = Immersive.Body.copy(color = if (enabled) Immersive.Text else Immersive.TextTertiary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!detail.isNullOrBlank()) {
                Text(detail, style = Immersive.Caption.copy(color = Immersive.TextTertiary))
            }
        }
        Spacer(Modifier.width(12.dp))
        ImmersiveGlassSwitch(
            checked = checked,
            enabled = enabled,
            interactionSource = source,
            onDrag = onCheckedChange,
            onColor = { accent.value },
        )
    }
}
