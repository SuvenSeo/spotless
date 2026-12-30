package com.music.spotui.ui.immersive.screens

/** Use the page left after the rail and player, never the width of the whole tablet. */
internal fun browseColumns(availableDp: Float, large: Boolean, target: Int = 220): Int =
    if (!large || !availableDp.isFinite()) 2 else (availableDp / target).toInt().coerceIn(2, 8)

/** The exact query is the first action, never replaced while a finger is going down.
 * Late answers only extend the same horizontal strip, never shift result rows vertically. */
internal fun searchCompletions(term: String, answer: Pair<String, List<String>>?): List<String> =
    listOf(term) + answer?.takeIf { it.first == term }?.second.orEmpty()
        .filterNot { it.isBlank() || it.equals(term, ignoreCase = true) }.distinct().take(6)
