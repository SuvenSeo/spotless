package com.music.spotui.ui.immersive.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.ui.feedback.TopNotice
import com.music.spotui.ui.feedback.topNoticeShown
import com.music.spotui.ui.immersive.Immersive

/**
 * Spotify changed its web player and the bridge could not find a part it needs (the page's
 * self-test, see player-bridge.js): playback cannot work until Spotless is updated for it. Said
 * at once, at the top of the screen, with a way to load the player again; it leaves once the
 * page reports ready. The missing parts go to the log for the diagnostic report.
 */
@Composable
fun PlayerHealthNotice(modifier: Modifier = Modifier) {
    if (!app.myspoti.host.android.MyspotiRuntime.isStarted) return
    val bridge = app.myspoti.host.android.MyspotiRuntime.spotify.bridge
    val health by bridge.health.collectAsState()
    val ready by bridge.ready.collectAsState()
    var dismissed by remember(health) { mutableStateOf(false) }
    LaunchedEffect(health) {
        if (health.missing.isNotEmpty()) app.myspoti.host.android.Logbook.log("bridge self-test: missing ${health.missing.joinToString()} broken=${health.broken}")
    }
    AnimatedVisibility(
        visible = topNoticeShown(TopNotice.PLAYER_BROKEN, health.broken && !ready && !dismissed),
        enter = fadeIn(), exit = fadeOut(),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .safeTopPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .background(Immersive.Raised, RoundedCornerShape(18.dp))
                .border(0.5.dp, Immersive.GlassEdge, RoundedCornerShape(18.dp))
                .padding(16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.player_broken_title), style = Immersive.BodyStrong, color = Immersive.Text)
            Text(stringResource(R.string.player_broken_detail), style = Immersive.Subhead, color = Immersive.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImmersiveButton(
                    text = stringResource(R.string.retry_button), filled = true,
                    onClick = { app.myspoti.host.android.MyspotiRuntime.host.reload() },
                )
                ImmersiveButton(text = stringResource(R.string.player_broken_dismiss), onClick = { dismissed = true })
            }
        }
    }
}
