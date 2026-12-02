/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlin.coroutines.CoroutineContext

/** Allows callers for the same artwork to share one load until the last caller leaves. */
internal class InFlightArtworkRequests<K, V>(
    private val scope: CoroutineScope,
    private val context: CoroutineContext,
) {
    private class Request<V>(val result: Deferred<V>, var waiters: Int = 0)

    private val requests = mutableMapOf<K, Request<V>>()

    suspend fun load(key: K, fetch: suspend () -> V): V {
        val request = synchronized(requests) {
            requests.getOrPut(key) {
                Request(scope.async(context, start = CoroutineStart.LAZY) { fetch() })
            }.also { it.waiters++ }
        }

        try {
            return request.result.await()
        } finally {
            val wasLastWaiter = synchronized(requests) {
                request.waiters--
                (request.waiters == 0).also { if (it) requests.remove(key) }
            }
            if (wasLastWaiter) request.result.cancel()
        }
    }
}
