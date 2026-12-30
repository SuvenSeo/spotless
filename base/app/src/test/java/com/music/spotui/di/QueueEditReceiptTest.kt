package com.music.spotui.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueEditReceiptTest {
    private val firstA = QueueEditReceipt.Row("a", "1")
    private val secondA = QueueEditReceipt.Row("a", "2")
    private val b = QueueEditReceipt.Row("b", "3")
    private val before = listOf(firstA, b)

    @Test fun acknowledgementIsNotAnInsertionUntilANewOccurrenceAppears() {
        assertNull(QueueEditReceipt.insertion(before, before, listOf("a"), false))
        assertNull(QueueEditReceipt.insertion(before, listOf(firstA, b, firstA), listOf("a"), false))
        assertEquals(2..2, QueueEditReceipt.insertion(before, listOf(firstA, b, secondA), listOf("a"), false))
    }

    @Test fun playNextAndAddMustBeInTheCorrectSlot() {
        val after = listOf(secondA, firstA, b)
        assertEquals(0..0, QueueEditReceipt.insertion(before, after, listOf("a"), true))
        assertNull(QueueEditReceipt.insertion(before, after, listOf("a"), false))
    }

    @Test fun oldTailAndDuplicateIdentityCannotSilentlyChange() {
        val otherB = QueueEditReceipt.Row("b", "4")
        assertNull(QueueEditReceipt.insertion(before, listOf(secondA, firstA, otherB), listOf("a"), true))
    }
}
