/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

/** Some remote rows have no uid. Only a unique URI is safe for those; never fall back from a stale uid. */
internal inline fun <T : Any> matchingOccurrence(
    queued: List<T>, next: List<T>, uri: String, uid: String,
    uriOf: (T) -> String, uidOf: (T) -> String?,
): T? {
    var match: T? = null
    val requireUid = uid.isNotBlank()
    for (section in listOf(queued, next)) for (row in section) {
        if (uriOf(row) != uri || requireUid && uidOf(row) != uid) continue
        if (match != null) return null
        match = row
    }
    return match
}
