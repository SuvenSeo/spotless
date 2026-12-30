/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

/** Finishing a UI request is not proof of membership. Cache hits, failed pages, filtered
 * rows and concurrent edits are not evidence that any track was removed. */
internal object CollectionIntegrity {
    fun authoritative(fresh: Boolean, failed: Boolean, expected: Int, received: Int): Boolean =
        fresh && !failed && expected >= 0 && received == expected

    fun removals(previous: Set<String>, incoming: Set<String>, complete: Boolean, fresh: Boolean): Set<String>? =
        if (complete && fresh) previous - incoming else null
}
