package com.music.spotui.ui.immersive.shell.backdrop.backdrops

/** Uptime-driven invalidation policy. A real draw takes priority over fallback polling. */
internal class BackdropRefresh {
    private var activeUntil = 0L
    private var attachedAt = 0L
    private var lastSignal = 0L
    private var static = false
    private var needsRefresh = true

    fun attach(now: Long, static: Boolean) {
        this.static = static
        needsRefresh = true
        attachedAt = now
        lastSignal = now
        activeUntil = if (static) 0 else now + ACTIVE_MS
    }

    fun touch(now: Long) {
        if (!static) activeUntil = now + ACTIVE_MS
    }

    fun active(now: Long) = !static && now < activeUntil

    fun record(now: Long, held: Boolean): Boolean {
        if (held) {
            needsRefresh = true
            return false
        }
        if (!needsRefresh && !active(now)) return false
        needsRefresh = false
        lastSignal = now
        return true
    }

    // Fast initial sampling of separately recorded child layers, then
    // limited fallback checks until activity stops. No periodic idle tick.
    fun delayMillis(now: Long): Long = when (now - attachedAt) {
        in 0L..48L -> 0L
        in 49L..250L -> 60L
        in 251L..600L -> 120L
        else -> 200L
    }

    fun poll(now: Long, held: Boolean): Boolean {
        if (held || !active(now) || now - lastSignal < 24L) return false
        lastSignal = now
        return true
    }

    private companion object {
        const val ACTIVE_MS = 4_000L
    }
}
