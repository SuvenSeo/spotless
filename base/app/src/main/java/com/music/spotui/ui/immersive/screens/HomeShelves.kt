/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.home.HomeArrangement
import com.music.spotui.data.home.HomeShelfRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** "Albums for you", as Home's list and the arrangement name it. */
internal const val HOME_ALBUMS_KEY = "home:albums"

/** A shelf of Home as the Arrange page draws it: its name and the first few of its pictures. */
internal data class HomeShelfPreview(val key: String, val title: String, val covers: List<String> = emptyList()) {
    val ref: HomeShelfRef get() = HomeShelfRef(key, title)
}

/** The shelves Home was last built from, put away ones included, for the Arrange page. */
internal object HomeShelfBoard {
    private val _shelves = MutableStateFlow<List<HomeShelfPreview>>(emptyList())
    val shelves: StateFlow<List<HomeShelfPreview>> = _shelves

    fun publish(shelves: List<HomeShelfPreview>) { _shelves.value = shelves }
}

/**
 * A shelf of Home that can be moved and put away. This is all a new shelf needs: it is listed on
 * the Arrange page under [title] and keeps its place, and [key] must stay the same from one version
 * to the next. A plain `item` in Home's list still shows, in the place Home gives it.
 */
internal fun LazyListScope.homeShelf(
    key: String,
    title: String,
    covers: List<String> = emptyList(),
    itemKey: String = key,
    contentType: Any? = key,
    content: @Composable LazyItemScope.() -> Unit,
) {
    if (this is ArrangedHomeScope) shelf(HomeShelfPreview(key, title, covers), itemKey, contentType, content)
    else item(itemKey, contentType, content)
}

/** Home's list, its shelves in the order of [arrangement]. What is not a shelf keeps to the top or the foot. */
internal fun LazyListScope.arrangedHome(arrangement: HomeArrangement, content: LazyListScope.() -> Unit) {
    val scope = ArrangedHomeScope(this)
    scope.content()
    scope.place(arrangement)
}

/** Notes each row instead of adding it, so the rows can be added in another order. */
private class ArrangedHomeScope(private val list: LazyListScope) : LazyListScope by list {
    private class Row(val shelf: HomeShelfPreview?, val add: () -> Unit)

    private val rows = ArrayList<Row>()

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        rows += Row(null) { list.item(key, contentType, content) }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        rows += Row(null) { list.items(count, key, contentType, itemContent) }
    }

    fun shelf(preview: HomeShelfPreview, itemKey: String, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        rows += Row(preview) { list.item(itemKey, contentType, content) }
    }

    fun place(arrangement: HomeArrangement) {
        val shelves = rows.mapNotNull { it.shelf }
        HomeShelfBoard.publish(shelves)
        val order = homeRowOrder(rows.map { it.shelf?.ref }, arrangement)
        for (i in order) rows[i].add()
    }
}

/**
 * The order to draw Home's rows in, as indexes into [rows]; null is a row that is not a shelf. The
 * ones before the first shelf stay above them all, the others go under.
 */
internal fun homeRowOrder(rows: List<HomeShelfRef?>, arrangement: HomeArrangement): List<Int> {
    val first = rows.indexOfFirst { it != null }
    if (!arrangement.active || first < 0) return rows.indices.toList()
    val at = HashMap<String, Int>()
    rows.forEachIndexed { i, shelf -> if (shelf != null) at.putIfAbsent(shelf.key, i) }
    val shelves = arrangement.visible(at.values.sorted().map { rows[it]!! })
    return (0 until first).toList() + shelves.map { at.getValue(it.key) } +
        (first until rows.size).filter { rows[it] == null }
}

/** The pictures a shelf is recognised by on the Arrange page. */
internal fun previewCovers(items: List<HomeItem>): List<String> =
    items.asSequence().map { it.imageUrl }.filter { it.isNotBlank() }.distinct().take(3).toList()
