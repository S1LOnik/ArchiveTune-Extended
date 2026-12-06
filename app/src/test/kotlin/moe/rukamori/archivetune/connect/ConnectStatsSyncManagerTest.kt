/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.connect

import moe.rukamori.archivetune.connect.ConnectStatsSyncManager.CompositeCursor
import moe.rukamori.archivetune.db.entities.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ConnectStatsSyncManagerTest {
    @Test
    fun `filterOutboundEvents drops remote desktop events even with future clock skew`() {
        val androidDeviceId = "android-phone-1"
        val desktopDeviceId = "desktop-pc-99"
        val now = LocalDateTime.of(2026, 12, 6, 22, 0, 0)

        val candidates =
            listOf(
                Event(
                    id = 1L,
                    songId = "song-a",
                    timestamp = now,
                    playTime = 60_000L,
                    eventUuid = "uuid-android-1",
                    sourceDeviceId = androidDeviceId,
                    updatedAtMs = 1_000L,
                ),
                // Echoed Desktop event whose updatedAtMs is far ahead of Android's cursor
                Event(
                    id = 2L,
                    songId = "song-b",
                    timestamp = now,
                    playTime = 120_000L,
                    eventUuid = "uuid-desktop-echo",
                    sourceDeviceId = desktopDeviceId,
                    updatedAtMs = 999_999L,
                ),
                // Legacy row without eventUuid should not be exported prematurely
                Event(
                    id = 3L,
                    songId = "song-c",
                    timestamp = now,
                    playTime = 30_000L,
                    eventUuid = null,
                    sourceDeviceId = androidDeviceId,
                    updatedAtMs = 2_000L,
                ),
            )

        val exported = ConnectStatsSyncManager.filterOutboundEvents(candidates, androidDeviceId)
        assertEquals(listOf("uuid-android-1"), exported.map { it.eventUuid })
    }

    @Test
    fun `evaluatePlayTimeMerge performs monotonic max merge and reports accurate deltas`() {
        val initial =
            ConnectStatsSyncManager.evaluatePlayTimeMerge(
                existingPlayTimeMs = 12_000L,
                existingUpdatedAtMs = 5_000L,
                incomingPlayTimeMs = 45_000L,
                incomingUpdatedAtMs = 4_000L, // skewed earlier clock, larger playTime
            )
        assertTrue(initial.shouldUpdate)
        assertEquals(45_000L, initial.mergedPlayTimeMs)
        assertEquals(33_000L, initial.deltaPlayTimeMs)
        assertEquals(5_000L, initial.mergedUpdatedAtMs)

        // Stale / smaller playTime with later updatedAtMs must not regress playTime
        val stale =
            ConnectStatsSyncManager.evaluatePlayTimeMerge(
                existingPlayTimeMs = 45_000L,
                existingUpdatedAtMs = 5_000L,
                incomingPlayTimeMs = 30_000L,
                incomingUpdatedAtMs = 9_000L,
            )
        assertFalse(stale.shouldUpdate)
        assertEquals(45_000L, stale.mergedPlayTimeMs)
        assertEquals(0L, stale.deltaPlayTimeMs)
    }

    @Test
    fun `advanceCompositeCursor breaks same-millisecond ties monotonically by id`() {
        val now = LocalDateTime.of(2026, 12, 6, 22, 5, 0)
        val batch1 =
            listOf(
                Event(id = 10L, songId = "s1", timestamp = now, playTime = 10_000L, eventUuid = "u1", sourceDeviceId = "p1", updatedAtMs = 5_000L),
                Event(id = 11L, songId = "s2", timestamp = now, playTime = 20_000L, eventUuid = "u2", sourceDeviceId = "p1", updatedAtMs = 5_000L),
            )
        val cursor1 = ConnectStatsSyncManager.advanceCompositeCursor(CompositeCursor(0L, 0L), batch1)
        assertEquals(CompositeCursor(updatedAtMs = 5_000L, id = 11L), cursor1)

        val batch2 =
            listOf(
                Event(id = 12L, songId = "s3", timestamp = now, playTime = 30_000L, eventUuid = "u3", sourceDeviceId = "p1", updatedAtMs = 5_000L),
            )
        val cursor2 = ConnectStatsSyncManager.advanceCompositeCursor(cursor1, batch2)
        assertEquals(CompositeCursor(updatedAtMs = 5_000L, id = 12L), cursor2)
    }

    @Test
    fun `computeBackfillTimestamp guarantees monotonic increasing values across rows`() {
        val t0 = ConnectStatsSyncManager.computeBackfillTimestamp(existingUpdatedAtMs = 0L, batchBaseNowMs = 1_000L, indexInBatch = 0)
        val t1 = ConnectStatsSyncManager.computeBackfillTimestamp(existingUpdatedAtMs = 0L, batchBaseNowMs = 1_000L, indexInBatch = 1)
        val tExisting = ConnectStatsSyncManager.computeBackfillTimestamp(existingUpdatedAtMs = 5_000L, batchBaseNowMs = 1_000L, indexInBatch = 2)
        assertEquals(1_000L, t0)
        assertEquals(1_001L, t1)
        assertEquals(5_000L, tExisting)
        assertTrue(t1 > t0)
    }

    @Test
    fun `bilateral sync simulation under 2-hour clock skew loses zero plays and creates zero echoes`() {
        val phoneId = "phone-1"
        val pcId = "pc-1"
        val twoHoursMs = 2 * 60 * 60 * 1_000L
        val phoneClockBase = 1_700_000_000_000L
        val pcClockBase = phoneClockBase - twoHoursMs // PC clock lags behind phone by 2 hours
        val ts = LocalDateTime.of(2026, 12, 6, 22, 10, 0)

        // Phone plays a track offline while PC clock is behind
        val phoneDb =
            mutableListOf(
                Event(
                    id = 1L,
                    songId = "song-phone",
                    timestamp = ts,
                    playTime = 95_000L,
                    eventUuid = "uuid-phone-1",
                    sourceDeviceId = phoneId,
                    updatedAtMs = phoneClockBase,
                ),
            )
        // Server has a PC play stamped with lagged PC clock + imported future-skewed event
        val pcDb =
            mutableMapOf(
                "uuid-pc-1" to
                    Event(
                        id = 100L,
                        songId = "song-pc",
                        timestamp = ts,
                        playTime = 40_000L,
                        eventUuid = "uuid-pc-1",
                        sourceDeviceId = pcId,
                        updatedAtMs = pcClockBase,
                    ),
            )

        var phoneLocalCursor = CompositeCursor(0L, 0L)

        // Step 1: Phone pulls from PC BEFORE sending, OR receives PC event stamped in local clock > serverCursor
        val importedOnPhone =
            Event(
                id = 2L,
                songId = "song-pc",
                timestamp = ts,
                playTime = 40_000L,
                eventUuid = "uuid-pc-1",
                sourceDeviceId = pcId,
                updatedAtMs = phoneClockBase + 5_000L,
            )
        phoneDb += importedOnPhone

        // Step 2: Phone exports its local cursor candidates — filterOutboundEvents must exclude imported PC row!
        val outbound =
            ConnectStatsSyncManager.filterOutboundEvents(
                candidates =
                    phoneDb.filter {
                        it.updatedAtMs > phoneLocalCursor.updatedAtMs ||
                            (it.updatedAtMs == phoneLocalCursor.updatedAtMs && it.id > phoneLocalCursor.id)
                    },
                localDeviceId = phoneId,
            )
        assertEquals(listOf("uuid-phone-1"), outbound.map { it.eventUuid })

        outbound.forEach { ev ->
            val existing = pcDb[ev.eventUuid!!]
            if (existing == null) {
                pcDb[ev.eventUuid!!] = ev
            } else {
                val merge =
                    ConnectStatsSyncManager.evaluatePlayTimeMerge(
                        existing.playTime,
                        existing.updatedAtMs,
                        ev.playTime,
                        ev.updatedAtMs,
                    )
                if (merge.shouldUpdate) {
                    pcDb[ev.eventUuid!!] = existing.copy(playTime = merge.mergedPlayTimeMs, updatedAtMs = merge.mergedUpdatedAtMs)
                }
            }
        }
        phoneLocalCursor = ConnectStatsSyncManager.advanceCompositeCursor(phoneLocalCursor, outbound)

        // Verify both tracks exist on PC, PC never overwrote or dropped lagged play, and second outbound round is empty
        assertEquals(setOf("uuid-phone-1", "uuid-pc-1"), pcDb.keys)
        val secondOutbound =
            ConnectStatsSyncManager.filterOutboundEvents(
                candidates =
                    phoneDb.filter {
                        it.updatedAtMs > phoneLocalCursor.updatedAtMs ||
                            (it.updatedAtMs == phoneLocalCursor.updatedAtMs && it.id > phoneLocalCursor.id)
                    },
                localDeviceId = phoneId,
            )
        assertTrue(secondOutbound.isEmpty())
    }
}
