package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import app.myspoti.extensions.UiStyle
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.SupportReminder
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.HomeSubChips
import com.music.spotui.data.entity.withLikedFirst
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.data.preferences.AppFontPref
import com.music.spotui.extensions.ExtensionLook
import com.music.spotui.ui.components.pressHint
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersivePlayingBars
import com.music.spotui.ui.immersive.components.ImmersiveShelfRow
import com.music.spotui.ui.immersive.components.PaperStrip
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.dimmedUnderWords
import com.music.spotui.ui.immersive.components.paperStripWidth
import com.music.spotui.ui.immersive.components.saidAway
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.immersive.motion.ImmersiveHomeAlbumCover
import com.music.spotui.ui.immersive.motion.rememberImmersiveHomeAlbumCover
import com.music.spotui.ui.immersive.motion.rememberImmersiveHomeCover
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.theme.SpotlessBodyFont
import com.music.spotui.ui.theme.families

/** The Spotless brand green: Home's own colour, and the brand's surfaces (the updater, the welcome). */
internal val SpotlessHomeGreen = Color(0xFF02E351)
private val SpotlessHomeInk = Color(0xFF092517)

/** Whether an accent was chosen in Settings, or a theme brings one: Home then follows it like every page. */
private val accentIsChosen: Boolean
    get() = SupportReminder.immersiveAccentChosen || ExtensionLook.color(UiStyle.ACCENT, light = Immersive.light) != null

/** Home is Spotless green, in Cal Sans, until an accent or an app font is chosen in Settings. */
internal val HomeAccent: Color get() = if (accentIsChosen) Immersive.Accent else SpotlessHomeGreen
internal val HomeOnAccent: Color get() = if (accentIsChosen) Immersive.OnAccent else SpotlessHomeInk
internal val HomeTextFont get() = if (AppFontPref.isPicked) Immersive.Body.fontFamily else SpotlessBodyFont
internal val HomeDisplayFont get() = if (AppFontPref.isPicked) Immersive.Title.fontFamily else families(AppFont.CAL_SANS).display
internal fun TextStyle.homeText() = copy(fontFamily = HomeTextFont)
internal fun TextStyle.homeDisplay() = copy(fontFamily = HomeDisplayFont)

/** Liked Songs is a music shortcut, so never inject it into Podcasts or Audiobooks. */
internal fun homeShortcuts(items: List<HomeItem>, likedName: String, facetParent: String): List<HomeItem> {
    if (facetParent.isNotEmpty() && facetParent != "music-chip") return items.take(6)
    // The default rail fits fewer tiles than the older grid. Pin the real tile before
    // truncating, preserving its artwork and the relative order of the other shortcuts.
    val (liked, others) = items.partition { it is HomeItem.Playlist && it.id == Api.HomeCache.LIKED_SONGS_ID }
    return if (liked.isEmpty()) items.withLikedFirst(likedName).take(6)
        else listOf(liked.first()) + others.take(5)
}

internal data class HomeHighlights(
    val front: List<HomeItem>,
    val albums: List<HomeItem.Album>,
    val remaining: List<HomeSection>,
    /** The keys of the shelves [front] and [albums] were made from, when they came from one. */
    val frontKey: String = "",
    val albumsKey: String = "",
)

/**
 * What an arranged Home asks of [homeHighlights]: which shelves Front Row and Albums for you were
 * made from ([front], [albums]), which ones have a place of their own and should keep it ([placed]),
 * and whether either row was put away.
 */
internal data class HighlightRule(
    val front: String = "",
    val albums: String = "",
    val placed: Set<String> = emptySet(),
    val showFront: Boolean = true,
    val showAlbums: Boolean = true,
)

/**
 * Promote real feed entries without doing a second fetch or changing any item ID or artwork.
 * An artists-only feed stays an artist shelf; the podcasts facet never gets a synthetic album row.
 */
