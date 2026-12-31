package com.music.spotui.ui.immersive.components

import androidx.compose.runtime.compositionLocalOf

/**
 * The ink of a page that stands on a colour of its own (an album, a playlist, an artist, a show):
 * everything drawn straight on that page takes it, messages and hints included. Null on the look's
 * plain page, where the theme's own ink is right. Sheets, menus and cards bring their own ground
 * and keep the theme's.
 */
internal val LocalPageInk = compositionLocalOf<ImmersiveItemInk?> { null }
