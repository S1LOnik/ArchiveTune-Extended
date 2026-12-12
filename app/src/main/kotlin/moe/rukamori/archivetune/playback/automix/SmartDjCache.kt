package moe.rukamori.archivetune.playback.automix

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.db.entities.SmartDjAnalysisEntity

data class SmartDjCacheCoverage(
    val totalLiked: Int,
    val cached: Int,
    val stale: Int,
    val missing: Int,
)

internal val analysisJson = Json { ignoreUnknownKeys = true }

internal fun SmartDjAnalysisEntity.restoreFor(fingerprint: String?): AutoMixAnalysis? {
    if (fingerprint != this.fingerprint || payload.isNullOrBlank()) return null
    return try {
        analysisJson.decodeFromString<AutoMixAnalysis>(payload)
    } catch (_: IllegalArgumentException) {
        null
    }
}

// Read only one page of analysis payloads at a time. Evicted audio invalidates an existing row.
internal suspend fun smartDjCoverage(
    liked: Iterable<String>,
    load: suspend (List<String>) -> List<SmartDjAnalysisEntity>,
    onPending: ((String) -> Unit)? = null,
    fingerprint: (String) -> String?,
): SmartDjCacheCoverage {
    val ids = liked.filter(String::isNotBlank).toSet()
    var cached = 0
    var stale = 0
    for (page in ids.asSequence().chunked(32)) {
        currentCoroutineContext().ensureActive()
        val rows = load(page).associateBy { it.trackId }
        for (id in page) {
            currentCoroutineContext().ensureActive()
            val row = rows[id]
            if (row == null && onPending == null) continue
            val local = fingerprint(id)
            if (row?.restoreFor(local) != null) {
                cached++
            } else {
                if (row != null) stale++
                if (local != null) onPending?.invoke(id)
            }
        }
    }
    return SmartDjCacheCoverage(ids.size, cached, stale, ids.size - cached - stale)
}

internal const val SMART_DJ_BATCH_LIMIT = 8

internal fun smartDjBatch(
    tracks: List<String>,
    conditions: SmartDjConditions,
    limit: Int = SMART_DJ_BATCH_LIMIT,
): List<String> {
    if (conditions.pause != null || limit <= 0) return emptyList()
    return tracks.asSequence().filter(String::isNotBlank).distinct().take(limit.coerceAtMost(SMART_DJ_BATCH_LIMIT)).toList()
}
