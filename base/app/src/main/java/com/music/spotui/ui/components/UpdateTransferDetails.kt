package com.music.spotui.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.api.AppUpdater
import com.music.spotui.data.api.UpdateChecker
import com.music.spotui.data.api.UpdateTransfer
import kotlinx.coroutines.CancellationException

/** Both looks display the same checked transport choice before transfer. */
@Composable
internal fun UpdateTransferDetails(
    release: UpdateChecker.Release, state: AppUpdater.State, text: Color, centered: Boolean,
) {
    if (release.apkUrl.isBlank() || state != AppUpdater.State.Idle && state != AppUpdater.State.Paused) return
    val app = LocalContext.current.applicationContext
    val plan by produceState<UpdateTransfer.Plan?>(null, release, state) {
        value = try {
            AppUpdater.preview(app, release)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    val rows = plan?.let { AppUpdater.planText(app, it, AppUpdater.metered(app)) }
        ?: listOf(stringResource(R.string.update_plan_checking))
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach {
            Text(it, color = text, fontSize = 12.sp, lineHeight = 17.sp,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start)
        }
    }
}
