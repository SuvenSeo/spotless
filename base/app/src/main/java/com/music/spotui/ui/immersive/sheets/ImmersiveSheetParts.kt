package com.music.spotui.ui.immersive.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.lerp
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable

/** One of the round actions at the head of an option sheet. [on] fills its disc with the sheet's accent. */
internal class ImmersiveQuickAction(
    val icon: ImageVector,
    val label: String,
    val on: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * The things done most, first: up to four round actions side by side, a word under each. Glass
 * plates, not glass of their own: the sheet they stand on is what refracts the page.
 */
@Composable
internal fun ImmersiveSheetQuickActions(actions: List<ImmersiveQuickAction>, modifier: Modifier = Modifier) {
    val accent = LocalImmersiveSheetAccent.current
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        actions.forEach { action ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .alpha(if (action.enabled) 1f else 0.4f)
                    .immersiveClickable(onClick = action.onClick, enabled = action.enabled, pressedScale = 0.94f)
                    .padding(vertical = 4.dp),
            ) {
                val disc = Modifier.size(52.dp)
                Box(
                    if (action.on) disc.glassRim(CircleShape).clip(CircleShape).drawBehind { drawRect(accent.value) }
                    else disc.immersiveGlassPlate(CircleShape, Immersive.PressedFill),
                    contentAlignment = Alignment.Center,
                ) {
                    val glyph = if (!action.on) Immersive.Text else if (accent.value.luminance() > .18f) Color.Black else Color.White
                    Icon(action.icon, contentDescription = null, tint = glyph, modifier = Modifier.size(23.dp))
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    action.label,
                    style = Immersive.Caption.copy(color = Immersive.Text, fontWeight = FontWeight.Medium),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val SheetGroupShape = RoundedCornerShape(20.dp)

/**
 * The body of a group's plate: the look's own glass ground a shade raised, so over a bright page it
 * holds the words as well as the sheet does, and over a dark one it still lifts off it.
 */
private fun sheetGroupFill(): Color =
    if (Immersive.light) Color.White.copy(alpha = 0.50f)
    else lerp(Immersive.GlassGround, Color.White, 0.10f).copy(alpha = 0.50f)

/** A run of rows that belong together, on one glass plate under a quiet [title]. */
@Composable
internal fun ImmersiveSheetGroup(title: String?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) Text(
            title,
            style = Immersive.Caption.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 10.dp, bottom = 6.dp).semantics { heading() },
        ) else Spacer(Modifier.height(6.dp))
        Column(
            Modifier.padding(horizontal = 12.dp).fillMaxWidth().immersiveGlassPlate(SheetGroupShape, sheetGroupFill()),
        ) { content() }
        Spacer(Modifier.height(4.dp))
    }
}
