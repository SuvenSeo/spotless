package com.music.spotui.ui.screens

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A subscription belongs to a page, not to a fetch. Refreshing the same page must neither
 * multiply collectors nor drop an in-flight like while the new page is loading.
 * Call [watch] on the UI thread. The owning scope cancels the subscription on disposal.
 */
internal class PageObservation(private val dispatcher: CoroutineDispatcher = Dispatchers.IO) {
    private var key: String? = null
    private var job: Job? = null

    fun watch(scope: CoroutineScope, page: String?, collect: suspend CoroutineScope.() -> Unit) {
        if (page != null && page == key && job?.isActive == true) return
        job?.cancel()
        key = page
        job = if (page == null) null else scope.launch(dispatcher, block = collect)
    }
}
