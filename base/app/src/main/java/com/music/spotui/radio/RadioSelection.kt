package com.music.spotui.radio

/**
 * Main-thread ownership of a radio play. Even replaying the same station starts a fresh
 * request: an old timeout or directory response must not disturb that new stream.
 */
internal class RadioSelection {
    class Request(val station: RadioStation)

    var current: Request? = null
        private set

    fun select(station: RadioStation?) {
        current = station?.let(::Request)
    }

    /** Accept a directory lookup only for the exact play and a different address of that station. */
    fun move(request: Request, replacement: RadioStation): Boolean {
        if (current !== request || replacement.stationUuid != request.station.stationUuid ||
            replacement.streamUrl == request.station.streamUrl || replacement.streamUrl.isBlank()) return false
        select(replacement)
        return true
    }
}
