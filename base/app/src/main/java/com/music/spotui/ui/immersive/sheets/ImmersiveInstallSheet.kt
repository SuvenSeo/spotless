package com.music.spotui.ui.immersive.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import app.myspoti.extensions.Ask
import app.myspoti.extensions.Clash
import com.music.spotui.extensions.ExtensionStore
import com.music.spotui.extensions.InstallPlan
import com.music.spotui.extensions.actionIcon
import com.music.spotui.extensions.askLabel
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.screens.ClashChoices
import com.music.spotui.ui.screens.ExtIcon
import com.music.spotui.ui.screens.PendingInstall
import com.music.spotui.ui.screens.RiskBox
import com.music.spotui.ui.screens.TrustPill
import com.music.spotui.ui.screens.authorLine

/**
 * The Immersive look's install and update prompt for an extension, as a full sheet: who made it
 * and how much its listing vouches for it first, then what it may do (critical actions as red
 * cards with the author's reason), what it would collide with, the source and hash folded under
 * Details, the one tick, and Install at the foot where the thumb is. Same rules as the Classic
 * dialog (docs/extensions/API.md §4); only the layout differs.
 */
@Composable
internal fun ImmersiveInstallSheet(
    p: PendingInstall,
    asks: List<Ask>,
    newKeys: Set<String>,
    silentUpdate: Boolean,
    clashes: List<Clash>,
    keepNew: MutableMap<Clash, Boolean>,
    askRisk: Boolean,
    risk: Boolean,
    onRisk: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val m = p.pkg.manifest
    val plan = p.plan
    ImmersiveSheet(onDismiss = onDismiss, maxHeightFraction = 0.92f, scrollable = false) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            // Who made it, before anything it asks.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                ExtIcon(m.id, m.name, null, p.pkg.icon, 56.dp)
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(
                        stringResource(if (plan is InstallPlan.Fresh) R.string.extensions_prompt_title_install else R.string.extensions_prompt_title_update, m.name),
                        style = Immersive.Headline, color = Immersive.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        stringResource(R.string.immersive_install_by, authorLine(m.author, p.origin?.repo)),
                        style = Immersive.Subhead, color = Immersive.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                TrustPill(ExtensionStore.trustOfSource(p.source, m.id))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ext_trust_note), style = Immersive.Caption, color = Immersive.TextSecondary)
            }
            if (m.description.isNotBlank()) {
                Text(m.description, style = Immersive.Body, color = Immersive.Text, modifier = Modifier.padding(top = 12.dp))
            }
            if (plan is InstallPlan.Update && m.changelog.isNotBlank()) {
                SheetSection(R.string.extension_changelog)
                Text(m.changelog, style = Immersive.Subhead, color = Immersive.Text)
            }
            when {
                plan is InstallPlan.NotNewer -> Text(
                    stringResource(R.string.extensions_prompt_not_newer, plan.installed.version),
                    style = Immersive.Body, color = Immersive.Destructive, modifier = Modifier.padding(top = 14.dp),
                )
                silentUpdate -> Text(
                    stringResource(R.string.extensions_prompt_update_same_rights, (plan as InstallPlan.Update).from.version, m.version),
                    style = Immersive.Body, color = Immersive.Text, modifier = Modifier.padding(top = 14.dp),
                )
                else -> {
                    val critical = asks.filter { it.critical }
                    val others = asks.filterNot { it.critical }
                    if (critical.isNotEmpty()) {
                        SheetSection(R.string.immersive_install_critical)
                        Text(stringResource(R.string.immersive_install_critical_note), style = Immersive.Subhead, color = Immersive.TextSecondary)
                        critical.forEach { CriticalCard(it, new = it.key in newKeys) }
                    }
                    if (others.isNotEmpty()) {
                        SheetSection(R.string.actions_title)
                        others.forEach { AskLine(it, new = it.key in newKeys) }
                    }
                }
            }
            if (plan !is InstallPlan.NotNewer) ClashChoices(m.name, clashes, keepNew)
            Details(p)
            if (askRisk) RiskBox(risk, onRisk)
            Spacer(Modifier.size(12.dp))
        }
        // Install sits outside the scroll, so it is always in reach.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ImmersiveButton(text = stringResource(R.string.extensions_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
            if (plan !is InstallPlan.NotNewer) {
                ImmersiveButton(
                    text = stringResource(if (plan is InstallPlan.Fresh) R.string.extensions_install else R.string.extensions_update),
                    onClick = onInstall, filled = true, enabled = !askRisk || risk, modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.SheetSection(title: Int) {
    Text(
        stringResource(title), style = Immersive.BodyStrong, color = Immersive.Text,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** A critical action: a red card with its name, the author's reason and where it connects. */
@Composable
private fun CriticalCard(a: Ask, new: Boolean) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp)
            .background(Immersive.Destructive.copy(alpha = 0.12f), shape)
            .border(1.dp, Immersive.Destructive.copy(alpha = 0.45f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(actionIcon(a.action), contentDescription = null, tint = Immersive.Destructive, modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                stringResource(askLabel(a)) + if (new) "  ·  " + stringResource(R.string.extensions_prompt_new) else "",
                style = Immersive.BodyStrong, color = Immersive.Destructive,
            )
            Text(a.why.ifBlank { stringResource(R.string.action_no_why) }, style = Immersive.Subhead, color = Immersive.Text, modifier = Modifier.padding(top = 2.dp))
            if (a.hosts.isNotEmpty() && a.hosts != listOf("*")) {
                Text(a.hosts.joinToString(), style = Immersive.Caption, color = Immersive.TextSecondary, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Any other action: its icon, name and the author's reason, on one quiet line. */
@Composable
private fun AskLine(a: Ask, new: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(actionIcon(a.action), contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                stringResource(askLabel(a)) + if (new) "  ·  " + stringResource(R.string.extensions_prompt_new) else "",
                style = Immersive.Body, color = Immersive.Text,
            )
            Text(a.why.ifBlank { stringResource(R.string.action_no_why) }, style = Immersive.Caption, color = Immersive.TextSecondary)
            if (a.hosts.isNotEmpty() && a.hosts != listOf("*")) {
                Text(a.hosts.joinToString(), style = Immersive.Caption, color = Immersive.TextTertiary, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

/** Where the file came from, its version, id and hash: for whoever checks, folded by default. */
@Composable
private fun Details(p: PendingInstall) {
    var open by remember(p) { mutableStateOf(false) }
    val m = p.pkg.manifest
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp)
            .toggleable(open, role = Role.Button) { open = it }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.extension_details), style = Immersive.Subhead, color = Immersive.TextSecondary, modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = Immersive.TextSecondary)
    }
    if (open) {
        Text(stringResource(R.string.extensions_prompt_by, authorLine(m.author, p.origin?.repo), m.version, m.id), style = Immersive.Caption, color = Immersive.TextSecondary)
        Text(
            stringResource(R.string.extensions_prompt_source, if (p.source == "file") stringResource(R.string.extensions_prompt_source_file) else p.source),
            style = Immersive.Caption, color = Immersive.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            stringResource(R.string.extensions_prompt_sha, p.pkg.sha256.take(16) + "…"),
            style = Immersive.Caption, color = Immersive.TextSecondary, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 4.dp),
        )
    }
}
