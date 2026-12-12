/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.automix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadataRetriever
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.exoplayer.offline.Download
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.constants.SmartDjPreAnalysisKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.SmartDjAnalysisEntity
import moe.rukamori.archivetune.downloads.LocalAudioFile
import moe.rukamori.archivetune.downloads.LocalAudioFiles
import moe.rukamori.archivetune.downloads.audioAnalysisDispatcher
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.utils.dataStore
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class SmartDjAnalysisPhase { Off, Idle, Waiting, Playback, Battery, Running, Finished }

data class SmartDjAnalysisStatus(
    val phase: SmartDjAnalysisPhase = SmartDjAnalysisPhase.Off,
    val completed: Int = 0,
    val total: Int = 0,
)

internal data class SmartDjConditions(
    val playing: Boolean,
    val saver: Boolean,
    val low: Boolean,
    val charging: Boolean,
    val foreground: Boolean,
    val deviceIdle: Boolean = false,
) {
    val pause: SmartDjAnalysisPhase?
        get() = when {
            playing -> SmartDjAnalysisPhase.Playback
            saver || low -> SmartDjAnalysisPhase.Battery
            deviceIdle || (!charging && !foreground) -> SmartDjAnalysisPhase.Waiting
            else -> null
        }
}

internal fun smartDjQueue(downloaded: Iterable<String>, cached: Iterable<String>): List<String> =
    (downloaded + cached).distinct().filter(String::isNotBlank)

internal suspend fun runSmartDjQueue(
    tracks: List<String>,
    throttle: suspend () -> Unit,
    progress: (Int) -> Unit,
    analyze: suspend (String) -> Boolean,
) {
    var waitBeforeNext = false
    for ((index, track) in tracks.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (waitBeforeNext) throttle()
        waitBeforeNext = analyze(track)
        currentCoroutineContext().ensureActive()
        progress(index + 1)
    }
}

