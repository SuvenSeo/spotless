/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell.backdrop.backdrops

/**
 * Return the surface's current root, or null if the surface would sample itself.
 * Inspect each parent once even during a two-page transition. Don't cache window,
 * node or attachment identity across draws: a sheet can move between windows.
 */
internal inline fun <T : Any, S> outsideSourceRoot(
    surface: T,
    sources: List<S>,
    parentOf: (T) -> T?,
    coordinatesOf: (S) -> T?,
): T? {
    var node = surface
    while (true) {
        var i = 0
        while (i < sources.size) {
            if (node === coordinatesOf(sources[i])) return null
            i++
        }
        node = parentOf(node) ?: return node
    }
}
