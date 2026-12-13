/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class QueueOccurrenceTest {
    private data class Row(val uri: String, val uid: String?)
    private val a = Row("A", "first")
    private val b = Row("B", null)
    private val again = Row("A", "second")
    private fun find(uri: String, uid: String, next: List<Row> = listOf(b, again)) =
        matchingOccurrence(listOf(a), next, uri, uid, Row::uri, Row::uid)

    @Test fun exactOccurrenceAcrossBothSections() {
        assertSame(again, find("A", "second"))
        assertSame(a, find("A", "first"))
        assertNull(find("B", "second"))
        assertNull(find("A", "second", listOf(b)))
        assertNull(find("A", "first", listOf(a)))
    }

    @Test fun withoutUidOnlyAnUnambiguousRowCanBeEdited() {
        assertSame(b, find("B", ""))
        assertSame(a, find("A", "", listOf(b)))
        assertNull(find("A", ""))
    }
}
