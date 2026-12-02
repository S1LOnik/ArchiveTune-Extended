/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Owns queue initialization and pagination on the player thread. */
internal class QueueStartup {
    private var job: Job? = null
    private var pageJob: Job? = null

    fun launch(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit): Job {
        cancel()
        return scope.launch(block = block).also { job = it }
    }

    fun cancel() {
        job?.cancel()
        job = null
        pageJob?.cancel()
        pageJob = null
    }

    fun loadNextPage(scope: CoroutineScope, block: suspend CoroutineScope.() -> Unit) {
        if (pageJob?.isActive == true) return
        pageJob = scope.launch(block = block)
    }
}
