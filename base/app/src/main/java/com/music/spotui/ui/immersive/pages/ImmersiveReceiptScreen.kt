/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.Connection
import com.music.spotui.data.history.HistoryImporter
import com.music.spotui.data.history.Receipt
import com.music.spotui.data.history.ReceiptKind
import com.music.spotui.data.history.ReceiptMonth
import com.music.spotui.data.history.ReceiptSubject
import com.music.spotui.data.history.Receipts
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.screens.num
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** What the page reads: [receipt] is null when the record holds no play of it. */
private class ReceiptPage(val receipt: Receipt?)

/**
 * The receipt of one song, album or artist: when it was first played, how often, for how long and
 * month by month, out of the plays Spotless knows about, and the page says so.
 */
@Composable
internal fun ImmersiveReceiptScreen(navController: NavController, subject: ReceiptSubject, cover: String, albumId: String) {
    val changes by HistoryImporter.changes.collectAsState()
    val page by produceState<ReceiptPage?>(null, subject, albumId, changes) {
        value = withContext(Dispatchers.IO) {
            ReceiptPage(Receipts.of(ListenHistory.all(), withArtist(subject, albumId), System.currentTimeMillis()))
        }
    }
    ImmersivePage(title = stringResource(R.string.history_receipt_title), onBack = { navController.popBackStack() }) {
        item(key = "receipt:head") { Head(subject, cover) }
        val now = page
        if (now == null) {
            immersiveSongListSkeleton(count = 4, keyPrefix = "skeleton:receipt")
            return@ImmersivePage
        }
        val receipt = now.receipt
        if (receipt == null) {
            item(key = "receipt:none") { ImmersiveMessageState(stringResource(R.string.history_receipt_none)) }
            item(key = "receipt:scope") { Scope(R.string.history_receipt_scope) }
            return@ImmersivePage
        }
        immersiveGroup("receipt:figures") {
            row { Figure(R.string.history_receipt_plays, num(receipt.plays.toLong())) }
            row { Figure(R.string.history_receipt_minutes, num(receipt.minutes)) }
            row { Figure(R.string.history_receipt_first, dayOf(receipt.firstMs)) }
            row { Figure(R.string.history_receipt_last, dayOf(receipt.lastMs)) }
        }
        item(key = "receipt:months") {
            SectionHeader(stringResource(R.string.history_receipt_months), modifier = Modifier.padding(top = 12.dp))
            Months(receipt.months)
        }
        if (receipt.songs.isNotEmpty()) {
            item(key = "receipt:songs") { SectionHeader(stringResource(R.string.history_receipt_songs), modifier = Modifier.padding(top = 12.dp)) }
            receipt.songs.forEachIndexed { i, song ->
                item(key = "receipt:song:$i", contentType = "receipt:song") {
                    ReadOnlyRow(
                        title = song.name,
                        subtitle = listOf(song.subtitle, pluralStringResource(R.plurals.browse_plays, song.count, song.count))
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        cover = song.cover, round = false,
                    )
                }
            }
        }
        item(key = "receipt:scope") {
            Scope(if (receipt.withImported) R.string.history_receipt_scope_imported else R.string.history_receipt_scope)
        }
    }
}

/**
 * A card's menu knows an album's name but not whose it is, and many albums share a name: the
 * artist is asked of Spotify then. Without an answer the name alone has to do.
 */
private suspend fun withArtist(subject: ReceiptSubject, albumId: String): ReceiptSubject {
    if (subject.kind != ReceiptKind.ALBUM || subject.artist.isNotBlank() || albumId.isBlank() || Connection.offline) return subject
    return try {
        val album = withTimeoutOrNull(ARTIST_WAIT_MS) { MyspotiRuntime.api.catalog.album("spotify:album:$albumId") }
        subject.copy(artist = album?.artists?.firstOrNull()?.name.orEmpty())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        subject
    }
}

private const val ARTIST_WAIT_MS = 4_000L

@Composable
private fun Head(subject: ReceiptSubject, cover: String) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Immersive.Gutter, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ImmersiveCover(cover, Modifier.size(84.dp), if (subject.kind == ReceiptKind.ARTIST) CircleShape else Immersive.CoverMedium)
        Column(Modifier.weight(1f)) {
            Text(subject.name, style = Immersive.Title, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (subject.artist.isNotBlank()) Text(subject.artist, style = Immersive.Subhead, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Figure(label: Int, value: String) = ImmersiveGroupRow(
    title = stringResource(label), trailing = { Text(value, style = Immersive.BodyStrong) },
)

/** The one line every receipt carries: what it counted. */
@Composable
private fun Scope(text: Int) = Text(
    stringResource(text), style = Immersive.Caption.copy(color = Immersive.TextTertiary),
    modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(top = 22.dp, bottom = 8.dp),
)

private val BarRoom = 120.dp

/** A bar for every month since the first play, the newest at the end and in view; older ones scroll in. */
@Composable
private fun Months(months: List<ReceiptMonth>) {
    val most = remember(months) { months.maxOf { it.plays }.coerceAtLeast(1) }
    val names = remember { SimpleDateFormat("LLL", Locale.getDefault()) to SimpleDateFormat("LLLL yyyy", Locale.getDefault()) }
    LazyRow(
        state = rememberLazyListState(initialFirstVisibleItemIndex = (months.size - 6).coerceAtLeast(0)),
        contentPadding = PaddingValues(horizontal = Immersive.Gutter),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(months, key = { _, m -> m.startMs }) { i, month ->
            val date = Date(month.startMs)
            val calendar = Calendar.getInstance().apply { time = date }
            val plays = pluralStringResource(R.plurals.browse_plays, month.plays, month.plays)
            val spoken = stringResource(R.string.history_receipt_bar, names.second.format(date), plays)
            Column(
                Modifier.widthIn(min = 40.dp).clearAndSetSemantics { contentDescription = spoken },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.height(BarRoom), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // A month without a play keeps a hairline, so the gaps between the bars can be read.
                    Box(
                        Modifier.width(24.dp).height(if (month.plays == 0) 2.dp else (BarRoom * (month.plays.toFloat() / most)).coerceAtLeast(6.dp))
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (month.plays == 0) Immersive.Separator else Immersive.Accent),
                    )
                }
                Text(if (month.plays > 0) num(month.plays.toLong()) else " ", style = Immersive.Caption.copy(color = Immersive.Text), modifier = Modifier.padding(top = 6.dp))
                Text(names.first.format(date), style = Immersive.Caption, maxLines = 1, textAlign = TextAlign.Center)
                // The year stands under its January, and under the first bar.
                Text(
                    if (i == 0 || calendar.get(Calendar.MONTH) == Calendar.JANUARY) calendar.get(Calendar.YEAR).toString() else " ",
                    style = Immersive.Caption.copy(color = Immersive.TextTertiary), maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun dayOf(ms: Long): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(ms) { android.text.format.DateFormat.getMediumDateFormat(context).format(Date(ms)) }
}
