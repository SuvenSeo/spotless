/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

/** Choosing a summary must not even read the full log stream or playback attempts. */
internal inline fun diagnosticText(detailed: Boolean, brief: () -> String, full: () -> String): String =
    if (detailed) full() else brief()
