package moe.rukamori.archivetune.playback

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

// Media3 invokes these callbacks under the cache lock. Defer Room queries and
// whole-track eviction to the service, which also knows the active media ID.
internal object PlayerCacheChanges : CacheEvictor {
    val revision = MutableStateFlow(0L)

    fun refresh() = revision.update { it + 1 }
    override fun requiresCacheSpanTouches() = true
    override fun onCacheInitialized() = refresh()
    override fun onSpanAdded(cache: Cache, span: CacheSpan) = refresh()
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) = Unit
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) = Unit
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) = Unit
}
