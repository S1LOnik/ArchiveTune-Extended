/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.models.PersistPlayerState
import moe.rukamori.archivetune.models.PersistQueue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.ObjectOutputStream
import java.util.concurrent.TimeUnit

class PersistentPlaybackStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `restore accepts the legacy files then uses the complete newer snapshot`() {
        val directory = temp.newFolder()
        val store = PersistentPlaybackStore(directory)
        val oldQueue = queue("old", 0, 100)
        val oldState = state(0, 100)
        directory.resolve(PersistentPlaybackStore.QUEUE_FILE).writeObject(oldQueue)
        directory.resolve(PersistentPlaybackStore.LEGACY_PLAYER_STATE_FILE).writeObject(oldState)

        assertRestored(store, oldQueue, oldState)

        val expected = queue("latest", 1, 200).copy(playerState = state(1, 200))
        store.save(queue("first", 0, 150).copy(playerState = state(0, 150)))
        store.save(expected)

        assertRestored(store, expected)
    }

    @Test
    fun `clear waits behind older writes and a recreated store sees the cleared state`() {
        val directory = temp.newFolder()
        val firstStore = PersistentPlaybackStore(directory)
        directory.resolve(PersistentPlaybackStore.LEGACY_PLAYER_STATE_FILE).writeObject(state(0, 100))
        val queued = queue("queued", 0, 150).copy(playerState = state(0, 150))

        firstStore.save(queued)
        firstStore.clear()

        val recreatedStore = PersistentPlaybackStore(directory)
        assertEquals(null to null, recreatedStore.read().get(2, TimeUnit.SECONDS))
        recreatedStore.save(queued)
        assertRestored(recreatedStore, queued)
    }

    @Test
    fun `failed temporary write leaves the previous queue and player state together`() {
        val directory = temp.newFolder()
        val store = PersistentPlaybackStore(directory)
        val previous = queue("previous", 0, 100).copy(playerState = state(0, 100))
        store.save(previous).get(2, TimeUnit.SECONDS)
        directory.resolve("${PersistentPlaybackStore.QUEUE_FILE}.tmp").mkdir()

        store.save(queue("failed", 1, 200).copy(playerState = state(1, 200)))

        assertRestored(store, previous)
    }

    private fun assertRestored(
        store: PersistentPlaybackStore,
        expectedQueue: PersistQueue,
        expectedState: PersistPlayerState? = expectedQueue.playerState,
    ) {
        val (queue, state) = store.read().get(2, TimeUnit.SECONDS)
        val restoredQueue = checkNotNull(queue)
        assertEquals(expectedQueue.queueType::class, restoredQueue.queueType::class)
        assertEquals(expectedQueue, restoredQueue.copy(queueType = expectedQueue.queueType))
        assertEquals(expectedState, state)
    }

    private fun queue(title: String, index: Int, position: Long) =
        PersistQueue(title = title, items = emptyList(), mediaItemIndex = index, position = position)

    private fun state(index: Int, position: Long) =
        PersistPlayerState(
            playWhenReady = false,
            repeatMode = 0,
            shuffleModeEnabled = false,
            volume = 0.5f,
            currentPosition = position,
            currentMediaItemIndex = index,
            playbackState = 3,
        )

    private fun File.writeObject(value: Any) {
        ObjectOutputStream(outputStream()).use { it.writeObject(value) }
    }
}
