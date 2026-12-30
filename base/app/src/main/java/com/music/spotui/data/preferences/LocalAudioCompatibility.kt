/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

internal object LocalAudioCompatibility {
    /** Confirmed on a Galaxy S24 FE (SM-S721B) on Android 17; don't change untested defaults. */
    fun defaultFor(model: String, sdk: Int): Boolean =
        sdk == 37 && model.equals("SM-S721B", ignoreCase = true)

    /** Either setting may require standard output; neither changes the other setting. */
    fun allowFloat(compatibleOutput: Boolean, skipSilence: Boolean): Boolean = !compatibleOutput && !skipSilence
}
