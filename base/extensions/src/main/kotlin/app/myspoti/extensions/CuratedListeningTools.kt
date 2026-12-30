package app.myspoti.extensions

enum class CuratedToolKind { Layout, Tweak, Listening }

/** Curated native packages. None writes queue data; layout/tweak packages have no provider access. */
enum class CuratedTool(val id: String, val version: Int, val kind: CuratedToolKind) {
    QueueTime("spotless.tool.queue-time", 1, CuratedToolKind.Listening),
    QueueDuplicates("spotless.tool.queue-duplicates", 1, CuratedToolKind.Listening),
    TextFirstQueue("spotless.layout.text-first-queue", 1, CuratedToolKind.Layout),
    ManualQueueCount("spotless.tweak.manual-queue-count", 1, CuratedToolKind.Tweak);

    val key: String get() = "$id@$version"

    companion object {
        fun resolve(key: String?): CuratedTool? = entries.firstOrNull { it.key == key }
    }
}

enum class CuratedToolState { Enabled, Disabled }
enum class CuratedToolAction { Install, Enable, Disable, Remove }

/** Only exact reviewed versions can produce an installed state. No unsupported key is upgraded or enabled silently. */
object CuratedToolLifecycle {
    fun restore(tool: CuratedTool, installedKey: String?, activeKey: String?): CuratedToolState? = when {
        activeKey == tool.key && (installedKey == null || installedKey == tool.key) -> CuratedToolState.Enabled
        activeKey == null && installedKey == tool.key -> CuratedToolState.Disabled
        else -> null
    }

    fun next(state: CuratedToolState?, action: CuratedToolAction): CuratedToolState? = when (action) {
        CuratedToolAction.Install -> state ?: CuratedToolState.Enabled
        CuratedToolAction.Enable -> if (state == CuratedToolState.Disabled) CuratedToolState.Enabled else state
        CuratedToolAction.Disable -> if (state == CuratedToolState.Enabled) CuratedToolState.Disabled else state
        CuratedToolAction.Remove -> null
    }
}

/** Exact known provider + URI identity. Never guesses from titles, paths or metadata. */
object CuratedQueueDuplicates {
    data class Occurrence(val provider: String, val uri: String, val title: String)
    data class Repeated(val title: String, val occurrences: Int)
    private data class Identity(val provider: String, val uri: String)

    fun find(upcoming: Sequence<Occurrence>): List<Repeated> {
        val seen = linkedMapOf<Identity, Repeated>()
        for (item in upcoming) {
            if (item.provider.isBlank() || item.uri.isBlank()) continue
            val identity = Identity(item.provider, item.uri)
            val old = seen[identity]
            seen[identity] = Repeated(
                old?.title?.ifBlank { item.title } ?: item.title,
                (old?.occurrences ?: 0) + 1,
            )
        }
        return seen.values.filter { it.occurrences > 1 }
    }
}
