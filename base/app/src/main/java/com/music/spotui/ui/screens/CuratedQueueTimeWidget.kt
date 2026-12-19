package com.music.spotui.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.extensions.CuratedQueueTime
import app.myspoti.extensions.CuratedQueueDuplicates
import app.myspoti.extensions.SurfaceGuard
import com.music.spotui.di.SongPlayer
import com.music.spotui.extensions.CuratedAppearance
import com.music.spotui.ui.theme.LookMuted

@Composable
internal fun CuratedListeningWidgets(queue: SongPlayer.EngineQueue) {
    if (!CuratedAppearance.queueTime && !CuratedAppearance.queueDuplicates) return
    val guarded by SurfaceGuard.app.state.collectAsState()
    if (guarded.isNotEmpty()) return
    if (CuratedAppearance.queueTime) CuratedQueueTimeContent(queue)
    if (CuratedAppearance.queueDuplicates) CuratedQueueDuplicatesContent(queue)
}

@Composable
private fun CuratedQueueTimeContent(queue: SongPlayer.EngineQueue) {
    val manually = remember(queue.queued) { CuratedQueueTime.length(queue.queued.map { it.song.durationMs }) }
    val context = remember(queue.nextUp) { CuratedQueueTime.length(queue.nextUp.map { it.song.durationMs }) }
    val repeat = SongPlayer.repeatMode.value
    if (manually.occurrences + context.occurrences == 0) return
    Column(Modifier.padding(horizontal = 20.dp, vertical = 5.dp).testTag("curatedQueueTime")) {
        Text(stringResource(R.string.curated_queue_time), color = LookMuted, fontSize = 13.sp)
        if (manually.occurrences > 0) Text(stringResource(R.string.curated_manual_time, lengthLabel(manually)), color = LookMuted, fontSize = 12.sp)
        if (context.occurrences > 0) Text(stringResource(R.string.curated_context_time, lengthLabel(context)), color = LookMuted, fontSize = 12.sp)
        if (repeat == 1 || repeat == 2) Text(stringResource(R.string.curated_repeating), color = LookMuted, fontSize = 12.sp)
    }
}

@Composable
private fun CuratedQueueDuplicatesContent(queue: SongPlayer.EngineQueue) {
    val duplicates = remember(queue.queued, queue.nextUp) {
        val upcoming = sequenceOf(queue.queued, queue.nextUp).flatMap { it.asSequence() }
        CuratedQueueDuplicates.find(upcoming.map {
            CuratedQueueDuplicates.Occurrence(it.provider, it.uri, it.song.title)
        })
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 5.dp).testTag("curatedQueueDuplicates")) {
        Text(stringResource(R.string.curated_queue_duplicates), color = LookMuted, fontSize = 13.sp)
        if (duplicates.isEmpty()) {
            Text(stringResource(R.string.curated_duplicates_none), color = LookMuted, fontSize = 12.sp)
        } else {
            duplicates.take(3).forEach { repeated ->
                Text(stringResource(R.string.curated_duplicates_occurrence,
                    repeated.title.ifBlank { stringResource(R.string.curated_duplicates_unknown_track) },
                    repeated.occurrences), color = LookMuted, fontSize = 12.sp)
            }
            if (duplicates.size > 3) Text(stringResource(R.string.curated_duplicates_more, duplicates.size - 3),
                color = LookMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun lengthLabel(length: CuratedQueueTime.Length): String {
    val millis = length.knownMs
    val seconds = millis / 1000
    val text = if (seconds >= 3600) {
        stringResource(R.string.curated_duration_long, seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        stringResource(R.string.curated_duration_short, seconds / 60, seconds % 60)
    }
    return when {
        length.unknown == 0 -> text
        length.unknown == length.occurrences -> stringResource(R.string.curated_duration_unknown)
        else -> stringResource(R.string.curated_duration_partial, text)
    }
}

/** Presentation only: row height/touch and reorder hit geometry are unchanged in both queue layouts. */
internal fun curatedTextFirstQueue(): Boolean =
    CuratedAppearance.enabled(app.myspoti.extensions.CuratedTool.TextFirstQueue)

@Composable
internal fun CuratedManualQueueTitle(title: String, count: Int): String =
    if (CuratedAppearance.enabled(app.myspoti.extensions.CuratedTool.ManualQueueCount))
        stringResource(R.string.curated_queue_count_heading, title, count)
    else title
