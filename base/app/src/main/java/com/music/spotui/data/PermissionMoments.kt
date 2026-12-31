/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data

import kotlinx.coroutines.flow.MutableSharedFlow

/** What the user just did that a permission would serve; the screens ask then, with the reason (FirstUsePermissions). */
object PermissionMoments {
    /** An artist was followed by a tap: their releases can be announced. */
    val artistFollowed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}
