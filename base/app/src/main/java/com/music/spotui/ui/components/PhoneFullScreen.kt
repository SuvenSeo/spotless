/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import android.content.res.Configuration
import android.view.ViewTreeObserver
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.music.spotui.data.preferences.FullScreenPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.ui.tv.Tv
import kotlinx.coroutines.launch

private val hideStatusBar: Boolean
    get() = LookPref.look == Look.IMMERSIVE && FullScreenPref.on

/** Leave navigation, caption and keyboard alone. Only undo a request made by this window. */
private class PhoneStatusBar(private val window: Window) {
    private var hiddenByUs = false

    fun apply(hide: Boolean) {
        if (!hide && !hiddenByUs) return
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (hide) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            bars.show(WindowInsetsCompat.Type.statusBars())
        }
        hiddenByUs = hide
    }
}

/**
 * Apply before first draw, on preference changes and when Android returns the window to us.
 * Do not watch inset visibility: that would fight swipes to see notifications or the keyboard.
 * Each activity owns its own request; nothing retains a destroyed window or changes TV/Classic.
 */
internal fun ComponentActivity.installPhoneFullScreen(tv: Boolean = Tv.isTv(this)) {
    if (tv) return
    val status = PhoneStatusBar(window)
    fun refresh() {
        if (isFinishing || isDestroyed || isInPictureInPictureMode) return
        status.apply(hideStatusBar && !isInMultiWindowMode)
    }
    refresh()
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val decor = window.decorView
            val focus = ViewTreeObserver.OnWindowFocusChangeListener { if (it) refresh() }
            val config = Consumer<Configuration> { refresh() }
            val mode = Consumer<MultiWindowModeChangedInfo> { refresh() }
            decor.viewTreeObserver.addOnWindowFocusChangeListener(focus)
            addOnConfigurationChangedListener(config)
            addOnMultiWindowModeChangedListener(mode)
            try {
                snapshotFlow { hideStatusBar }.collect { refresh() }
            } finally {
                removeOnMultiWindowModeChangedListener(mode)
                removeOnConfigurationChangedListener(config)
                decor.viewTreeObserver.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(focus)
            }
        }
    }
}

/** App-owned sheets have separate windows; never try to control a system permission dialog. */
@Composable
internal fun FullScreenDialogEffect() {
    val activity = LocalActivity.current ?: return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    com.music.spotui.di.RegisterSpotlessHapticWindow()
    val status = remember(window) { PhoneStatusBar(window) }
    val focused = LocalWindowInfo.current.isWindowFocused
    val hide = hideStatusBar
    LaunchedEffect(window, focused, hide, LocalConfiguration.current) {
        if (focused && !activity.isInPictureInPictureMode && !Tv.isTv(activity)) {
            status.apply(hide && !activity.isInMultiWindowMode)
        }
    }
}

/** In landscape, the camera and three-button navigation can sit at opposite ends of the window. */
@Composable
internal fun Modifier.phoneSidePadding(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

/** Pad controls, not the artwork. A cutout still occupies space with the status bar hidden. */
@Composable
internal fun Modifier.safeTopPadding(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
