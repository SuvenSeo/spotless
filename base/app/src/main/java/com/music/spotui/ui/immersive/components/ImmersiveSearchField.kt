/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/components/SearchField.kt at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import com.music.spotui.ui.look.rememberFluidMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.Immersive

/**
 * The search field of the Immersive look: a glass capsule with a magnifier that
 * doubles as the submit button, a hint that gives way to the typed text, and a clear button once
 * there is something to clear. Stateless: keep [query] in the caller (the Search view model).
 *
 * @param onSubmit the keyboard's search key, or a tap on the magnifier with a non-blank query.
 * @param focusRequester lets the host focus it (re-tapping the Search tab).
 * @param placeholder what the empty field says it is for.
 */
@Composable
fun ImmersiveSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    placeholder: String = stringResource(R.string.immersive_shell_search_hint),
    /** What stands at the end of the capsule while it is empty, such as a microphone. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val fluid = rememberFluidMotion()
    // Keep the focus target and observer stable if the system motion setting changes
    // during an edit. The rim redraws, not the text field or its IME, on each frame.
    val focus = remember { mutableStateOf(false) }
    val rim = if (fluid) {
        val opacity = animateFloatAsState(if (focus.value) 0.52f else 0f, tween(185), label = "searchFocus")
        val accent = Immersive.Accent
        Modifier.drawWithCache {
            val outline = CircleShape.createOutline(size, layoutDirection, this)
            val edge = Path().apply { addOutline(outline) }
            val stroke = Stroke(2f * 1.dp.toPx())
            onDrawWithContent {
                drawContent()
                val alpha = opacity.value
                if (alpha > 0f) clipPath(edge) {
                    drawOutline(outline, accent.copy(alpha = alpha), style = stroke)
                }
            }
        }
    } else Modifier
    // Both ways of saying "search this" do the same two things, so they are written once here.
    val submit = {
        onSubmit()
        if (fluid) keyboardController?.hide()
        focusManager.clearFocus()
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            // 48 dp at the default text size (the row does not grow as text is typed: the field
            // is single-line); a least height, so the phone's larger text sizes make it taller
            // instead of clipping the hint and the query (Dynamic Type).
            .heightIn(min = 48.dp)
            // Part of the page, not glass: a flat grey capsule, as iOS's search field.
            .clip(CircleShape)
            .background(Color(0xFF767680).copy(alpha = if (Immersive.light) 0.12f else 0.24f))
            .then(rim)
            // Asymmetric: the magnifier is a button and wants a real touch target, so it is given
            // the room by pulling the field's own start padding in.
            .padding(start = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = stringResource(R.string.immersive_shell_search_hint),
            tint = Immersive.TextSecondary,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(enabled = query.isNotBlank(), role = Role.Button, onClick = submit)
                .padding(6.dp),
        )
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = Immersive.Body.copy(color = Immersive.TextSecondary),
                    // A narrow field must cut the hint short, not wrap it out of the capsule.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = Immersive.Body,
                cursorBrush = SolidColor(Immersive.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focus.value = it.hasFocus }
                    .focusRequester(focusRequester),
            )
        }
        // Emptying the field is also how the recent searches are got back to: one tap.
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        onQueryChange("")
                        // Clearing is an edit, not a dismissal: leave the user ready to type.
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.immersive_shell_search_clear),
                    tint = Immersive.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else trailing?.invoke()
    }
}

/**
 * Keeps a sticky header under the page's top bar. A lazy list pins a sticky header at its own top
 * edge, not below its content padding, which put a scrolled search field behind the bar. Nothing
 * moves while the header is still in its place, nor where the list already keeps it clear.
 */
internal fun Modifier.pinnedBelowTopBar(list: LazyListState, key: Any): Modifier = graphicsLayer {
    val offset = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset ?: 0
    translationY = if (offset < 0) -offset.toFloat() else 0f
}
