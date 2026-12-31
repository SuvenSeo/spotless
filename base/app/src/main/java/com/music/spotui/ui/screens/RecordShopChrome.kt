package com.music.spotui.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.glassGroundOf
import com.music.spotui.ui.immersive.shell.glassIsSolid
import com.music.spotui.ui.navigation.isImmersive

internal val RecordShopWhite = Color(0xFFF6F5F0)
private val RecordShopTeal = Color(0xFF082229)

@Composable
internal fun RecordShopPage() = if (isImmersive()) Immersive.Page else if (Immersive.light) Color(0xFFF5F4F2) else Color.Black

@Composable
internal fun RecordShopInk() = if (isImmersive()) Immersive.Text else if (Immersive.light) Color(0xFF101918) else RecordShopWhite

@Composable
internal fun RecordShopMuted() = if (isImmersive()) Immersive.TextSecondary else if (Immersive.light) Color(0xFF465651) else Color(0xFFB4B9B6)

@Composable
internal fun RecordShopAccent(darkSleeve: Boolean = false) =
    if (isImmersive()) (if (darkSleeve) Immersive.Accent else Immersive.AccentInk)
    else if (darkSleeve || !Immersive.light) Color(0xFF00D66A) else Color(0xFF006741)

@Composable
internal fun RecordShopToolbar(
    title: String,
    darkSleeve: Boolean,
    onBack: (() -> Unit)?,
    onSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    searchActive: Boolean = false,
) {
    val ink = if (darkSleeve) RecordShopWhite else RecordShopInk()
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            RecordShopRoundControl(stringResource(R.string.accessibility_navigate_back), darkSleeve, onBack) {
                // The same chevron as every other Immersive page.
                Icon(if (isImmersive()) Icons.AutoMirrored.Rounded.KeyboardArrowLeft else Icons.AutoMirrored.Rounded.ArrowBack,
                    null, modifier = Modifier.size(if (isImmersive()) 28.dp else 21.dp), tint = ink)
            }
            Spacer(Modifier.width(10.dp))
        } else {
            Spacer(Modifier.width(6.dp))
        }
        Text(title, color = ink, style = if (isImmersive()) Immersive.Title else Immersive.Title.copy(fontSize = 27.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() })
        if (onSearch != null) {
            Spacer(Modifier.width(8.dp))
            RecordShopRoundControl(stringResource(if (searchActive) R.string.curated_marketplace_close_search
                else R.string.curated_marketplace_search), darkSleeve, onSearch) {
                Icon(if (searchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                    null, modifier = Modifier.size(22.dp), tint = ink)
            }
        }
    }
}

@Composable
private fun RecordShopRoundControl(
    description: String,
    darkSleeve: Boolean,
    action: () -> Unit,
    content: @Composable () -> Unit,
) {
    val light = Immersive.light && !darkSleeve
    val shared = isImmersive()
    val base = when {
        shared -> glassGroundOf(Immersive.Raised, light)
        light -> Color(0xFFDDE6E1)
        else -> Color(0xFF112629)
    }
    val solid = if (shared) glassIsSolid() else TransparencyPref.current == Transparency.SOLID
    IconButton(onClick = action, modifier = Modifier.size(48.dp).background(
        base.copy(alpha = if (solid) 1f else if (shared) .84f else .72f), CircleShape,
    ).border(BorderStroke(1.dp, if (shared && light) Immersive.GlassEdge else if (light) Color(0xFFB6C4BE) else Color.White.copy(alpha = .19f)), CircleShape)
        .semantics { this.contentDescription = description }) {
        content()
    }
}

@Composable
internal fun RecordShopTabs(installed: Boolean, darkSleeve: Boolean, browse: () -> Unit, showInstalled: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).selectableGroup().testTag("curatedMarketTabs"),
        horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
        RecordShopTab(stringResource(R.string.curated_tab), !installed, darkSleeve,
            "curated-section:Discover", browse)
        RecordShopTab(stringResource(R.string.curated_filter_installed), installed, darkSleeve,
            "curated-section:Installed", showInstalled)
    }
}

@Composable
internal fun RecordShopTab(title: String, active: Boolean, darkSleeve: Boolean, tag: String, chosen: () -> Unit) {
    val ink = if (darkSleeve) RecordShopWhite else RecordShopInk()
    val quiet = if (darkSleeve) Color(0xFFD0D8D3) else RecordShopMuted()
    Column(Modifier.heightIn(min = 48.dp).testTag(tag).selectable(selected = active, role = Role.Tab, onClick = chosen),
        verticalArrangement = Arrangement.Center) {
        Text(title, color = if (active) ink else quiet, style = Immersive.BodyStrong)
        Spacer(Modifier.height(5.dp))
        Box(Modifier.height(3.dp).width(28.dp).background(
            if (active) RecordShopAccent(darkSleeve) else Color.Transparent, CircleShape,
        ))
    }
}

@Composable
internal fun RecordShopArtwork(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.curated_record_shop_sleeve), contentDescription = null,
        modifier = modifier, contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
}

/** Edge-to-edge sleeve, with an opaque final band that exactly matches the following page. */
@Composable
internal fun RecordShopCover(
    page: Color,
    strength: Float = 1f,
    content: @Composable BoxScope.() -> Unit,
) {
    val scaled = LocalDensity.current.fontScale > 1.25f
    Box(Modifier.fillMaxWidth().clipToBounds().background(RecordShopTeal).testTag("curatedRecordCover")) {
        RecordShopArtwork(Modifier.matchParentSize())
        val dark = Color(0xFF041719)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to dark.copy(alpha = .63f * strength), .53f to dark.copy(alpha = .45f * strength),
            1f to dark.copy(alpha = (if (scaled) .68f else .08f) * strength),
        )))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to dark.copy(alpha = .47f), .61f to Color.Transparent,
            .78f to dark.copy(alpha = .32f), .89f to page.copy(alpha = .36f), .97f to page, 1f to page,
        )))
        content()
    }
}

@Composable
internal fun RecordShopPreviewButton(onClick: () -> Unit, tag: String) {
    val ink = Color(0xFF071513)
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(
        containerColor = RecordShopWhite, contentColor = ink,
    ), modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) {
        // The immersive text style supplies its own color; keep the cream pill's own contrast.
        Text(stringResource(R.string.curated_preview_short), color = ink, style = Immersive.BodyStrong,
            modifier = Modifier.testTag("$tag:label"))
    }
}
