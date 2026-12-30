package com.music.spotui.extensions

/** Network replies carry request material; this cache never writes them outside the process. */
internal class AudioAnswerMemory<T>(private val capacity: Int, private val fresh: (T) -> Boolean) {
    private val entries = LinkedHashMap<String, T>(16, .75f, true)
    private var epoch = 0L

    data class Request(val id: String, val generation: Long)

    @Synchronized fun request(id: String): Request = Request(id, epoch)
    @Synchronized fun current(request: Request): Boolean = request.generation == epoch

    @Synchronized operator fun get(id: String): T? {
        val cached = entries[id] ?: return null
        if (fresh(cached)) return cached
        entries.remove(id)
        return null
    }

    @Synchronized fun put(request: Request, answer: T): Boolean {
        if (!current(request) || !fresh(answer)) return false
        entries.entries.removeIf { !fresh(it.value) }
        entries[request.id] = answer
        while (entries.size > capacity) entries.remove(entries.keys.first())
        return true
    }

    @Synchronized fun remove(request: Request) {
        if (current(request)) entries.remove(request.id)
    }

    @Synchronized fun invalidate(activeId: String? = null) {
        epoch++
        entries.keys.removeIf { it != activeId }
    }
}