internal fun homeHighlights(sections: List<HomeSection>, rule: HighlightRule = HighlightRule()): HomeHighlights {
    // The shelf used before, else the first one without a place of its own.
    fun pick(known: String, fits: (Int) -> Boolean): Int? =
        sections.indices.firstOrNull { known.isNotEmpty() && sections[it].uri == known && fits(it) }
            ?: sections.indices.firstOrNull { sections[it].uri !in rule.placed && fits(it) }
    val leads: (Int) -> Boolean = { i -> sections[i].items.any { it !is HomeItem.Artist } }
    // Front Row always has something to show, if only the first shelf that will do.
    val lead = if (!rule.showFront) -1 else pick(rule.front, leads) ?: sections.indices.firstOrNull(leads) ?: -1
    val front = sections.getOrNull(lead)?.items.orEmpty().filterNot { it is HomeItem.Artist }
    val albumSection = if (!rule.showAlbums) -1 else pick(rule.albums) { i ->
        i != lead && sections[i].items.isNotEmpty() && sections[i].items.all { it is HomeItem.Album }
    } ?: -1
    // An album shelf with a place of its own keeps its albums.
    fun keepsAlbums(section: HomeSection) = section.uri in rule.placed && section.items.all { it is HomeItem.Album }
    fun HomeItem.Album.identity() = contextUri().ifEmpty { name + imageUrl }
    val frontAlbumIds = front.filterIsInstance<HomeItem.Album>().mapTo(hashSetOf()) { it.identity() }
    val albums = if (!rule.showAlbums) emptyList() else (sections.getOrNull(albumSection)?.items?.asSequence()
        ?: sections.asSequence().filterNot(::keepsAlbums).flatMap { it.items.asSequence() })
        .filterIsInstance<HomeItem.Album>()
        .distinctBy { it.identity() }
        .filterNot { it.identity() in frontAlbumIds }
        .take(12)
        .toList()
    val promoted = frontAlbumIds + albums.map { it.identity() }
    val remaining = sections.mapIndexedNotNull { index, section ->
        // Keep an oversized shelf's tail, not another copy of all twelve promoted
        // albums. Match by identity even when two feeds use different cover URLs.
        val rest = when {
            index == lead -> section.items.filterIsInstance<HomeItem.Artist>()
            index == albumSection || albumSection < 0 && !keepsAlbums(section) ->
                section.items.filterNot { it is HomeItem.Album && it.identity() in promoted }
            else -> section.items
        }
        if (rest.isEmpty()) null else if (rest.size == section.items.size) section else section.copy(items = rest)
    }
    return HomeHighlights(front, albums, remaining,
        sections.getOrNull(lead)?.uri.orEmpty(), sections.getOrNull(albumSection)?.uri.orEmpty())
}

@Composable
internal fun SpotlessHomeFacets(
    facet: String,
    labels: Map<String, String>,
    podcasts: Boolean,
    select: (String) -> Unit,
    homeGlass: Boolean,
    visible: () -> Float,
    modifier: Modifier = Modifier,
) {
    val parent = HomeSubChips.parentOf(facet) ?: facet
    val categories = listOfNotNull("", "music-chip", "podcasts-chip".takeIf { podcasts },
        "audiobooks-chip".takeIf { podcasts })
    Box(modifier.fillMaxWidth()) {
        // Same recorded page as the native bar, but the Home capsules own their individual rims.
        if (homeGlass) Box(Modifier.matchParentSize().graphicsLayer { alpha = visible() }
            .immersiveBrowsingChromeSurface(CircleShape))
        ImmersiveChipRow(horizontalPadding = 4.dp, verticalPadding = 3.dp) {
            categories.forEach { key ->
                SpotlessHomeFacet(
                    label = labels[key].orEmpty(),
                    active = if (key.isEmpty()) facet.isEmpty() else parent == key,
                    click = { if (key.isNotEmpty() || facet.isNotEmpty()) select(key) },
                )
            }
            HomeSubChips.byParent[parent].orEmpty().forEach { (key, label) ->
                SpotlessHomeFacet(label, facet == key) { select(key) }
            }
        }
    }
}

@Composable
private fun SpotlessHomeFacet(label: String, active: Boolean, click: () -> Unit) {
    val fluid = rememberFluidMotion()
    val tint = if (fluid) animateFloatAsState(if (active) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = 710f), label = "home facet") else null
    val accent = HomeAccent
    val onAccent = HomeOnAccent
    val selectedFill = remember(accent, onAccent) { Brush.verticalGradient(listOf(
        // The highlight only under dark words: white ones on it would wash out.
        if (onAccent == Color.White) accent else androidx.compose.ui.graphics.lerp(accent, Color.White, 0.44f),
        accent,
        androidx.compose.ui.graphics.lerp(accent, Color.Black, if (accent == SpotlessHomeGreen) 0.17f else 0.12f),
    )) }
    Box(
        Modifier.heightIn(min = 48.dp).semantics { selected = active }
            .immersiveClickable(role = Role.Button, onClick = click, pressedScale = if (fluid) .958f else .97f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            (if (tint != null) Modifier.frontRowGlass(CircleShape).drawWithContent {
                if (tint.value > 0f) drawRect(selectedFill, alpha = tint.value)
                drawContent()
            } else if (active) Modifier.clip(CircleShape).background(selectedFill)
                .border(1.dp, Color.White.copy(alpha = .44f), CircleShape)
            else Modifier.frontRowGlass(CircleShape))
                .heightIn(min = 35.dp).padding(horizontal = 13.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            val plain = Immersive.Text
            val selectedInk = if (active) onAccent else plain
            Text(label, style = Immersive.Caption.homeText().copy(
                color = selectedInk, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            ), color = ColorProducer {
                if (tint == null) selectedInk else if (tint.value >= .48f) onAccent else plain
            }, maxLines = 1)
        }
    }
}

