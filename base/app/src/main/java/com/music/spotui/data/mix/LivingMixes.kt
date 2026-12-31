/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.mix

import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.writeTextSafely
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The living mixes of the account in use, in a file beside its library index: a mix can name the
 * artists someone listens to, so it is never shown to the next account and never leaves the phone.
 */
object LivingMixes {
    private const val FILE = "living_mixes.json"

    /** [session] is the [LibraryIndex] session the [mixes] belong to; null before any was read. */
    data class State(val session: Long? = null, val mixes: List<LivingMix> = emptyList())

    // One thread: a save asked for while the file is still being read comes after the reading.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** Reads the mixes of [session] unless they are the ones already here. */
    fun open(session: Long?) {
        if (session == null) return
        scope.launch { load(session) }
    }

    /** Keeps [mix], in the place of the one with its id or after the others. */
    fun save(mix: LivingMix) = change { mixes ->
        if (mixes.any { it.id == mix.id }) mixes.map { if (it.id == mix.id) mix else it } else mixes + mix
    }

    fun delete(id: String) = change { mixes -> mixes.filterNot { it.id == id } }

    private fun change(edit: (List<LivingMix>) -> List<LivingMix>) {
        val session = LibraryIndex.session ?: return
        scope.launch {
            val file = load(session) ?: return@launch
            val next = edit(_state.value.mixes)
            _state.value = State(session, next)
            runCatching { writeTextSafely(file, encode(next)) }
                .onFailure { android.util.Log.w("LivingMixes", "not saved: ${it.javaClass.simpleName}") }
        }
    }

    /** The file of [session], its mixes read into [state]; null when the account has changed since. */
    private fun load(session: Long): File? {
        val file = File(LibraryIndex.directory(session) ?: return null, FILE)
        if (_state.value.session == session) return file
        val mixes = if (!file.exists()) emptyList() else runCatching { decode(file.readText()) }.getOrElse {
            // Set aside rather than written over by the next save.
            runCatching { file.renameTo(File(file.parentFile, "$FILE.unreadable")) }
            emptyList()
        }
        _state.value = State(session, mixes)
        return file
    }

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val list = ListSerializer(LivingMix.serializer())
    internal fun encode(mixes: List<LivingMix>): String = json.encodeToString(list, mixes)
    internal fun decode(text: String): List<LivingMix> =
        json.decodeFromString(list, text).filter { it.id.isNotBlank() }.distinctBy { it.id }
}
