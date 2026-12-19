package com.music.spotui.extensions

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.extensions.CuratedMarket
import app.myspoti.extensions.CuratedTool
import app.myspoti.extensions.CuratedToolAction
import app.myspoti.extensions.CuratedToolLifecycle
import app.myspoti.extensions.CuratedToolState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Dedicated presentation-only storage; changes never touch audio or the legacy plugin registry. */
internal object CuratedAppearance {
    @Volatile private var prefs: SharedPreferences? = null
    private val gate = Mutex()
    var selection by mutableStateOf(CuratedMarket.Selection())
        private set
    var installedPalettes by mutableStateOf(emptySet<String>())
        private set
    var installedTools by mutableStateOf(emptyMap<CuratedTool, CuratedToolState>())
        private set
    val queueTime: Boolean get() = enabled(CuratedTool.QueueTime)
    val queueDuplicates: Boolean get() = enabled(CuratedTool.QueueDuplicates)
    val listeningWidgets: Boolean get() = queueTime || queueDuplicates
    fun enabled(tool: CuratedTool) = installedTools[tool] == CuratedToolState.Enabled

    fun init(context: Context) {
        // An Android app normally has one store. Rebinding the app context must not retain an old
        // context's handle or make a successful commit appear in the wrong UI/profile.
        val app = context.applicationContext ?: context
        val p = app.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE)
        if (prefs === p) return
        prefs = p
        installedTools = CuratedTool.entries.mapNotNull { tool ->
            // Malformed preferences are not a legacy install. A missing marker is.
            runCatching {
                CuratedToolLifecycle.restore(tool, p.getString(installedKey(tool), null), p.getString(storageKey(tool), null))
            }.getOrNull()?.let { tool to it }
        }.toMap()
        selection = CuratedMarket.Selection(
            CuratedMarket.resolve(runCatching { p.getString("current", null) }.getOrNull())?.key,
            CuratedMarket.resolve(runCatching { p.getString("previous", null) }.getOrNull())?.key,
            runCatching { p.getBoolean("undo", false) }.getOrDefault(false),
        )
        // Versions older than the installed list still carry their selected/undo palette keys.
        installedPalettes = (runCatching { p.getStringSet("installed-palettes", null)?.toSet().orEmpty() }
            .getOrDefault(emptySet()) + listOfNotNull(selection.current, selection.previous))
            .filterTo(mutableSetOf()) { CuratedMarket.resolve(it) != null }
    }

    suspend fun apply(palette: CuratedMarket.Palette): Boolean {
        if (CuratedMarket.resolve(palette.key) != palette) return false
        return write { selection, installed -> selection.apply(palette) to (installed + palette.key) }
    }
    suspend fun undo() = write { selection, installed -> selection.undo() to installed }
    suspend fun restore() = write { selection, installed -> selection.restore() to installed }

    suspend fun removePalette(palette: CuratedMarket.Palette): Boolean {
        if (CuratedMarket.resolve(palette.key) != palette) return false
        return write { selection, installed -> selection.without(palette.key) to (installed - palette.key) }
    }

    private suspend fun write(
        transform: (CuratedMarket.Selection, Set<String>) -> Pair<CuratedMarket.Selection, Set<String>>,
    ): Boolean =
        gate.withLock {
            val store = prefs ?: return@withLock false
            val (next, nextInstalled) = transform(selection, installedPalettes)
            if (next == selection && nextInstalled == installedPalettes) return@withLock true
            // Persist on IO. A disposed preview cannot interrupt the handoff from disk to UI state.
            withContext(NonCancellable) {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        store.edit().putString("current", next.current).putString("previous", next.previous)
                            .putBoolean("undo", next.canUndo).putStringSet("installed-palettes", nextInstalled).commit()
                    }.getOrDefault(false)
                }
                val currentStore = ok && prefs === store
                if (currentStore) {
                    selection = next
                    installedPalettes = nextInstalled
                }
                currentStore
            }
        }

    suspend fun manageTool(tool: CuratedTool, action: CuratedToolAction): Boolean = gate.withLock {
        val p = prefs ?: return@withLock false
        val current = installedTools[tool]
        val next = CuratedToolLifecycle.next(current, action)
        if (next == current) return@withLock true
        withContext(NonCancellable) {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    p.edit().putString(installedKey(tool), tool.key.takeIf { next != null })
                        .putString(storageKey(tool), tool.key.takeIf { next == CuratedToolState.Enabled }).commit()
                }.getOrDefault(false)
            }
            val currentStore = ok && prefs === p
            if (currentStore) installedTools = if (next == null) installedTools - tool else installedTools + (tool to next)
            currentStore
        }
    }

    private fun installedKey(tool: CuratedTool) = "installed:${tool.id}"

    private fun storageKey(tool: CuratedTool) = when (tool) {
        CuratedTool.QueueTime -> "queue-time" // Preserve settings from Spotless 16.1.1.
        CuratedTool.QueueDuplicates -> "queue-duplicates"
        CuratedTool.TextFirstQueue, CuratedTool.ManualQueueCount -> "active:${tool.id}"
    }

    fun roles(light: Boolean): CuratedMarket.Roles? = CuratedMarket.resolve(selection.current)?.roles(light)
}
