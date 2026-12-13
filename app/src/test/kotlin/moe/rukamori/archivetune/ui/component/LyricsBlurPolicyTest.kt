package moe.rukamori.archivetune.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsBlurPolicyTest {
    @Test
    fun playingAndFollowingActiveLine_allowsBlurForDistantLinesAndZeroForActiveLine() {
        assertFalse(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
                isAutoScrollEnabled = true,
                isUserScrolling = false,
                isManualBrowseMode = false,
                isLineActive = true,
            ),
        )
        assertTrue(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
                isAutoScrollEnabled = true,
                isUserScrolling = false,
                isManualBrowseMode = false,
                isLineActive = false,
            ),
        )

        assertEquals(
            0f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 0,
                blurMultiplier = 1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
        assertEquals(
            1.5f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 1,
                blurMultiplier = 1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
        assertEquals(
            3.5f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 2,
                blurMultiplier = 1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
        assertEquals(
            7.5f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 4,
                blurMultiplier = 1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
    }

    @Test
    fun playingAndFollowingActiveLine_scalesBlurByPresetMultiplierAndCapsAtTenDp() {
        // READING (0.7f), FOCUS (1.0f), STAGE (1.35f -> capped at 10dp instead of 10.125dp)
        assertEquals(
            5.25f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 3,
                blurMultiplier = 0.7f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
        assertEquals(
            10f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 5,
                blurMultiplier = 1.35f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
        assertEquals(
            0f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 3,
                blurMultiplier = -1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
            0.001f,
        )
    }

    @Test
    fun pausedAtActiveLine_disablesBlurForAllLines() {
        for (distance in 0..5) {
            assertFalse(
                shouldApplyLyricsDistanceBlur(
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = false,
                    isAutoScrollEnabled = true,
                    isUserScrolling = false,
                    isManualBrowseMode = false,
                    isLineActive = distance == 0,
                ),
            )
            assertEquals(
                0f,
                computeLyricsLineBlurRadius(
                    distanceFromActive = distance,
                    blurMultiplier = 1.35f,
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = false,
                    isAutoScrollEnabled = true,
                    isUserScrolling = false,
                    isManualBrowseMode = false,
                ),
                0.001f,
            )
        }
    }

    @Test
    fun pausedAndScrolledAway_disablesBlurForAllLinesAndKeepsContrastReadable() {
        for (distance in 0..5) {
            assertEquals(
                0f,
                computeLyricsLineBlurRadius(
                    distanceFromActive = distance,
                    blurMultiplier = 1f,
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = false,
                    isAutoScrollEnabled = true,
                    isUserScrolling = false,
                    isManualBrowseMode = true,
                ),
                0.001f,
            )
        }

        assertEquals(
            0.84f,
            computeLyricsInactiveLineAlpha(
                distanceFromActive = 1,
                nearInactiveAlpha = 0.50f,
                midInactiveAlpha = 0.35f,
                farInactiveAlpha = 0.25f,
                isPlaying = false,
                isManualBrowseMode = true,
            ),
            0.001f,
        )
        assertEquals(
            0.68f,
            computeLyricsInactiveLineAlpha(
                distanceFromActive = 4,
                nearInactiveAlpha = 0.50f,
                midInactiveAlpha = 0.35f,
                farInactiveAlpha = 0.25f,
                isPlaying = false,
                isManualBrowseMode = true,
            ),
            0.001f,
        )
    }

    @Test
    fun playingAndActivelyDragging_disablesBlurForAllLines() {
        for (distance in 0..5) {
            assertFalse(
                shouldApplyLyricsDistanceBlur(
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = true,
                    isAutoScrollEnabled = true,
                    isUserScrolling = true,
                    isManualBrowseMode = false,
                    isLineActive = distance == 0,
                ),
            )
            assertEquals(
                0f,
                computeLyricsLineBlurRadius(
                    distanceFromActive = distance,
                    blurMultiplier = 1f,
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = true,
                    isAutoScrollEnabled = true,
                    isUserScrolling = true,
                    isManualBrowseMode = false,
                ),
                0.001f,
            )
        }
    }

    @Test
    fun playingAndLiftedFingerWhileScrolledAway_keepsBlurZeroAndDoesNotAutoResume() {
        // User lifted finger after scrolling away: isUserScrolling = false, isManualBrowseMode = true
        for (distance in 0..5) {
            assertFalse(
                shouldApplyLyricsDistanceBlur(
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = true,
                    isAutoScrollEnabled = true,
                    isUserScrolling = false,
                    isManualBrowseMode = true,
                    isLineActive = distance == 0,
                ),
            )
            assertEquals(
                0f,
                computeLyricsLineBlurRadius(
                    distanceFromActive = distance,
                    blurMultiplier = 1.35f,
                    isBlurEnabled = true,
                    animationsDisabled = false,
                    isSynced = true,
                    isPlaying = true,
                    isAutoScrollEnabled = true,
                    isUserScrolling = false,
                    isManualBrowseMode = true,
                ),
                0.001f,
            )
        }

        // Jump button stays visible
        assertTrue(
            shouldShowLyricsJumpToCurrentButton(
                isSynced = true,
                isAutoScrollEnabled = true,
                isManualBrowseMode = true,
                isSelectionModeActive = false,
            ),
        )

        // Active line is off-screen or outside follow zone -> auto-follow must NOT resume
        assertFalse(
            isLyricsActiveLineInFollowZone(
                activeItemOffset = null,
                expectedItemOffset = 300,
                tolerancePx = 120,
            ),
        )
        assertFalse(
            isLyricsActiveLineInFollowZone(
                activeItemOffset = 720,
                expectedItemOffset = 300,
                tolerancePx = 120,
                canScrollBackward = true,
                canScrollForward = true,
            ),
        )
        assertFalse(
            shouldResumeLyricsAutoFollowAfterSettle(
                isManualBrowseMode = true,
                isAutoScrollEnabled = true,
                isScrollInProgress = false,
                isSelectionModeActive = false,
                isActiveLineInFollowZone = false,
            ),
        )
    }

    @Test
    fun playingAndUserTapsJumpToCurrentLine_reEnablesBlurForDistantLinesAndHidesButton() {
        // Jumping clears manual browse mode and user scrolling
        val manualBrowseAfterJump = false
        val userScrollingAfterJump = false

        assertFalse(
            shouldShowLyricsJumpToCurrentButton(
                isSynced = true,
                isAutoScrollEnabled = true,
                isManualBrowseMode = manualBrowseAfterJump,
                isSelectionModeActive = false,
            ),
        )
        assertEquals(
            0f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 0,
                blurMultiplier = 1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
                isUserScrolling = userScrollingAfterJump,
                isManualBrowseMode = manualBrowseAfterJump,
            ),
            0.001f,
        )
        assertEquals(
            3.5f,
            computeLyricsLineBlurRadius(
                distanceFromActive = 2,
                blurMultiplier = 1f,
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
                isUserScrolling = userScrollingAfterJump,
                isManualBrowseMode = manualBrowseAfterJump,
            ),
            0.001f,
        )
        assertEquals(
            0.25f,
            computeLyricsInactiveLineAlpha(
                distanceFromActive = 4,
                nearInactiveAlpha = 0.50f,
                midInactiveAlpha = 0.35f,
                farInactiveAlpha = 0.25f,
                isPlaying = true,
                isManualBrowseMode = manualBrowseAfterJump,
                isUserScrolling = userScrollingAfterJump,
            ),
            0.001f,
        )
    }

    @Test
    fun followZoneAndSettleLogic_resumesOnlyWhenSettledBackOnActiveLine() {
        // Settled back within tolerance
        assertTrue(
            isLyricsActiveLineInFollowZone(
                activeItemOffset = 380,
                expectedItemOffset = 300,
                tolerancePx = 120,
            ),
        )
        assertTrue(
            shouldResumeLyricsAutoFollowAfterSettle(
                isManualBrowseMode = true,
                isAutoScrollEnabled = true,
                isScrollInProgress = false,
                isSelectionModeActive = false,
                isActiveLineInFollowZone = true,
            ),
        )

        // Clamped at top edge while active line is near start of track
        assertTrue(
            isLyricsActiveLineInFollowZone(
                activeItemOffset = 40,
                expectedItemOffset = 300,
                tolerancePx = 120,
                canScrollBackward = false,
                canScrollForward = true,
            ),
        )

        // Clamped at bottom edge while active line is near end of track
        assertTrue(
            isLyricsActiveLineInFollowZone(
                activeItemOffset = 750,
                expectedItemOffset = 300,
                tolerancePx = 120,
                canScrollBackward = true,
                canScrollForward = false,
            ),
        )

        // User scrolled all the way to the top while active line is still below at end of list -> NOT in follow zone
        assertFalse(
            isLyricsActiveLineInFollowZone(
                activeItemOffset = 800,
                expectedItemOffset = 300,
                tolerancePx = 120,
                canScrollBackward = false,
                canScrollForward = true,
            ),
        )

        // Still flinging or in selection mode -> must NOT resume auto-follow
        assertFalse(
            shouldResumeLyricsAutoFollowAfterSettle(
                isManualBrowseMode = true,
                isAutoScrollEnabled = true,
                isScrollInProgress = true,
                isSelectionModeActive = false,
                isActiveLineInFollowZone = true,
            ),
        )
        assertFalse(
            shouldResumeLyricsAutoFollowAfterSettle(
                isManualBrowseMode = true,
                isAutoScrollEnabled = true,
                isScrollInProgress = false,
                isSelectionModeActive = true,
                isActiveLineInFollowZone = true,
            ),
        )
    }

    @Test
    fun edgeGuards_disableBlurAndHideJumpButtonAppropriately() {
        // Blur preference off
        assertFalse(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = false,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
            ),
        )
        // Animations disabled / reduced motion
        assertFalse(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = true,
                animationsDisabled = true,
                isSynced = true,
                isPlaying = true,
            ),
        )
        // Unsynced lyrics
        assertFalse(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = false,
                isPlaying = true,
            ),
        )
        // Auto-scroll disabled
        assertFalse(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
                isAutoScrollEnabled = false,
            ),
        )
        // Selected line in selection mode stays sharp
        assertFalse(
            shouldApplyLyricsDistanceBlur(
                isBlurEnabled = true,
                animationsDisabled = false,
                isSynced = true,
                isPlaying = true,
                isLineSelectedInSelectionMode = true,
            ),
        )

        // Jump button hidden when unsynced, auto-scroll disabled, or selection mode active
        assertFalse(
            shouldShowLyricsJumpToCurrentButton(
                isSynced = false,
                isAutoScrollEnabled = true,
                isManualBrowseMode = true,
            ),
        )
        assertFalse(
            shouldShowLyricsJumpToCurrentButton(
                isSynced = true,
                isAutoScrollEnabled = false,
                isManualBrowseMode = true,
            ),
        )
        assertFalse(
            shouldShowLyricsJumpToCurrentButton(
                isSynced = true,
                isAutoScrollEnabled = true,
                isManualBrowseMode = true,
                isSelectionModeActive = true,
            ),
        )
    }
}
