/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti

/** Welcome and TV don't need the phone's one-time setup preferences to render. */
internal data class StartupPresentation(val setupNeeded: Boolean, val lookOffered: Boolean) {
    companion object {
        fun read(signedIn: Boolean, tv: Boolean, setup: () -> Boolean, offer: () -> Boolean): StartupPresentation =
            if (signedIn && !tv) StartupPresentation(setup(), offer()) else StartupPresentation(false, true)
    }
}
