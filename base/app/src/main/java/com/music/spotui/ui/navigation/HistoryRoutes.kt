/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import android.net.Uri
import com.music.spotui.data.history.ReceiptKind
import com.music.spotui.data.history.ReceiptSubject

/** "Your history": the import, "Don't count this", the trip soundtrack and the ways into the rest. */
object YourHistoryRoute : Routes(0, "YourHistory", "yourhistory")

/** Songs played between two dates, to keep as a playlist. */
object TripSoundtrackRoute : Routes(0, "TripSoundtrack", "tripsoundtrack")

/** The listening record of one song, album or artist. */
object ReceiptRoute : Routes(0, "Receipt", "receipt") {
    const val PATTERN = "receipt/{kind}?name={name}&artist={artist}&id={id}&cover={cover}"
}

/** The receipt of [subject]; [cover] is what the caller already shows, and [albumId] an album's Spotify id. */
fun receiptRoute(subject: ReceiptSubject, cover: String = "", albumId: String = ""): String = buildString {
    append(ReceiptRoute.route).append('/').append(subject.kind.name)
    append("?name=").append(Uri.encode(subject.name))
    if (subject.artist.isNotBlank()) append("&artist=").append(Uri.encode(subject.artist))
    val id = if (subject.kind == ReceiptKind.SONG) subject.trackId else albumId
    if (id.isNotBlank()) append("&id=").append(Uri.encode(id))
    if (cover.isNotBlank()) append("&cover=").append(Uri.encode(cover))
}
