package com.music.spotui.ui.immersive.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface

/** The corners of an Immersive dialog. */
val ImmersiveDialogShape = RoundedCornerShape(32.dp)

/**
 * An alert on glass, laid out as Apple's: the title and message from the left, and the buttons side
 * by side as capsules that fill the width, the dismissing one first. The same slots as Material's
 * AlertDialog, on the shared `immersiveGlassSurface` (as the sheets) instead of an opaque fill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    BasicAlertDialog(onDismissRequest = onDismissRequest) {
        Column(
            Modifier.widthIn(min = 280.dp, max = 320.dp)
                .semantics { paneTitle = "Dialog" }
                .immersiveGlassSurface(ImmersiveDialogShape, thick = true)
                .padding(top = 22.dp, start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                if (icon != null) CompositionLocalProvider(LocalContentColor provides Immersive.Text) {
                    Box(Modifier.padding(bottom = 12.dp)) { icon() }
                }
                if (title != null) CompositionLocalProvider(LocalContentColor provides Immersive.Text) {
                    ProvideTextStyle(Immersive.Headline.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)) { title() }
                }
                if (text != null) CompositionLocalProvider(LocalContentColor provides Immersive.TextSecondary) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        Box(Modifier.padding(top = if (title != null) 8.dp else 0.dp)) { text() }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dismissButton != null) DialogCapsule(Modifier.weight(1f), dismissButton)
                DialogCapsule(Modifier.weight(1f), confirmButton)
            }
        }
    }
}

/** A dialog's button in the faint capsule Apple's alerts put theirs in, the whole of it pressable. */
@Composable
private fun DialogCapsule(modifier: Modifier, button: @Composable () -> Unit) {
    Box(
        modifier.background(Immersive.Text.copy(alpha = 0.08f), RoundedCornerShape(percent = 50)),
        contentAlignment = Alignment.Center,
        propagateMinConstraints = true,
    ) { button() }
}