@Singleton
class SmartDjPreAnalysis @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloads: Lazy<DownloadUtil>,
    private val localAudio: LocalAudioFiles,
    private val database: Lazy<MusicDatabase>,
) {
    private val playback = MutableStateFlow(false)
    private val state = MutableStateFlow(SmartDjAnalysisStatus())
    val status = state.asStateFlow()

    fun setPlaybackActive(active: Boolean) {
        playback.value = active
    }

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            context.dataStore.data.map { it[SmartDjPreAnalysisKey] == true }.distinctUntilChanged().collectLatest { enabled ->
                if (!enabled) {
                    state.value = SmartDjAnalysisStatus()
                    return@collectLatest
                }
                val inventory = downloads.get().downloads.map { items ->
                    items.values.filter { it.state == Download.STATE_COMPLETED }
                        .sortedWith(compareByDescending<Download> { it.updateTimeMs }.thenBy { it.request.id })
                        .map { it.request.id to it.updateTimeMs }
                }.distinctUntilChanged()
                val foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
                    .map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged()
                val conditions = combine(playback, powerConditions(), foreground) { playing, power, visible ->
                    power.copy(playing = playing, foreground = visible)
                }.distinctUntilChanged()
                val likes = database.get().likedSongIds().distinctUntilChanged()
                combine(conditions, inventory, likes) { power, items, liked -> Triple(power, items, liked) }
                    .collectLatest { (conditions, _, liked) ->
                        val pause = conditions.pause
                        if (pause != null) {
                            state.value = SmartDjAnalysisStatus(pause)
                        } else {
                            state.value = SmartDjAnalysisStatus(SmartDjAnalysisPhase.Idle)
                            delay(5_000)
                            withContext(audioAnalysisDispatcher) { analyzeAvailable(liked, conditions) }
                        }
                    }
            }
        }
    }

    suspend fun cacheCoverage(): SmartDjCacheCoverage = withContext(Dispatchers.IO) {
        val library = database.get()
        smartDjCoverage(library.likedSongIds().first(), library::smartDjAnalysisPage) { source(it)?.fingerprint }
    }

    suspend fun restore(trackId: String): AutoMixAnalysis? {
        return try {
            withContext(Dispatchers.IO) {
                val entry = database.get().smartDjAnalysis(trackId) ?: return@withContext null
                entry.restoreFor(source(trackId)?.fingerprint)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun source(trackId: String): LocalAudioFile? {
        val items = downloads.get().downloads.value
        return DownloadSourceConfig.songIdToDownloadIds(trackId).mapNotNull(items::get)
            .sortedByDescending { it.updateTimeMs }.firstNotNullOfOrNull(localAudio::download)
            ?: localAudio.playback(trackId)
    }

    private suspend fun analyzeAvailable(liked: List<String>, conditions: SmartDjConditions) {
        val library = database.get()
        val downloaded = downloads.get().downloads.value.values.filter { it.state == Download.STATE_COMPLETED }
            .sortedByDescending { it.updateTimeMs }.map { DownloadSourceConfig.downloadIdToSongId(it.request.id) }
        val cached = localAudio.playbackKeys()
        val ids = mutableListOf<String>()
        smartDjCoverage(
            smartDjQueue(downloaded, liked.filter { it in cached }),
            library::smartDjAnalysisPage,
            onPending = { ids += it },
        ) { source(it)?.fingerprint }
        if (ids.isEmpty()) {
            state.value = SmartDjAnalysisStatus(SmartDjAnalysisPhase.Finished)
            return
        }
        val total = ids.size
        state.value = SmartDjAnalysisStatus(SmartDjAnalysisPhase.Running, total = total)
        AutoMixAnalyzer(context, resolveStreamUrl = { null }).use { analyzer ->
            analyzer.performanceMode = AutoMixPerformanceMode.EFFICIENT
            for (offset in ids.indices step SMART_DJ_BATCH_LIMIT) {
                if (offset > 0) delay(5_000)
                val batch = smartDjBatch(ids.subList(offset, total), conditions)
                runSmartDjQueue(
                    tracks = batch,
                    throttle = { delay(750) },
                    progress = { state.value = SmartDjAnalysisStatus(SmartDjAnalysisPhase.Running, offset + it, total) },
                ) { trackId ->
                    val audio = source(trackId) ?: return@runSmartDjQueue false
                    val song = library.getSongById(trackId)
                    if (song?.song?.isPodcast == true) return@runSmartDjQueue false
                    try {
                        val result = localAudio.read(audio) { file ->
                            val durationMs = song?.song?.duration?.takeIf { it > 0 }?.times(1_000L)
                                ?: readDuration(file)
                            durationMs?.let { analyzer.analyzeLocal(trackId, file, it) }
                        }
                        currentCoroutineContext().ensureActive()
                        if (result != null && source(trackId)?.fingerprint == audio.fingerprint) {
                            val payload = analysisJson.encodeToString(AutoMixAnalysis.serializer(), result)
                            library.upsertSmartDjAnalysis(SmartDjAnalysisEntity(trackId, audio.fingerprint, payload))
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A span can disappear while the cache evicts files or a download is removed.
                    }
                    true
                }
            }
        }
        state.value = SmartDjAnalysisStatus(SmartDjAnalysisPhase.Finished, total, total)
    }

    private fun readDuration(file: File): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 }
        } finally {
            retriever.release()
        }
    }

    private fun powerConditions() = callbackFlow {
        val power = context.getSystemService(PowerManager::class.java)
        var low = false
        var charging = false
        fun publish(intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                low = !charging && level >= 0 && scale > 0 && level * 100 <= scale * 20
            }
            trySend(
                SmartDjConditions(
                    playing = false,
                    saver = power?.isPowerSaveMode == true,
                    low = low,
                    charging = charging,
                    foreground = false,
                    deviceIdle = power?.isDeviceIdleMode == true,
                ),
            )
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = publish(intent)
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
        }
        publish(ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED))
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()
}
