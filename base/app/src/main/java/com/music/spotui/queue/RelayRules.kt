package com.music.spotui.queue

import com.music.spotui.data.entity.SongsModel

/**
 * How a mix is played in legs, for the setups where one queue cannot hold episodes and songs together
 * (an add-on plays the songs in the app's own player, which takes no Spotify episode): each episode is a
 * leg, the songs between two episodes are one, and the next leg starts when one ends.
 */
object RelayRules {
    /** [mix] cut into legs, in order; none is empty. */
    fun legs(mix: List<SongsModel>): List<List<SongsModel>> {
        val out = ArrayList<MutableList<SongsModel>>()
        for (s in mix) {
            val last = out.lastOrNull()
            if (last == null || s.isEpisode || last.last().isEpisode) out += mutableListOf(s) else last += s
        }
        return out
    }

    enum class Step { WAIT, PLAYING, LEG_OVER, LEFT }

    /**
     * [inLeg]: what plays belongs to the leg. [landed]: the leg was heard since it was started. [wasLast]: the
     * leg's last item was the one heard before. [byHand]: the listener picked what plays themselves.
     */
    fun step(inLeg: Boolean, landed: Boolean, wasLast: Boolean, queued: Boolean, suggested: Boolean, byHand: Boolean, waitedOut: Boolean): Step = when {
        inLeg -> Step.PLAYING
        queued -> Step.WAIT
        !landed -> if (waitedOut) Step.LEFT else Step.WAIT
        byHand -> Step.LEFT
        wasLast || suggested -> Step.LEG_OVER
        else -> Step.LEFT
    }
}
