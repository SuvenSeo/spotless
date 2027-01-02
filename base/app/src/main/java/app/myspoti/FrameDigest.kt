/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti

/** Never retain a route, URI, identifier, search query or JankStats object. */
internal enum class FrameSurface {
    START, WELCOME, LOGIN, INTRO, HOME, LIBRARY, SEARCH, COLLECTION, PLAYER_OPEN, PLAYER, PLAYER_BACK, PLAYER_CLOSE, QUEUE, LYRICS, SETTINGS, OTHER;

    companion object {
        fun from(
            route: String?, player: Boolean, intro: Boolean,
            overlay: FrameSurface? = null, inlinePanel: FrameSurface? = null,
        ): FrameSurface = when {
            intro -> INTRO
            overlay == PLAYER_OPEN || overlay == PLAYER_BACK || overlay == PLAYER_CLOSE -> overlay
            overlay == PLAYER || player -> when (inlinePanel) {
                LYRICS, QUEUE -> inlinePanel
                else -> PLAYER
            }
            else -> when (route?.substringBefore('/')?.substringBefore('?')) {
                null -> START
                "home" -> HOME
                "search" -> SEARCH
                "library", "downloads", "localfiles" -> LIBRARY
                "album", "playlist", "liked", "artist", "folder" -> COLLECTION
                "player" -> PLAYER
                "queue" -> QUEUE
                "lyrics" -> LYRICS
                "settings" -> SETTINGS
                else -> OTHER
            }
        }
    }
}

internal enum class FrameMaterial { DEFAULT, LENS, BLUR, FROST, SOLID }

/** One consistent window request. With a nonzero mode ID Android ignores preferredRefreshRate. */
internal data class RefreshHint(val modeId: Int, val rate: Float)

internal fun refreshHint(fastestId: Int?, saverCap: Float): RefreshHint =
    if (saverCap > 0f) RefreshHint(0, saverCap) else RefreshHint(fastestId ?: 0, 0f)

/**
 * Fixed-size, per-surface histograms. The frame callback may run on a non-UI thread.
 * No allocation, navigation inspection, Android service calls or string formatting per frame.
 * A snapshot for sharing does not consume the next snapshot. The previous interval is
 * written once to the existing bounded Logbook on stop, including very short sessions.
 */
internal class FrameDigest {
    private class Bucket {
        val ui = IntArray(251)
        val overrun = IntArray(251)
        var frames = 0L
        var jank = 0L
        var deadlines = 0L
        var missed = 0L
        var worstMs = 0L
        var minRate = Int.MAX_VALUE
        var maxRate = 0
        var materials = 0
        /** What the GPU spent, where Android says (12 and later). */
        val gpu = IntArray(251)
        var gpuFrames = 0L
        /** Frames drawn while the player's artwork was moving behind the controls. */
        var movingArt = 0L

        private fun percentile(samples: IntArray, count: Long, q: Int): String {
            if (count == 0L) return "n/a"
            var left = (count * q + 99) / 100
            for (ms in samples.indices) {
                left -= samples[ms]
                if (left <= 0) return if (ms == samples.lastIndex) "250+" else ms.toString()
            }
            return "n/a"
        }

        fun describe(): String {
            val hz = when {
                maxRate == 0 -> "?"
                minRate == maxRate -> maxRate.toString()
                else -> "$minRate..$maxRate"
            }
            val material = FrameMaterial.entries.filter { materials and (1 shl it.ordinal) != 0 }.joinToString("/")
            val timing = if (deadlines == 0L) "deadline=n/a" else "missed=$missed/$deadlines " +
                "overrun95/99ms=${percentile(overrun, deadlines, 95)}/${percentile(overrun, deadlines, 99)}"
            val render = if (gpuFrames == 0L) "" else " gpu50/95/99ms=${percentile(gpu, gpuFrames, 50)}/" +
                "${percentile(gpu, gpuFrames, 95)}/${percentile(gpu, gpuFrames, 99)}"
            val moving = if (movingArt == 0L) "" else " movingArtFrames=$movingArt"
            return "frames=$frames jank=$jank displayHz=$hz material=$material " +
                "ui95/99ms=${percentile(ui, frames, 95)}/${percentile(ui, frames, 99)} worstUiMs=$worstMs $timing$render$moving"
        }
    }

    private val stats = Array(FrameSurface.entries.size) { Bucket() }

    @Synchronized
    fun add(surface: FrameSurface, material: FrameMaterial, hz: Int, uiNanos: Long, isJank: Boolean, overrunNanos: Long) {
        val b = stats[surface.ordinal]
        b.frames++
        if (isJank) b.jank++
        val duration = millis(uiNanos)
        b.worstMs = maxOf(b.worstMs, duration)
        b.ui[minOf(duration, 250L).toInt()]++
        if (overrunNanos != UNKNOWN) {
            b.deadlines++
            if (overrunNanos > 0) b.missed++
            // Deadline headroom is not an overrun; ahead-of-time frames occupy bucket zero.
            b.overrun[minOf(millis(overrunNanos), 250L).toInt()]++
        }
        if (hz > 0) {
            b.minRate = minOf(hz, b.minRate)
            b.maxRate = maxOf(hz, b.maxRate)
        }
        b.materials = b.materials or (1 shl material.ordinal)
    }

    /** The other half of a frame, which arrives by itself: the GPU's time and whether artwork was moving. */
    @Synchronized
    fun addRender(surface: FrameSurface, gpuNanos: Long, movingArt: Boolean) {
        val b = stats[surface.ordinal]
        if (gpuNanos > 0) {
            b.gpuFrames++
            b.gpu[minOf(millis(gpuNanos), 250L).toInt()]++
        }
        if (movingArt) b.movingArt++
    }

    @Synchronized
    fun report(clear: Boolean = false): List<Pair<String, String>> = buildList {
        FrameSurface.entries.forEach { surface ->
            val b = stats[surface.ordinal]
            if (b.frames > 0) {
                add("frames ${surface.name}" to b.describe())
                if (clear) stats[surface.ordinal] = Bucket()
            }
        }
    }

    companion object {
        const val UNKNOWN = Long.MIN_VALUE
        private fun millis(ns: Long): Long = if (ns <= 0) 0L else (ns - 1) / 1_000_000L + 1L
    }
}

/** The only cross-thread state is bounded scalar values and the aggregate. */
internal object AppFrames {
    @Volatile var surface = FrameSurface.START
    @Volatile var material = FrameMaterial.DEFAULT
    @Volatile var movingArt = false
    val local = FrameDigest()
}
