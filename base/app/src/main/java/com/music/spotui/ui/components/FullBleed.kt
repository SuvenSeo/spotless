package com.music.spotui.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import java.util.WeakHashMap

private class BarOwner(var darkIcons: Boolean)

private class FullBleedBars(
    val statusColor: Int,
    val navigationColor: Int,
    val lightStatus: Boolean,
    val lightNavigation: Boolean,
) {
    val active = mutableListOf<BarOwner>()
}

// Transitions can keep a player and the page below it mounted at the same time. The top
// owner controls contrast while it is visible. Each Activity has its own original icons.
private val fullBleedWindows = WeakHashMap<Window, FullBleedBars>()

private tailrec fun screenWindow(context: Context?): Window? = when (context) {
    is Activity -> context.window
    is ContextWrapper -> {
        val base = context.baseContext
        if (base === context) null else screenWindow(base)
    }
    else -> null
}

/**
 * Lets a page draw behind the status and navigation bars, then restores the underlying page's
 * icons (or the Activity's defaults). [darkIcons] keeps the glyphs visible over light artwork.
 */
@Composable
fun ClearSystemBars(darkIcons: Boolean = false) {
    val view = LocalView.current
    val window = screenWindow(view.context) ?: return
    val owner = remember(window) { BarOwner(darkIcons) }
    DisposableEffect(window, view, owner) {
        val controller = WindowCompat.getInsetsController(window, view)
        val layer = fullBleedWindows.getOrPut(window) {
            FullBleedBars(
                window.statusBarColor,
                window.navigationBarColor,
                controller.isAppearanceLightStatusBars,
                controller.isAppearanceLightNavigationBars,
            )
        }
        layer.active.add(owner)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        controller.isAppearanceLightStatusBars = owner.darkIcons
        controller.isAppearanceLightNavigationBars = owner.darkIcons
        onDispose {
            val wasTop = layer.active.lastOrNull() === owner
            layer.active.remove(owner)
            val next = layer.active.lastOrNull()
            if (next == null) {
                fullBleedWindows.remove(window)
                window.statusBarColor = layer.statusColor
                window.navigationBarColor = layer.navigationColor
                controller.isAppearanceLightStatusBars = layer.lightStatus
                controller.isAppearanceLightNavigationBars = layer.lightNavigation
            } else if (wasTop) {
                controller.isAppearanceLightStatusBars = next.darkIcons
                controller.isAppearanceLightNavigationBars = next.darkIcons
            }
        }
    }
    SideEffect {
        if (owner.darkIcons != darkIcons) {
            owner.darkIcons = darkIcons
            if (fullBleedWindows[window]?.active?.lastOrNull() === owner) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = darkIcons
                controller.isAppearanceLightNavigationBars = darkIcons
            }
        }
    }
}
