package moe.rukamori.archivetune.ui.component

import kotlin.math.abs
import kotlin.math.max

/**
 * Settle debounce before resuming auto-follow when the user scrolls back into the active line's
 * follow zone and stops interacting. If the user remains scrolled away, manual browse mode stays
 * active indefinitely until they tap "Jump to current line" or scroll back.
 */
internal const val LYRICS_AUTO_FOLLOW_SETTLE_DELAY_MS = 650L

/**
 * Minimum pixel tolerance around the expected auto-follow anchor so minor nudges near the current
 * line don't trap the user in manual browse mode.
 */
internal const val LYRICS_MIN_FOLLOW_TOLERANCE_DP = 96

/**
 * Determines whether distance blur is allowed for lyrics rendering.
 *
 * Distance blur is ONLY allowed when playback is actively playing AND the user is actively
 * auto-following the current line (not paused, not actively scrolling/flinging, not in manual
 * browse mode where "Jump to current line" is visible, and auto-scroll is enabled).
 */
fun shouldApplyLyricsDistanceBlur(
    isBlurEnabled: Boolean,
    animationsDisabled: Boolean,
    isSynced: Boolean,
    isPlaying: Boolean,
    isAutoScrollEnabled: Boolean = true,
    isUserScrolling: Boolean = false,
    isManualBrowseMode: Boolean = false,
    isLineActive: Boolean = false,
    isLineSelectedInSelectionMode: Boolean = false,
): Boolean =
    isBlurEnabled &&
        !animationsDisabled &&
        isSynced &&
        isPlaying &&
        isAutoScrollEnabled &&
        !isUserScrolling &&
        !isManualBrowseMode &&
        !isLineActive &&
        !isLineSelectedInSelectionMode

/**
 * Computes the target distance blur radius (in dp) for a lyric row or instrumental break row.
 * Returns `0f` whenever [shouldApplyLyricsDistanceBlur] returns `false`.
 */
fun computeLyricsLineBlurRadius(
    distanceFromActive: Int,
    blurMultiplier: Float,
    isBlurEnabled: Boolean,
    animationsDisabled: Boolean,
    isSynced: Boolean,
    isPlaying: Boolean,
    isAutoScrollEnabled: Boolean = true,
    isUserScrolling: Boolean = false,
    isManualBrowseMode: Boolean = false,
    isLineActive: Boolean = distanceFromActive == 0,
    isLineSelectedInSelectionMode: Boolean = false,
): Float {
    if (
        !shouldApplyLyricsDistanceBlur(
            isBlurEnabled = isBlurEnabled,
            animationsDisabled = animationsDisabled,
            isSynced = isSynced,
            isPlaying = isPlaying,
            isAutoScrollEnabled = isAutoScrollEnabled,
            isUserScrolling = isUserScrolling,
            isManualBrowseMode = isManualBrowseMode,
            isLineActive = isLineActive,
            isLineSelectedInSelectionMode = isLineSelectedInSelectionMode,
        )
    ) {
        return 0f
    }

    val safeDistance = abs(distanceFromActive)
    if (safeDistance == 0) return 0f

    val multiplier = blurMultiplier.coerceAtLeast(0f)
    return when (safeDistance) {
        1 -> 1.5f * multiplier
        2 -> 3.5f * multiplier
        else -> (7.5f * multiplier).coerceAtMost(10f)
    }
}

/**
 * Computes readable alpha for inactive synced lyrics lines. When playback is paused or the user
 * is manually scrolling/browsing, contrast of non-active lines is boosted so reading is effortless.
 */
fun computeLyricsInactiveLineAlpha(
    distanceFromActive: Int,
    nearInactiveAlpha: Float,
    midInactiveAlpha: Float,
    farInactiveAlpha: Float,
    isPlaying: Boolean,
    isManualBrowseMode: Boolean,
    isUserScrolling: Boolean = false,
): Float {
    val safeDistance = abs(distanceFromActive)
    if (!isPlaying || isManualBrowseMode || isUserScrolling) {
        return when {
            safeDistance <= 1 -> maxOf(0.84f, nearInactiveAlpha)
            safeDistance == 2 -> maxOf(0.76f, midInactiveAlpha)
            else -> maxOf(0.68f, farInactiveAlpha)
        }
    }
    return when {
        safeDistance <= 1 -> nearInactiveAlpha
        safeDistance == 2 -> midInactiveAlpha
        else -> farInactiveAlpha
    }
}

/**
 * Returns `true` when the currently active lyric item is visible within [tolerancePx] of
 * [expectedItemOffset] (also accounting for scroll clamping at the very top or bottom of the list).
 */
fun isLyricsActiveLineInFollowZone(
    activeItemOffset: Int?,
    expectedItemOffset: Int,
    tolerancePx: Int,
    canScrollBackward: Boolean = true,
    canScrollForward: Boolean = true,
): Boolean {
    if (activeItemOffset == null) return false
    val delta = activeItemOffset - expectedItemOffset
    if (abs(delta) <= max(0, tolerancePx)) return true
    if (delta < 0 && !canScrollBackward) return true
    if (delta > 0 && !canScrollForward) return true
    return false
}

/**
 * Returns `true` when manual browse mode should transition back to auto-follow after user
 * scrolling has settled with the active line back inside the follow zone.
 */
fun shouldResumeLyricsAutoFollowAfterSettle(
    isManualBrowseMode: Boolean,
    isAutoScrollEnabled: Boolean,
    isScrollInProgress: Boolean,
    isSelectionModeActive: Boolean,
    isActiveLineInFollowZone: Boolean,
): Boolean =
    isManualBrowseMode &&
        isAutoScrollEnabled &&
        !isScrollInProgress &&
        !isSelectionModeActive &&
        isActiveLineInFollowZone

/**
 * Determines whether the floating "Jump to current line" button should be shown.
 */
fun shouldShowLyricsJumpToCurrentButton(
    isSynced: Boolean,
    isAutoScrollEnabled: Boolean,
    isManualBrowseMode: Boolean,
    isSelectionModeActive: Boolean = false,
): Boolean = isSynced && isAutoScrollEnabled && isManualBrowseMode && !isSelectionModeActive
