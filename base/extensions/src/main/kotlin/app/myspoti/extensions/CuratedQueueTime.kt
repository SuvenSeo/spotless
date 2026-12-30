package app.myspoti.extensions

/** Read-only measurement of known upcoming occurrences, not an estimate until playback ends. */
object CuratedQueueTime {
    const val KEY = "spotless.tool.queue-time@1"
    const val SOURCE = "https://github.com/Theblockbuster1/spicetify-extensions/tree/9454b55e454fb354ecedcf3f72c5a4f0a9671651/QueueTime"

    data class Length(val knownMs: Long, val unknown: Int, val occurrences: Int)
    fun length(durationsMs: Iterable<Int>): Length {
        var known = 0L
        var unknown = 0
        var count = 0
        durationsMs.forEach { t ->
            count++
            if (t > 0) known += t.toLong() else unknown++
        }
        return Length(known, unknown, count)
    }
}
