package com.music.spotui.data.index

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * An index belongs to one *confirmed* account. An operation also belongs to one login:
 * a late callback from A must not update B, or even A again after signing back in.
 *
 * One FIFO does all disk work and read/modify/write operations. A switch hides the old rows
 * synchronously, queues a flush of its accepted changes and only then opens the new file.
 * No task consults the next profile's path or data when serializing a snapshot.
 */
internal class ProfileIndexStore<T>(
    private val scope: CoroutineScope,
    private val empty: T,
    private val read: (File) -> T,
    private val write: (File, T) -> Unit,
    private val failure: (Exception) -> Unit,
    private val debounceMs: Long = 800L,
) {
    private class Binding<T>(val dir: File, val generation: Long, var rows: T) {
        var readable = false
        var dirty = false
        var save: Job? = null
    }

    private val work = Channel<() -> Unit>(Channel.UNLIMITED)
    private val current = MutableStateFlow(empty)
    private val ready = MutableStateFlow<Long?>(null)
    val items: StateFlow<T> = current
    val loaded: StateFlow<Long?> = ready
    @Volatile private var active: Binding<T>? = null
    @Volatile var generation = 1L
        private set
    val session: Long? get() = active?.generation
    val ownerKey: String? get() = active?.dir?.name
    fun directory(token: Long): File? = active?.takeIf { it.generation == token }?.dir

    init {
        scope.launch {
            for (task in work) {
                try { task() } catch (e: Exception) { failure(e) }
            }
        }
    }

    @Synchronized fun bind(root: File, key: String) {
        require(validKey(key))
        val dir = File(File(root, "library-profiles"), key)
        if (active?.dir == dir) return
        if (active != null) detach()
        val binding = Binding(dir, generation, empty)
        active = binding
        work.trySend {
            // A damaged or unreadable file must not be overwritten by an empty rebuild.
            binding.rows = read(dir)
            binding.readable = true
            publish(binding)
        }
    }

    @Synchronized fun detach() {
        val old = active
        active = null
        generation++
        ready.value = null
        current.value = empty
        if (old != null) work.trySend {
            old.save?.cancel()
            flush(old)
        }
    }

    /** Capture the generation *before* a suspend point, never from a callback's result. */
    @Synchronized fun edit(token: Long?, persist: Boolean = true, update: (T) -> T) {
        val binding = active?.takeIf { it.generation == token } ?: return
        work.trySend { editBinding(binding, persist, update) }
    }

    /** Used when a UI cannot say it is done until the matching view has been published. */
    @Synchronized fun editAndAcknowledge(token: Long, update: (T) -> T): Deferred<Boolean> {
        val result = CompletableDeferred<Boolean>()
        val binding = active?.takeIf { it.generation == token }
        if (binding == null || !work.trySend {
                try {
                    if (active !== binding || !binding.readable) result.complete(false)
                    else {
                        editBinding(binding, false, update)
                        result.complete(active === binding)
                    }
                } catch (e: Exception) {
                    result.complete(false)
                    throw e
                }
            }.isSuccess
        ) result.complete(false)
        return result
    }

    private fun editBinding(binding: Binding<T>, persist: Boolean, update: (T) -> T) {
        if (!binding.readable) return
        val next = update(binding.rows)
        if (next == binding.rows) return
        binding.rows = next
        publish(binding)
        if (!persist) return
        binding.dirty = true
        binding.save?.cancel()
        binding.save = scope.launch {
            delay(debounceMs)
            work.trySend { flush(binding) }
        }
    }

    @Synchronized private fun publish(binding: Binding<T>) {
        if (active !== binding) return
        current.value = binding.rows
        ready.value = binding.generation
    }

    private fun flush(binding: Binding<T>) {
        if (!binding.dirty) return
        write(binding.dir, binding.rows)
        binding.dirty = false
    }

    companion object {
        // Same opaque key as OfflineAccounts.keyOf. No raw usernames, paths or unknown owners.
        fun validKey(key: String): Boolean = key.length == 24 && key.all { it in '0'..'9' || it in 'a'..'f' }

        fun restorableKey(loggedIn: Boolean, profile: String, key: String?, receipt: String?): String? =
            key?.takeIf { loggedIn && profile.isNotBlank() && validKey(it) && receipt == "$profile:$it" }
    }
}
