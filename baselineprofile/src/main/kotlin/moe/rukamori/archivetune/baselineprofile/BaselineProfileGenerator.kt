/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates an ART Baseline Profile covering ArchiveTune's primary cold-start
 * and playback hot paths:
 *  1. Cold start -> initial home feed composition
 *  2. Library tab browse & scroll
 *  3. Mini-player / player sheet open (when a track is active or queued)
 *  4. Lyrics surface scroll (when lyrics are available)
 *
 * Run on a connected device/emulator (non-debuggable release/nightly build):
 *   ./gradlew :app:generateGmsMobileArm64ReleaseBaselineProfile
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        val packageName =
            InstrumentationRegistry.getArguments().getString("targetAppId")
                ?: throw IllegalStateException("targetAppId instrumentation argument is required")

        rule.collect(
            packageName = packageName,
            includeInStartupProfile = true,
        ) {
            // 1. Cold start
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            // 2. Browse Library tab and scroll list
            val libraryTab =
                device.findObject(By.textContains("Library"))
                    ?: device.findObject(By.descContains("Library"))
            if (libraryTab != null) {
                libraryTab.click()
                device.waitForIdle()
            }
            val scrollable = device.findObject(By.scrollable(true))
            if (scrollable != null) {
                scrollable.setGestureMargin(device.displayWidth / 5)
                scrollable.fling(Direction.DOWN)
                device.waitForIdle()
                scrollable.fling(Direction.UP)
                device.waitForIdle()
            }

            // 3. Open Player sheet (best-effort when mini-player is visible)
            val miniPlayer =
                device.findObject(By.descContains("Play"))
                    ?: device.findObject(By.descContains("Pause"))
            if (miniPlayer != null) {
                // Tap above the bottom navigation area to expand the player if present.
                val bounds = miniPlayer.visibleBounds
                device.click(device.displayWidth / 2, bounds.centerY())
                device.wait(Until.hasObject(By.descContains("Lyrics")), 3_000L)
                device.waitForIdle()

                // 4. Open and scroll Lyrics view (best-effort when lyrics exist)
                val lyricsToggle =
                    device.findObject(By.descContains("Lyrics"))
                        ?: device.findObject(By.textContains("Lyrics"))
                if (lyricsToggle != null) {
                    lyricsToggle.click()
                    device.waitForIdle()
                    val lyricsScroller = device.findObject(By.scrollable(true))
                    if (lyricsScroller != null) {
                        lyricsScroller.setGestureMargin(device.displayWidth / 5)
                        lyricsScroller.scroll(Direction.DOWN, 0.8f)
                        device.waitForIdle()
                    }
                }
            }
        }
    }
}
