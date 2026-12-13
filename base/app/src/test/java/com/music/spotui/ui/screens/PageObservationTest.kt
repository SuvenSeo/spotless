package com.music.spotui.ui.screens

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PageObservationTest {
    @Test fun refreshKeepsOnePairOfSubscribersAndPageSwitchCancelsBoth() = runBlocking {
        val observer = PageObservation(Dispatchers.Unconfined)
        val taps = MutableSharedFlow<Int>()
        val changes = MutableSharedFlow<Int>()
        val seen = mutableListOf<String>()
        fun page(key: String?) = observer.watch(this, key) {
            launch { taps.collect { seen += "$key:tap:$it" } }
            launch { changes.collect { seen += "$key:change:$it" } }
        }
        repeat(20) { page("A") }
        assertEquals(1, taps.subscriptionCount.value)
        assertEquals(1, changes.subscriptionCount.value)
        taps.emit(1)
        page("B")
        changes.emit(2)
        page(null)
        assertEquals(0, taps.subscriptionCount.value)
        assertEquals(0, changes.subscriptionCount.value)
        assertEquals(listOf("A:tap:1", "B:change:2"), seen)
    }

    @Test fun aCompletedObserverCanStartAgain() = runBlocking {
        val observer = PageObservation(Dispatchers.Unconfined)
        var starts = 0
        repeat(2) { observer.watch(this, "A") { starts++ } }
        assertEquals(2, starts)
    }
}
