package com.music.spotui.data.offline

/**
 * Play occurrences, not unique recordings. A cached file may satisfy more than one row,
 * but each row keeps its own place in the queue.
 */
object LocalPlayPlan {
    data class Selection<T>(val rows: List<T>, val start: Int)

    /** Resolve the row before filtering, including a detached copy of a playlist row. */
    fun <T> occurrence(ordered: List<T>, picked: T, rowUid: (T) -> String): Int {
        val same = ordered.indexOfFirst { it === picked }
        if (same >= 0) return same
        val uid = rowUid(picked)
        return if (uid.isNotBlank()) ordered.indexOfFirst { rowUid(it) == uid } else ordered.indexOf(picked)
    }

    /** Find the new index after filtering out rows that cannot play. Never substitute the first row. */
    fun <T, R : Any> available(ordered: List<T>, pickedIndex: Int, map: (T) -> R?): Selection<R>? {
        if (pickedIndex !in ordered.indices) return null
        val rows = ArrayList<R>()
        var start = -1
        ordered.forEachIndexed { index, item ->
            val row = map(item)
            if (index == pickedIndex) {
                if (row == null) return null
                start = rows.size
            }
            if (row != null) rows += row
        }
        return Selection(rows, start)
    }

    /**
     * Offline or on mobile Data Saver, only downloaded rows can play. Online, prefer a
     * fully downloaded, fully loaded list without dropping streamable songs elsewhere.
     */
    fun downloads(
        ordered: List<String>,
        pickedIndex: Int,
        complete: Boolean,
        offline: Boolean,
        dataSaver: Boolean,
        isDownloaded: (String) -> Boolean,
    ): Selection<String>? {
        val picked = ordered.getOrNull(pickedIndex).orEmpty()
        val limited = offline || dataSaver
        if (picked.isBlank() || (!limited && !complete) || !isDownloaded(picked)) return null
        val verified = hashMapOf(picked to true)
        var candidates = 0
        val selection = available(ordered, pickedIndex) { id ->
            if (id.isBlank()) null
            else {
                candidates++
                id.takeIf { verified.getOrPut(it) { isDownloaded(it) } }
            }
        } ?: return null
        return selection.takeIf { limited || it.rows.size == candidates }
    }
}
