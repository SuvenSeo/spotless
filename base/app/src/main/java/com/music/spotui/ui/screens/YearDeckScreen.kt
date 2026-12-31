package com.music.spotui.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.YearCard
import com.music.spotui.data.local.YearDeck
import com.music.spotui.data.local.Yearly
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.ui.components.YearCards
import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.pages.ImmersivePageFrame
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DAY_MS = 86_400_000L

/*
 * The page the cards are printed on: the paper, ink and ruling YearCards draws the cards in, so the
 * deck reads as one printed artifact rather than images dropped on a screen.
 */
private val Paper = Color(0xFFF2EFE9)
private val Ink = Color(0xFF14110F)
private val Rule = Color(0x1F14110F)
private val MarginRule = Color(0x2614110F)

/**
 * "Your year, actually": the year in review as the cards [YearCards.bitmap] prints, one per page.
 *
 * A card is an image, so both looks show the same sheet, each in its own frame. The deck is built off the main thread
 * (the history file and the download index are read for it), and so is every card.
 */
@Composable
fun YearDeckScreen(navController: NavController) {
    val loaded by rememberYearDeck()
    val deck = loaded?.getOrNull()
    // Too little in the year to call it one: the deck still opens, on its own first line.
    val partial = deck != null && !deck.eligible
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        TopBar(
            title = stringResource(if (partial) R.string.year_deck_partial_title else R.string.year_deck_title),
            detail = when {
                deck == null -> null
                partial -> stringResource(R.string.year_deck_partial, deck.listens, Yearly.MIN_LISTENS)
                else -> stringResource(R.string.year_deck_year_label, deck.year)
            },
            navController = navController,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loaded == null -> Word(stringResource(R.string.year_deck_printing))
                deck == null -> Word(stringResource(R.string.year_deck_failed))
                deck.listens == 0 || deck.cards.isEmpty() -> Word(stringResource(R.string.year_deck_empty_title), stringResource(R.string.year_deck_empty))
                else -> Cards(deck)
            }
        }
    }
}

/**
 * The deck in the Immersive look: the same printed sheet, on the page's own colour under the glass
 * bar, with the look's type and controls around it and the floating bars left clear.
 */
@Composable
internal fun ImmersiveYearDeckScreen(navController: NavController) {
    val loaded by rememberYearDeck()
    val deck = loaded?.getOrNull()
    val partial = deck != null && !deck.eligible
    val title = stringResource(if (partial) R.string.year_deck_partial_title else R.string.year_deck_title)
    ImmersivePageFrame {
        Column(
            Modifier.fillMaxSize().immersiveHazeSource()
                .padding(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
        ) {
            if (deck != null) Text(
                if (partial) stringResource(R.string.year_deck_partial, deck.listens, Yearly.MIN_LISTENS)
                else stringResource(R.string.year_deck_year_label, deck.year),
                style = Immersive.Subhead, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter),
            )
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    loaded == null -> ImmersiveMessageState(stringResource(R.string.year_deck_printing))
                    deck == null -> ImmersiveMessageState(stringResource(R.string.year_deck_failed))
                    deck.listens == 0 || deck.cards.isEmpty() -> ImmersiveMessageState(
                        stringResource(R.string.year_deck_empty_title) + "\n" + stringResource(R.string.year_deck_empty),
                    )
                    else -> Cards(deck) { page, share ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 6.dp),
                        ) {
                            Text(
                                stringResource(R.string.year_deck_counter, page + 1, deck.cards.size),
                                style = Immersive.Subhead, modifier = Modifier.weight(1f),
                            )
                            ImmersiveCircleButton(Icons.Filled.Share, stringResource(R.string.year_deck_share), onClick = share, size = 48.dp)
                        }
                    }
                }
            }
        }
        ImmersiveTopBar(title = title, collapse = { 1f }, onBack = { navController.popBackStack() })
    }
}

/** The deck, built off the main thread; null while it is. */
@Composable
private fun rememberYearDeck(): androidx.compose.runtime.State<Result<YearDeck>?> =
    produceState<Result<YearDeck>?>(null) {
        value = runCatching {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                val downloads = OfflineStore.tracks.values
                val owned = Yearly.Owned(
                    songs = downloads.size,
                    bytes = OfflineStore.totalBytes(),
                    oldestDays = downloads.minOfOrNull { it.addedAt }?.let { ((now - it) / DAY_MS).toInt() },
                )
                Yearly.build(ListenHistory.all(), yearNow(), now, owned)
            }
        }
    }

