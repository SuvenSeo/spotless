package com.music.spotui.ui.immersive.screens

/** Identical header reservation for the placeholder and its content. Measurements in dp. */
internal fun editorialHeroDp(width: Float, height: Float, light: Boolean, editorial: Boolean, liked: Boolean): Float? =
    if (light || !editorial || liked || width >= height || width >= 600f) null
    else minOf(width * 1.10f, height * .48f).coerceAtLeast(0f)

internal fun likedStackHeightDp(art: Float): Float = (art * .94f).coerceAtMost(335f)
