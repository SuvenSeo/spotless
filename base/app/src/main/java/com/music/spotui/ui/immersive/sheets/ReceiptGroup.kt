/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R
import com.music.spotui.data.history.ReceiptSubject
import com.music.spotui.shortcuts.HomeShortcuts
import com.music.spotui.ui.navigation.receiptRoute

/**
 * "See your receipt" in an album's or an artist's menu. These menus open from pages that hand
 * them no way to navigate, so the page is reached through the app's own route channel.
 */
@Composable
internal fun ReceiptGroup(subject: ReceiptSubject, cover: String, albumId: String = "", onDismiss: () -> Unit) {
    if (subject.name.isBlank()) return
    ImmersiveSheetGroup(null) {
        ImmersiveSheetRow(Icons.Rounded.Insights, stringResource(R.string.history_receipt_open)) {
            HomeShortcuts.pending.value = receiptRoute(subject, cover, albumId)
            onDismiss()
        }
    }
}
