package com.music.spotui.extensions

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.extensions.CuratedMarket
import app.myspoti.extensions.CuratedQueueTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Dedicated presentation-only storage; changes never touch audio or the legacy plugin registry. */
internal object CuratedAppearance {
    private var prefs: SharedPreferences? = null
    private val gate = Mutex()
    var selection by mutableStateOf(CuratedMarket.Selection())
        private set
    var queueTime by mutableStateOf(false)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("spotless.curated.appearance.v1", Context.MODE_PRIVATE)
        prefs = p
        queueTime = runCatching { p.getString("queue-time", null) }.getOrNull() == CuratedQueueTime.KEY
        selection = CuratedMarket.Selection(
            CuratedMarket.resolve(runCatching { p.getString("current", null) }.getOrNull())?.key,
            CuratedMarket.resolve(runCatching { p.getString("previous", null) }.getOrNull())?.key,
            runCatching { p.getBoolean("undo", false) }.getOrDefault(false),
        )
    }

    suspend fun apply(palette: CuratedMarket.Palette) = write { it.apply(palette) }
    suspend fun undo() = write { it.undo() }
    suspend fun restore() = write { it.restore() }

    private suspend fun write(transform: (CuratedMarket.Selection) -> CuratedMarket.Selection): Boolean =
        gate.withLock {
            val store = prefs ?: return@withLock false
            val next = transform(selection)
            if (next == selection) return@withLock true
            // Persist on IO. A disposed preview cannot interrupt the handoff from disk to UI state.
            withContext(NonCancellable) {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        store.edit().putString("current", next.current).putString("previous", next.previous)
                            .putBoolean("undo", next.canUndo).commit()
                    }.getOrDefault(false)
                }
                if (ok) selection = next
                ok
            }
        }

    suspend fun toggleQueueTime(): Boolean = gate.withLock {
        val p = prefs ?: return@withLock false
        val next = !queueTime
        val key = CuratedQueueTime.KEY.takeIf { next }
        withContext(NonCancellable) {
            val ok = withContext(Dispatchers.IO) {
                runCatching { p.edit().putString("queue-time", key).commit() }.getOrDefault(false)
            }
            if (ok) queueTime = next
            ok
        }
    }

    fun roles(light: Boolean): CuratedMarket.Roles? = CuratedMarket.resolve(selection.current)?.roles(light)
}
