/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.fallback

/** Playback-thread state. History belongs to the active timeline window, even if its index moves. */
internal class FallbackAttemptTracker {
    data class Slot(
        val windowUid: Any,
        val index: Int,
        val mediaId: String,
    )

    data class Failure(val slot: Slot, val generation: Long)

    data class AttemptSnapshot(
        val excludedSources: Set<AudioSourceKind>,
        val excludedMediaIds: Set<String>,
    )

    private var generation = 0L
    private var activeWindowUid: Any? = null
    private var attempts = AttemptSnapshot(emptySet(), emptySet())

    fun onPlaybackChanged(slot: Slot?) {
        // A queue edit or seek can invalidate a result without changing the active window.
        generation++
        if (slot?.windowUid != activeWindowUid) {
            activeWindowUid = slot?.windowUid
            attempts = AttemptSnapshot(emptySet(), emptySet())
        }
    }

    fun captureFailure(slot: Slot?): Failure? {
        onPlaybackChanged(slot)
        return slot?.let { Failure(it, generation) }
    }

    fun isCurrentFailure(failure: Failure, currentSlot: Slot?, errorStillActive: Boolean): Boolean =
        errorStillActive && failure.generation == generation && failure.slot == currentSlot

    fun beginAttempt(failure: Failure): AttemptSnapshot {
        val failedMediaId = failure.slot.mediaId
        attempts = AttemptSnapshot(
            excludedSources = attempts.excludedSources + UniversalFallbackMatrix.detectSourceOf(failedMediaId),
            excludedMediaIds = attempts.excludedMediaIds + failedMediaId,
        )
        return attempts
    }

    /** Transfer the chain only to the replacement installed by this attempt. */
    fun recordReplacement(
        replacementSlot: Slot,
        attempt: AttemptSnapshot,
        replacementSource: AudioSourceKind,
    ) {
        onPlaybackChanged(replacementSlot)
        attempts = AttemptSnapshot(
            excludedSources = attempt.excludedSources + replacementSource,
            excludedMediaIds = attempt.excludedMediaIds + replacementSlot.mediaId,
        )
    }

    fun reset() = onPlaybackChanged(null)
}