@Composable
internal fun HomeBrandTitle(title: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.myspoti_brand_tile), contentDescription = null, modifier = Modifier.size(32.dp))
        // The title gives way to the marks on a narrow screen.
        Text(title, style = Immersive.Title.homeDisplay(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        com.music.spotui.ui.immersive.components.OfflineMark()
        com.music.spotui.ui.immersive.sheets.DontCountMark()
    }
}

@Composable
internal fun HomeShelf(
    title: String,
    gap: Dp = 10.dp,
    bottom: Dp = 22.dp,
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = bottom)) {
        Text(
            title,
            style = Immersive.Title.homeDisplay(),
            modifier = Modifier.padding(start = Immersive.Gutter, end = Immersive.Gutter, bottom = 10.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        ImmersiveShelfRow(horizontalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

/**
 * The cover of a Home card, whatever the card opens (an album, a playlist, an artist, a show), ready
 * to travel into that page. Hand the card's tap to [openHomeItem].
 */
@Composable
internal fun rememberHomeItemCover(
    item: HomeItem, corners: CoverCorners, round: Boolean = item is HomeItem.Artist,
): ImmersiveHomeAlbumCover? {
    val own = if (round) CoverCorners.Circle else corners
    return if (item is HomeItem.Album) rememberImmersiveHomeAlbumCover(item.id, item.imageUrl, own)
    else rememberImmersiveHomeCover(item.imageUrl, own)
}

/** Opens what a Home card shows, its [cover] going along when it opens a page. */
internal fun openHomeItem(navController: NavController, item: HomeItem, cover: ImmersiveHomeAlbumCover?) {
    when {
        cover == null -> onHomeItemClick(navController, item)
        item is HomeItem.Album ->
            cover.navigate(navController, albumRoute(item.name, item.artists.ifBlank { item.subtitle }, item.id))
        else -> cover.open { onHomeItemClick(navController, item) }
    }
}

@Composable
internal fun HomeShortcutRail(navController: NavController, shortcuts: List<HomeItem>, playing: State<String>) {
    BoxWithConstraints {
        val cell = ((maxWidth - Immersive.Gutter * 2 - 32.dp) / 5f).coerceIn(54.dp, 78.dp)
        val keys = remember(shortcuts) { homeItemKeys(shortcuts) }
        HomeShelf(stringResource(R.string.spotless_home_shortcuts), gap = 8.dp, bottom = 20.dp) {
            items(shortcuts.size, key = { keys[it] }, contentType = { shortcuts[it].cardKind() }) { index ->
                val item = shortcuts[index]
                val continuity = rememberHomeItemCover(item, CoverCorners(15.dp))
                val hint = remember(item) { { if (!DataSaver.active) prefetchHomeItem(item) } }
                val active = rememberHomeCardPlaying(item.contextUri(), playing).value
                val away = rememberAway(item)
                Column(
                    Modifier.width(cell).saidAway(away).pressHint(hint).immersiveClickable(onClick = {
                        openHomeItem(navController, item, continuity)
                    }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box {
                        ImmersiveCover(item.imageUrl,
                            Modifier.size(cell).dimmedArt(away).then(continuity?.artworkModifier() ?: Modifier),
                            // Artists are circles here as everywhere else.
                            if (item is HomeItem.Artist) CircleShape else RoundedCornerShape(15.dp),
                        )
                        if (active) ImmersivePlayingBars(Modifier.align(Alignment.Center))
                    }
                    Text(item.name,
                        style = Immersive.Caption.homeDisplay().copy(color = if (active) Immersive.inkOf(HomeAccent) else Immersive.Text),
                        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun HomeFrontRow(
    navController: NavController,
    picks: List<HomeItem>,
    session: FrontRowSession?,
    openSession: () -> Unit,
    toggleSession: () -> Unit,
    onSessionArtworkReady: () -> Unit,
    playingContext: State<String>,
) {
    BoxWithConstraints {
        val largeText = LocalDensity.current.fontScale > 1.25f
        val width = (maxWidth * .53f).coerceIn(if (largeText) 248.dp else 180.dp, 260.dp)
            .coerceAtMost((maxWidth - Immersive.Gutter * 2).coerceAtLeast(150.dp))
        val keys = remember(picks) { homeItemKeys(picks) }
        HomeShelf(stringResource(R.string.spotless_home_front_row)) {
            if (session != null) {
                item(key = "front-session", contentType = "front-session") {
                    HomePortraitCard(
                        title = session.title,
                        caption = session.artist,
                        badge = stringResource(R.string.immersive_front_row_continue),
                        cover = session.cover,
                        width = width,
                        onOpen = openSession,
                        onToggle = toggleSession,
                        sessionPlaying = session.playing,
                        pending = session.pending,
                        onArtworkReady = onSessionArtworkReady,
                    )
                }
            }
            items(picks.size, key = { "pick:${keys[it]}" }, contentType = { picks[it].cardKind() }) { index ->
                val pick = picks[index]
                val album = pick as? HomeItem.Album
                val continuity = rememberHomeItemCover(pick, CoverCorners(22.dp))
                val hint = remember(pick) { { if (!DataSaver.active) prefetchHomeItem(pick) } }
                val away = rememberAway(pick)
                HomePortraitCard(
                    title = pick.name,
                    caption = pick.cardSubtitle(),
                    badge = album?.artists?.takeIf { it.isNotBlank() },
                    cover = pick.imageUrl,
                    width = width,
                    onOpen = { openHomeItem(navController, pick, continuity) },
                    modifier = Modifier.saidAway(away).pressHint(hint),
                    artworkModifier = Modifier.dimmedUnderWords(away).then(continuity?.artworkModifier() ?: Modifier),
                    contextPlaying = rememberHomeCardPlaying(pick.contextUri(), playingContext).value,
                )
            }
        }
    }
}

@Composable
internal fun HomePortraitCard(
    title: String,
    caption: String,
    badge: String?,
    cover: String,
    width: Dp,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    onToggle: (() -> Unit)? = null,
    sessionPlaying: Boolean = false,
    pending: Boolean = false,
    contextPlaying: Boolean = false,
    onArtworkReady: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    val scrim = Immersive.Scrim
    val artworkInk = Immersive.OnArtwork
    Box(
        modifier.width(width).aspectRatio(.77f).clip(shape)
            .background(Immersive.Raised).border(1.dp, Immersive.GlassEdge, shape)
            .immersiveClickable(onClick = onOpen, enabled = !pending)
            .then(if (onToggle != null) Modifier.testTag("sonnet_front_row_continue") else Modifier),
    ) {
        if (onArtworkReady != null) FrontRowSharpArtwork(cover, onArtworkReady, Modifier.matchParentSize())
        else ImmersiveCover(cover, Modifier.fillMaxSize().then(artworkModifier), shape, border = false)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to scrim.copy(alpha = .25f), .42f to Color.Transparent,
            .63f to scrim.copy(alpha = .34f), 1f to scrim.copy(alpha = .95f),
        )))
        // The card's words start past the strip, which runs its whole height.
        val strip = if (badge.isNullOrBlank()) null else paperStripWidth(badge, width, width / .77f)
        if (!badge.isNullOrBlank()) {
            if (strip != null) PaperStrip(badge, strip) else Text(
                badge,
                style = Immersive.Caption.homeText().copy(color = Immersive.Text, fontWeight = FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                    .frontRowGlass(CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        if (contextPlaying) ImmersivePlayingBars(Modifier.align(Alignment.Center))
        val stacked = onToggle != null && (width < 210.dp || LocalDensity.current.fontScale > 1.25f)
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = strip ?: 0.dp).padding(12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (stacked && onToggle != null) Box(Modifier.align(Alignment.End)) {
                    HomeResumeButton(sessionPlaying, pending, onToggle)
                }
                Text(title, style = Immersive.Title.homeDisplay().copy(
                    color = artworkInk, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 29.sp,
                ), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (caption.isNotBlank()) Text(
                    caption, style = Immersive.Caption.homeText().copy(color = artworkInk),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!stacked && onToggle != null) HomeResumeButton(sessionPlaying, pending, onToggle)
        }
    }
}

@Composable
private fun HomeResumeButton(sessionPlaying: Boolean, pending: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier.size(48.dp).testTag("sonnet_front_row_toggle")
            .immersiveClickable(role = Role.Button, enabled = !pending, onClick = onToggle)
            .graphicsLayer { alpha = if (pending) .55f else 1f },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(37.dp).frontRowGlass(CircleShape, selected = true)
            .background(HomeAccent.copy(alpha = .96f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (sessionPlaying) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (sessionPlaying) R.string.immersive_front_row_open
                    else R.string.immersive_front_row_resume),
                tint = HomeOnAccent, modifier = Modifier.size(22.dp),
            )
        }
    }
}