/** The page's own year: the deck is the one being lived, so a new year's deck starts empty. */
private fun yearNow(): Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)

@Composable
private fun TopBar(title: String, detail: String?, navController: NavController) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp, 8.dp, 16.dp, 8.dp)) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = stringResource(R.string.year_deck_close),
            tint = AppText,
            modifier = Modifier.wideClickable(horizontal = 8.dp, vertical = 10.dp) { navController.popBackStack() }.size(40.dp).padding(8.dp),
        )
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(title, color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, color = AppMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}

/** A sentence in the middle of the page: building, failed, or a year with nothing in it yet. */
@Composable
private fun BoxScope.Word(title: String, detail: String? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.align(Alignment.Center).padding(36.dp),
    ) {
        Text(title, color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (detail != null) {
            Text(detail, color = AppMuted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Cards(deck: YearDeck, foot: @Composable (page: Int, share: () -> Unit) -> Unit = { page, share -> CardsFoot(page, deck.cards.size, share) }) {
    val context = LocalContext.current
    val cards = deck.cards
    val pager = rememberPagerState(pageCount = { cards.size })
    // Drawn once per card and kept: a card is 1080x1920, about 8 MB of pixels, so the page in view
    // is held with its neighbours and nothing is drawn again on a recomposition. Drawing is off
    // the main thread, and the map is only written back on it.
    val drawn = remember(deck) { mutableStateMapOf<YearCard, Bitmap>() }
    LaunchedEffect(deck, pager.currentPage) {
        val keep = ((pager.currentPage - 1)..(pager.currentPage + 1)).mapNotNull { cards.getOrNull(it) }
        drawn.keys.filter { it !in keep }.forEach { drawn.remove(it) }
        for (card in keep) {
            if (card !in drawn) drawn[card] = withContext(Dispatchers.Default) { YearCards.bitmap(deck, card) }
        }
    }
    val share = {
        runCatching { YearCards.share(context, deck, cards[pager.currentPage]) }.onFailure {
            android.widget.Toast.makeText(context, context.getString(R.string.year_deck_share_failed), android.widget.Toast.LENGTH_SHORT).show()
        }
        Unit
    }
    Column(Modifier.fillMaxSize()) {
        // The sheet is a page of the card's own 9:16, never taller than the room it has.
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            LedgerSheet(Modifier.widthIn(max = 480.dp).aspectRatio(9f / 16f)) {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                    val bitmap = drawn[cards[page]]
                    if (bitmap == null) {
                        Text(stringResource(R.string.year_deck_printing), color = Ink.copy(alpha = 0.45f), fontSize = 13.sp,
                            modifier = Modifier.align(Alignment.Center))
                    } else {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.year_deck_card, page + 1, cards.size),
                            contentScale = ContentScale.Fit,
                            // Clear of the margin rule, as a page glued into the book.
                            modifier = Modifier.fillMaxSize().padding(start = 30.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
        foot(pager.currentPage, share)
    }
}

/** The Classic look's line under the sheet: which card, and Share. */
@Composable
private fun CardsFoot(page: Int, count: Int, share: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        Text(stringResource(R.string.year_deck_counter, page + 1, count), color = AppMuted, fontSize = 13.sp,
            modifier = Modifier.weight(1f))
        Icon(
            imageVector = Icons.Filled.Share,
            contentDescription = stringResource(R.string.year_deck_share),
            tint = AppText,
            modifier = Modifier.clip(CircleShape).clickable { share() }.size(40.dp).padding(8.dp),
        )
    }
}

/** The sheet the cards sit on, ruled like the statement they mean to be, with [content] printed over it. */
@Composable
private fun LedgerSheet(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    Box(modifier.shadow(10.dp, shape).clip(shape).background(Paper)) {
        Canvas(Modifier.fillMaxSize()) {
            val ruled = 26.dp.toPx()
            var y = ruled
            while (y < size.height) {
                drawLine(Rule, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += ruled
            }
            val margin = 34.dp.toPx()
            drawLine(MarginRule, Offset(margin, 0f), Offset(margin, size.height), strokeWidth = 1f)
        }
        content()
    }
}
