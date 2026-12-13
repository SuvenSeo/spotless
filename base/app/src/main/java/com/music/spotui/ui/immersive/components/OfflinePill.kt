package com.music.spotui.ui.immersive.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.ImmersiveHeaderContentHeight

/**
 * A slim capsule under the top bar while the phone is offline (or offline mode is on): says so
 * once, and that downloads still play. It takes no taps and goes when the network comes back.
 */
@Composable
fun OfflinePill(modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = Connection.offline,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier,
    ) {
        Row(
            Modifier
                .safeTopPadding()
                .padding(top = ImmersiveHeaderContentHeight + 4.dp)
                .background(Immersive.Raised, CircleShape)
                .border(BorderStroke(0.5.dp, Immersive.GlassEdge), CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = Immersive.TextSecondary, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.immersive_offline_pill), style = Immersive.Caption, color = Immersive.Text)
        }
    }
}
