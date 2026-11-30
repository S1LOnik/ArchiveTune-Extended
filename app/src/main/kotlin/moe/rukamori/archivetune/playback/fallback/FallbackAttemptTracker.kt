/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.fallback

/**
 * Tracks fallback attempts for the active failing playback item so cross-source
 * fallback never ping-pongs infinitely between sources (e.g. Spotify <-> YouTube)
 * and stale async fallback results never overwrite a newer queue item.
 */
internal class FallbackAttemptTracker {
    internal data class AttemptSnapshot(
        val excludedSources: Set<AudioSourceKind>,
        val excludedMediaIds: Set<String>,
    )

    private val lock = Any()
    private var activeReplacementMediaId: String? = null
    private val attemptedSources = linkedSetOf<AudioSourceKind>()
    private val attemptedMediaIds = linkedSetOf<String>()

    fun beginAttempt(failedMediaId: String): AttemptSnapshot =
        synchronized(lock) {
            if (failedMediaId != activeReplacementMediaId && failedMediaId !in attemptedMediaIds) {
                clearLocked()
            }
            attemptedMediaIds.add(failedMediaId)
            attemptedSources.add(UniversalFallbackMatrix.detectSourceOf(failedMediaId))
            AttemptSnapshot(
                excludedSources = attemptedSources.toSet(),
                excludedMediaIds = attemptedMediaIds.toSet(),
            )
        }

    fun recordReplacement(
        failedMediaId: String,
        replacementMediaId: String,
        replacementSource: AudioSourceKind,
    ) {
        synchronized(lock) {
            attemptedMediaIds.add(failedMediaId)
            attemptedMediaIds.add(replacementMediaId)
            attemptedSources.add(UniversalFallbackMatrix.detectSourceOf(failedMediaId))
            attemptedSources.add(replacementSource)
            activeReplacementMediaId = replacementMediaId
        }
    }

    fun onMediaItemChanged(currentMediaId: String?) {
        synchronized(lock) {
            if (currentMediaId == null ||
                (currentMediaId != activeReplacementMediaId && currentMediaId !in attemptedMediaIds)
            ) {
                clearLocked()
            }
        }
    }

    fun reset() {
        synchronized(lock) {
            clearLocked()
        }
    }

    private fun clearLocked() {
        activeReplacementMediaId = null
        attemptedSources.clear()
        attemptedMediaIds.clear()
    }

    companion object {
        fun canApplyReplacement(
            currentMediaId: String?,
            failedMediaId: String,
            currentIndex: Int,
            mediaItemCount: Int,
            mediaIdAtCurrentIndex: String?,
            errorStillActive: Boolean,
        ): Boolean =
            errorStillActive &&
                currentMediaId == failedMediaId &&
                currentIndex in 0 until mediaItemCount &&
                mediaIdAtCurrentIndex == failedMediaId
    }
}
