/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

/** Home's shelves: moved, put away and brought back. */
object ArrangeHomeRoute : Routes(0, "ArrangeHome", "arrangehome")

/** The living mixes, and the page that writes one (`livingmix/<id>`, or `livingmix/new`). */
object LivingMixesRoute : Routes(0, "LivingMixes", "livingmixes")
object LivingMixRoute : Routes(0, "LivingMix", "livingmix") {
    const val NEW = "new"
    fun of(id: String): String = "$route/${android.net.Uri.encode(id)}"
}

/** The saved albums as one wall, ordered by the colour of their covers. */
object ColourWallRoute : Routes(0, "ColourWall", "colourwall")
