/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.di.SongPlayer
import com.music.spotui.taste.TasteCode
import com.music.spotui.taste.TasteMatch
import com.music.spotui.taste.TasteResult
import com.music.spotui.taste.TasteSong
import com.music.spotui.taste.TasteSummary
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Taste match: two phones show each other a code and each works out the match by itself. The page
 * starts with the very list the code will hold, each line with a switch to leave it out; the code is
 * drawn only when asked for. Nothing is sent anywhere, and nothing scanned is kept.
 */
@Composable
internal fun ImmersiveTasteMatchScreen(navController: NavController) {
    val context = LocalContext.current
    val mine by produceState<TasteSummary?>(null) {
        value = withContext(Dispatchers.IO) { TasteCode.fromListens(ListenHistory.all()) }
    }
    var leftOut by remember { mutableStateOf(emptySet<String>()) }
    var showCode by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TasteResult?>(null) }
    val summary = mine
    val shared = remember(summary, leftOut) {
        summary?.let { all ->
            TasteSummary(all.artists.filter { artistKey(it) !in leftOut }, all.songs.filter { songKey(it) !in leftOut })
        } ?: TasteSummary()
    }
    fun flip(key: String, on: Boolean) { leftOut = if (on) leftOut - key else leftOut + key }

    ImmersivePage(title = stringResource(R.string.outside_taste_title), onBack = { navController.navigateUp() }) {
        val match = result
        if (match != null) tasteResult(match, onAgain = { result = null }) { song ->
            // The title in the code is only text from a stranger's phone: the song is looked up by its id.
            SongPlayer.playSong("spotify:track:${song.id}", context, alone = true)
        }
        if (summary != null && summary.isEmpty) {
            immersiveBlock("empty") { ImmersiveMessageState(stringResource(R.string.outside_taste_empty)) }
            return@ImmersivePage
        }
        immersiveBlock("actions") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.outside_taste_intro), style = Immersive.Subhead)
                ImmersiveButton(
                    stringResource(if (showCode) R.string.outside_taste_hide_code else R.string.outside_taste_show_code),
                    onClick = { showCode = !showCode }, modifier = Modifier.fillMaxWidth(), filled = !showCode, enabled = !shared.isEmpty,
                )
                ImmersiveButton(
                    stringResource(R.string.outside_taste_scan),
                    onClick = { scanTaste(context) { theirs -> summary?.let { result = TasteMatch.compare(it, theirs) } } },
                    modifier = Modifier.fillMaxWidth(), enabled = summary != null,
                )
                if (showCode && !shared.isEmpty) TasteQr(TasteCode.encode(shared))
            }
        }
        if (summary == null) return@ImmersivePage
        if (summary.artists.isNotEmpty()) immersiveGroup("artists", headerRes = R.string.outside_taste_artists,
            footerRes = if (summary.songs.isEmpty()) R.string.outside_taste_shared_footer else null) {
            summary.artists.forEach { artist ->
                row {
                    ImmersiveSwitchRow(artist, checked = artistKey(artist) !in leftOut, onChecked = { flip(artistKey(artist), it) })
                }
            }
        }
        if (summary.songs.isNotEmpty()) immersiveGroup("songs", headerRes = R.string.outside_taste_songs,
            footerRes = R.string.outside_taste_shared_footer) {
            summary.songs.forEach { song ->
                row {
                    ImmersiveSwitchRow(song.title, checked = songKey(song) !in leftOut, detail = song.artist,
                        onChecked = { flip(songKey(song), it) })
                }
            }
        }
    }
}

private fun artistKey(name: String) = "a$name"
private fun songKey(song: TasteSong) = "s${song.id}"

/** The match: the number, what it is made of, what both play and the swap. */
private fun androidx.compose.foundation.lazy.LazyListScope.tasteResult(
    match: TasteResult,
    onAgain: () -> Unit,
    onPlay: (TasteSong) -> Unit,
) {
    immersiveBlock("result") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.outside_taste_percent, match.percent), style = Immersive.LargeTitle)
            Text(stringResource(R.string.outside_taste_percent_detail), style = Immersive.Subhead)
        }
    }
    immersiveGroup("both", headerRes = R.string.outside_taste_both) {
        if (match.artists.isEmpty() && match.songs.isEmpty()) row { ImmersiveGroupRow(stringResource(R.string.outside_taste_none)) }
        match.artists.forEach { artist -> row { ImmersiveGroupRow(artist) } }
        match.songs.forEach { song -> row { ImmersiveGroupRow(song.title, detail = song.artist, onClick = { onPlay(song) }) } }
    }
    if (match.forMe != null || match.forThem != null) immersiveGroup("swap", headerRes = R.string.outside_taste_swap,
        footerRes = R.string.outside_taste_swap_footer) {
        match.forMe?.let { song ->
            row {
                ImmersiveGroupRow(stringResource(R.string.outside_taste_for_you, song.title), detail = song.artist, onClick = { onPlay(song) })
            }
        }
        match.forThem?.let { song ->
            row { ImmersiveGroupRow(stringResource(R.string.outside_taste_for_them, song.title), detail = song.artist) }
        }
    }
    immersiveBlock("again") {
        ImmersiveButton(stringResource(R.string.outside_taste_clear), onClick = onAgain, modifier = Modifier.fillMaxWidth())
    }
}

/** The code: always black on white with its quiet border, in both themes, because cameras need it so. */
@Composable
private fun TasteQr(text: String) {
    val matrix = remember(text) {
        runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf<EncodeHintType, Any>(
                EncodeHintType.MARGIN to 4,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
            ))
        }.getOrNull()
    }
    val label = stringResource(R.string.outside_taste_code_label)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (matrix == null) Text(stringResource(R.string.outside_taste_code_failed), style = Immersive.Subhead)
        else Canvas(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f).clip(Immersive.CoverMedium).background(Color.White)
                .semantics { contentDescription = label },
        ) {
            // Whole pixels per square: a fraction leaves hairlines a camera trips over.
            val cell = kotlin.math.floor(size.minDimension / matrix.width).coerceAtLeast(1f)
            val left = (size.width - cell * matrix.width) / 2f
            val top = (size.height - cell * matrix.height) / 2f
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(left + x * cell, top + y * cell), Size(cell, cell))
            }
        }
    }
}

/** Opens the phone's code scanner (no camera permission of the app's own) and reads a taste code. */
private fun scanTaste(context: android.content.Context, onRead: (TasteSummary) -> Unit) {
    runCatching {
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context).startScan()
    }.onSuccess { task ->
        task.addOnSuccessListener { code ->
            val theirs = TasteCode.decode(code.rawValue)
            if (theirs == null) Feedback.error(context, R.string.outside_taste_not_a_code) else onRead(theirs)
        }.addOnFailureListener {
            Feedback.error(context, R.string.outside_taste_no_scanner)
        }
    }.onFailure {
        Feedback.error(context, R.string.outside_taste_no_scanner)
    }
}
