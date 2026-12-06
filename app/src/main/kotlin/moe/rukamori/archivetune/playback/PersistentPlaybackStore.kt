/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import moe.rukamori.archivetune.models.PersistPlayerState
import moe.rukamori.archivetune.models.PersistQueue
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Orders playback persistence across service instances in the app process. */
internal class PersistentPlaybackStore(private val directory: File) {
    fun read(): ListenableFuture<Pair<PersistQueue?, PersistPlayerState?>> =
        executor.submit(Callable {
            val queue = readObject<PersistQueue>(QUEUE_FILE)
            val state = queue?.playerState ?: readObject<PersistPlayerState>(LEGACY_PLAYER_STATE_FILE)
            queue to state
        })

    fun save(queue: PersistQueue): ListenableFuture<*> =
        executor.submit {
            val file = directory.resolve(QUEUE_FILE)
            val temp = directory.resolve("$QUEUE_FILE.tmp")
            try {
                FileOutputStream(temp).use { stream ->
                    ObjectOutputStream(stream).use { output ->
                        output.writeObject(queue)
                        output.flush()
                        stream.fd.sync()
                    }
                }
                Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (error: Exception) {
                temp.delete()
                Timber.w(error, "Failed to write saved playback queue")
            }
        }

    fun clear(): ListenableFuture<*> =
        executor.submit {
            for (fileName in listOf(QUEUE_FILE, LEGACY_PLAYER_STATE_FILE, LEGACY_AUTOMIX_FILE)) {
                for (file in listOf(directory.resolve(fileName), directory.resolve("$fileName.tmp"))) {
                    if (file.exists() && !file.delete()) Timber.w("Failed to delete %s", file.name)
                }
            }
        }

    private inline fun <reified T> readObject(fileName: String): T? {
        val file = directory.resolve(fileName)
        if (!file.isFile) return null
        return try {
            file.inputStream().use { stream ->
                ObjectInputStream(stream).use { it.readObject() as? T }
            }
        } catch (error: Exception) {
            Timber.w(error, "Failed to read %s", fileName)
            null
        }
    }

    companion object {
        const val QUEUE_FILE = "persistent_queue.data"
        internal const val LEGACY_PLAYER_STATE_FILE = "persistent_player_state.data"
        private const val LEGACY_AUTOMIX_FILE = "persistent_automix.data"

        private val executor = MoreExecutors.listeningDecorator(
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "playback-persistence").apply { isDaemon = true }
            },
        )
    }
}
