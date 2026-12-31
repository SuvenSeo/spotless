package com.music.spotui.ui.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.navArgument
import com.music.spotui.ui.immersive.queue.CareerWalkScreen
import com.music.spotui.ui.immersive.queue.CommuteMixScreen
import com.music.spotui.ui.immersive.queue.WaysToPlayScreen

/** The page that gathers the commute mix, shuffle by album, the career walks and the taste tuner. */
object WaysToPlayRoute : Routes(0, "WaysToPlay", "waystoplay")

object CommuteMixRoute : Routes(0, "CommuteMix", "commutemix")

/** One artist's career walk, by Spotify id. */
object CareerWalkRoute : Routes(0, "CareerWalk", "careerwalk")

fun careerWalkRoute(artistId: String, artistName: String): String =
    "${CareerWalkRoute.route}/${android.net.Uri.encode(artistId)}?name=${android.net.Uri.encode(artistName)}"

/** The pages above, in the app's graph. Immersive pages in both looks, as the library's other tools are. */
internal fun NavGraphBuilder.queuePages(nav: NavHostController) {
    page(WaysToPlayRoute.route) { WaysToPlayScreen(nav) }
    page(CommuteMixRoute.route) { CommuteMixScreen(nav) }
    page("${CareerWalkRoute.route}/{artistId}?name={name}", arguments = listOf(navArgument("name") { defaultValue = "" })) { entry ->
        val id = entry.arguments?.getString("artistId").orEmpty()
        if (id.isNotBlank()) CareerWalkScreen(nav, id, entry.arguments?.getString("name").orEmpty())
    }
}
