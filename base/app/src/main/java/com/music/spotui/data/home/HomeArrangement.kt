/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.home

import com.music.spotui.data.ask.AskText
import com.music.spotui.data.entity.HomeSection
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One shelf of Home as a page can name it: a [key] that stays the shelf's own, and the [title] shown now. */
data class HomeShelfRef(val key: String, val title: String)

/** A shelf's place in the order the person chose. The title is kept to name a shelf that is put away. */
@Serializable
data class HomeSlot(val key: String, val title: String = "", val hidden: Boolean = false)

/**
 * Home as the person arranged it. Empty until the first change: Home then follows Spotify's order.
 *
 * [slots] holds every shelf seen since, shown or put away, in order. A shelf Spotify leaves out one
 * day keeps its place for the day it returns, and one never seen before goes under all of them, so
 * what was placed by hand never moves. [front] and [albums] are the shelves Front Row and Albums
 * for you are made from: kept too, or a refresh would make them out of another shelf.
 */
@Serializable
data class HomeArrangement(
    val slots: List<HomeSlot> = emptyList(),
    val front: String = "",
    val albums: String = "",
) {
    val active: Boolean get() = slots.isNotEmpty()

    /**
     * Which slot each of [shelves] takes: its own key's first. A Spotify shelf whose id is new takes
     * the slot that has its title, so either one may change and the shelf is still known.
     */
    private fun places(shelves: List<HomeShelfRef>): Map<String, Int> {
        val byKey = HashMap<String, Int>()
        slots.forEachIndexed { i, slot -> byKey.putIfAbsent(slot.key, i) }
        val out = HashMap<String, Int>()
        val taken = HashSet<Int>()
        for (shelf in shelves) byKey[shelf.key]?.let { out[shelf.key] = it; taken += it }
        for (shelf in shelves) {
            if (shelf.key in out || !shelf.key.startsWith(SPOTIFY_SHELF)) continue
            val name = AskText.fold(shelf.title)
            if (name.isEmpty()) continue
            val at = slots.indices.firstOrNull {
                it !in taken && slots[it].key.startsWith(SPOTIFY_SHELF) && AskText.fold(slots[it].title) == name
            } ?: continue
            out[shelf.key] = at
            taken += at
        }
        return out
    }

    /** The keys of [shelves] that already have a place, put away or not. */
    fun placed(shelves: List<HomeShelfRef>): Set<String> = places(shelves).keys

    /** [shelves] in the chosen order, without the ones put away; new ones last, as Spotify orders them. */
    fun visible(shelves: List<HomeShelfRef>): List<HomeShelfRef> {
        if (!active) return shelves
        val at = places(shelves)
        return shelves.filter { shelf -> at[shelf.key]?.let { slots[it].hidden } != true }
            .sortedBy { at[it.key] ?: Int.MAX_VALUE }
    }

    fun isHidden(key: String): Boolean = slots.any { it.key == key && it.hidden }

    val putAway: List<HomeShelfRef> get() = slots.filter { it.hidden }.map { HomeShelfRef(it.key, it.title) }

    /**
     * This arrangement knowing [shelves] too: their names and ids as they are now, and a place for
     * each new one. Asking twice changes nothing.
     */
    fun learn(shelves: List<HomeShelfRef>, front: String = "", albums: String = ""): HomeArrangement {
        val at = places(shelves)
        val next = slots.toMutableList()
        for (shelf in shelves) {
            val i = at[shelf.key]
            if (i == null) next += HomeSlot(shelf.key, shelf.title)
            else next[i] = next[i].copy(key = shelf.key, title = shelf.title.ifBlank { next[i].title })
        }
        if (next.size > MAX_SLOTS) {
            val here = shelves.mapTo(HashSet()) { it.key }
            // The last places are shelves that turned up by themselves; those placed by hand are above.
            var i = next.lastIndex
            while (next.size > MAX_SLOTS && i >= 0) {
                if (!next[i].hidden && next[i].key !in here) next.removeAt(i)
                i--
            }
        }
        return HomeArrangement(next, this.front.ifEmpty { front }, this.albums.ifEmpty { albums })
    }

    /** [shown] put in this order. Shelves that are not on Home now stay between the same neighbours. */
    fun withOrder(shown: List<HomeShelfRef>): HomeArrangement {
        val base = learn(shown)
        val keys = shown.mapTo(HashSet()) { it.key }
        val slotOf = base.slots.associateBy { it.key }
        val order = shown.iterator()
        return base.copy(slots = base.slots.map { slot ->
            if (slot.key in keys && order.hasNext()) slotOf.getValue(order.next().key) else slot
        })
    }

    /** [key] put away or brought back, in the place it had. [shown] is Home as it stands. */
    fun withHidden(key: String, hidden: Boolean, shown: List<HomeShelfRef>): HomeArrangement {
        val base = learn(shown)
        return base.copy(slots = base.slots.map { if (it.key == key) it.copy(hidden = hidden) else it })
    }

    /** A shelf the person has just made goes to the top, where they will look for it. Unarranged, Home places it itself. */
    fun withFirst(shelf: HomeShelfRef): HomeArrangement =
        if (!active) this else copy(slots = listOf(HomeSlot(shelf.key, shelf.title)) + slots.filterNot { it.key == shelf.key })

    /** The shelf is gone for good (a mix deleted). */
    fun without(key: String): HomeArrangement = copy(slots = slots.filterNot { it.key == key })

    fun encoded(): String = json.encodeToString(HomeArrangement.serializer(), this)

    companion object {
        const val SPOTIFY_SHELF = "shelf:"
        /** The untitled block of shortcuts Spotify starts Home with: not a shelf, it never moves by itself. */
        const val SHORTCUT_BLOCK = "block:shortcuts"
        const val MAX_SLOTS = 160
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        /** The arrangement in [text]; Spotify's order when there is none or it cannot be read. */
        fun decoded(text: String?): HomeArrangement {
            if (text.isNullOrBlank()) return HomeArrangement()
            val read = runCatching { json.decodeFromString(HomeArrangement.serializer(), text) }.getOrNull() ?: return HomeArrangement()
            return read.copy(slots = read.slots.filter { it.key.isNotBlank() }.distinctBy { it.key })
        }

        /** A Spotify shelf's key: its own id, which a new name leaves alone; the name only when there is no id. */
        fun shelfKey(uri: String, title: String): String =
            if (uri.isNotBlank()) SPOTIFY_SHELF + uri else SPOTIFY_SHELF + "title:" + AskText.fold(title)

        /** [sections] with [HomeSection.uri] made the shelf's key, no two alike (Spotify may send one id twice). */
        fun keyed(sections: List<HomeSection>): List<HomeSection> {
            val seen = HashMap<String, Int>()
            return sections.mapIndexed { i, section ->
                if (i == 0 && section.title.isBlank()) return@mapIndexed section.copy(uri = SHORTCUT_BLOCK)
                val base = shelfKey(section.uri, section.title)
                val nth = (seen[base] ?: 0) + 1
                seen[base] = nth
                section.copy(uri = if (nth == 1) base else "$base#$nth")
            }
        }
    }

    /** Spotify's [sections], keyed, in the chosen order and without the ones put away; the shortcuts stay first. */
    fun arranged(sections: List<HomeSection>): List<HomeSection> {
        val all = keyed(sections)
        if (!active) return all
        val (block, shelves) = all.partition { it.uri == SHORTCUT_BLOCK }
        val byKey = shelves.associateBy { it.uri }
        return block + visible(shelves.map { HomeShelfRef(it.uri, it.title) }).mapNotNull { byKey[it.key] }
    }
}
