/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

/**
 * Android's default-network signal is not a stream probe. In particular, disabling a policy is
 * not a reconnection and a provider error is not a lost network.
 */
internal enum class ConnectionCue { NONE, LOST, OFFLINE_MODE, DATA_SAVER, AVAILABLE }

internal fun connectionCue(networkUp: Boolean, offlineMode: Boolean, restricted: Boolean): ConnectionCue =
    when {
        offlineMode -> ConnectionCue.OFFLINE_MODE
        !networkUp -> ConnectionCue.LOST
        restricted -> ConnectionCue.DATA_SAVER
        else -> ConnectionCue.NONE
    }

internal fun showNetworkReturn(last: ConnectionCue, fullyShown: Boolean, next: ConnectionCue): Boolean =
    fullyShown && last == ConnectionCue.LOST && next == ConnectionCue.NONE

/** A feed can arrive only once, after a real initial placeholder, never on a warm refresh. */
internal enum class FeedArrival { WAIT, REVEAL, SETTLED }

internal fun feedArrival(previous: FeedArrival?, loading: Boolean, ready: Boolean): FeedArrival = when {
    previous == FeedArrival.SETTLED -> FeedArrival.SETTLED
    loading && !ready -> FeedArrival.WAIT
    previous == FeedArrival.WAIT && ready -> FeedArrival.REVEAL
    else -> FeedArrival.SETTLED
}
