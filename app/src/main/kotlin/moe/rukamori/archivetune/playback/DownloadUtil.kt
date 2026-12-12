/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.database.DatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import moe.rukamori.archivetune.storage.StorageFolderKind
import moe.rukamori.archivetune.storage.StorageLocationRepository
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadProgress
import androidx.media3.exoplayer.offline.DownloaderFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.DownloadSource
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.constants.DownloadSourceKey
import moe.rukamori.archivetune.constants.DownloadSourceOrderKey
import moe.rukamori.archivetune.constants.TargetQualityCeiling
import moe.rukamori.archivetune.constants.TargetQualityCeilingKey
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.FormatEntity
import moe.rukamori.archivetune.db.entities.SongEntity
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.deezer.DeezerCrypto
import moe.rukamori.archivetune.deezer.DeezerDecryptingDataSource
import moe.rukamori.archivetune.di.DownloadCache
import moe.rukamori.archivetune.di.PlayerCache
import moe.rukamori.archivetune.downloads.DownloadProviderResolver
import moe.rukamori.archivetune.downloads.DownloadResolutionMetadata
import moe.rukamori.archivetune.downloads.DownloadedArtworkRepository
import moe.rukamori.archivetune.downloads.TrackExportManager
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.playback.stream.AudioStreamRequest
import moe.rukamori.archivetune.playback.stream.ResolveAudioStreamUseCase
import moe.rukamori.archivetune.playback.stream.ResolvedAudioStream
import moe.rukamori.archivetune.playback.stream.StreamPurpose
import moe.rukamori.archivetune.playback.stream.applyPlaybackAddressFamilyFallback
import moe.rukamori.archivetune.soundcloud.SoundCloudAudioProvider
import moe.rukamori.archivetune.tidal.TidalAudioProvider
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.YTPlayerUtils
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.enumPreference
import moe.rukamori.archivetune.utils.isLowDataModeActive
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.EOFException
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadUtil
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        val database: MusicDatabase,
        val databaseProvider: DatabaseProvider,
        @DownloadCache val downloadCache: Cache,
        @PlayerCache val playerCache: Cache,
        private val downloadedArtworkRepository: DownloadedArtworkRepository,
        private val resolveAudioStream: ResolveAudioStreamUseCase,
        private val trackExportManager: TrackExportManager,
    ) {
        private val audioQuality by enumPreference(context, AudioQualityKey, AudioQuality.AUTO)
        private val targetQualityCeiling by enumPreference(
            context,
            TargetQualityCeilingKey,
            TargetQualityCeiling.HI_RES_24,
        )
        private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val downloadExecutor = Executors.newFixedThreadPool(MAX_PARALLEL_DOWNLOADS)
        private val artworkJobs = mutableMapOf<String, Job>()
        private val downloadPreloadLock = Any()
        private val playbackCacheReuseIds = ConcurrentHashMap.newKeySet<String>()
        private val persistedMetadata = ConcurrentHashMap<String, DownloadMetadataSignature>()

        private var downloadPreloadTargetId: String? = null
        private var downloadPreloadJob: Job? = null

        private val mediaOkHttpClient: OkHttpClient by lazy {
            OkHttpClient
                .Builder()
                .proxy(YouTube.streamOkHttpProxy)
                .applyPlaybackAddressFamilyFallback(context)
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(DOWNLOAD_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .dispatcher(
                    okhttp3.Dispatcher().apply {
                        maxRequests = MAX_DOWNLOAD_HTTP_REQUESTS
                        maxRequestsPerHost = MAX_DOWNLOAD_HTTP_REQUESTS
                    },
                ).connectionPool(
                    ConnectionPool(
                        MAX_IDLE_DOWNLOAD_CONNECTIONS,
                        DOWNLOAD_CONNECTION_KEEP_ALIVE_MINUTES,
                        TimeUnit.MINUTES,
                    ),
                ).addInterceptor(SoundCloudAudioProvider.playbackHeaderInterceptor)
                    .addInterceptor { chain ->
                    val request = chain.request()
                    val host = request.url.host
                    val isYouTubeMediaHost =
                        host.endsWith("googlevideo.com") ||
                            host.endsWith("googleusercontent.com") ||
                            host.endsWith("youtube.com") ||
                            host.endsWith("youtube-nocookie.com") ||
                            host.endsWith("ytimg.com")

                    if (!isYouTubeMediaHost) return@addInterceptor chain.proceed(request)

                    val requestProfile = StreamClientUtils.resolveRequestProfile(request.url)
                    val requestBuilder = request.newBuilder()
                    if (request.header("User-Agent") == null) {
                        requestBuilder.header("User-Agent", requestProfile.userAgent)
                    }
                    if (request.header("Origin") == null && requestProfile.origin != null) {
                        requestBuilder.header("Origin", requestProfile.origin)
                    }
                    if (request.header("Referer") == null && requestProfile.referer != null) {
                        requestBuilder.header("Referer", requestProfile.referer)
                    }
                    chain.proceed(requestBuilder.build())
                }.build()
        }

        val downloads = MutableStateFlow<Map<String, Download>>(emptyMap())

        private val okHttpDataSourceFactory = OkHttpDataSource.Factory(mediaOkHttpClient)
        private val tidalDashDataSourceFactory = TidalProgressiveDashDataSource.Factory(mediaOkHttpClient)
        private val deezerDataSourceFactory = DeezerDecryptingDataSource.Factory(okHttpDataSourceFactory)

        private val schemeRoutingDataSourceFactory =
            DataSource.Factory {
                SchemeRoutingDataSource(
                    httpFactory = okHttpDataSourceFactory,
                    tidalDashFactory = tidalDashDataSourceFactory,
                    deezerFactory = deezerDataSourceFactory,
                )
            }

        internal val upgradeCacheDir get() = context.cacheDir

        internal suspend fun fetchUpgrade(uri: String, destination: java.io.File) {
            val source = schemeRoutingDataSourceFactory.createDataSource()
            try {
                val expected = source.open(DataSpec.Builder().setUri(uri).build())
                destination.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = source.read(buffer, 0, buffer.size)
                        if (size < 0) break
                        output.write(buffer, 0, size)
                    }
                    output.fd.sync()
                }
                check(expected < 0 || expected == destination.length())
            } finally {
                source.close()
            }
        }

        private val resolvedNetworkDataSourceFactory =
            ResolvingDataSource.Factory(
                schemeRoutingDataSourceFactory,
                ::resolveDownloadDataSpec,
            )

        private val invalidatingNetworkDataSourceFactory =
            DataSource.Factory {
                InvalidatingDataSource(
                    upstream = resolvedNetworkDataSourceFactory.createDataSource(),
                    onFailure = ::invalidateResolvedStream,
                )
            }

        private val playbackCacheDataSourceFactory =
            CacheDataSource
                .Factory()
                .setCache(playerCache)
                .setUpstreamDataSourceFactory(invalidatingNetworkDataSourceFactory)
                .setCacheWriteDataSinkFactory(null)
                .setFlags(FLAG_IGNORE_CACHE_ON_ERROR)

        private val downloadUpstreamDataSourceFactory =
            DataSource.Factory {
                CompletePlaybackCacheDataSource(
                    downloadCache = downloadCache,
                    playerCache = playerCache,
                    playbackCacheDataSourceFactory = playbackCacheDataSourceFactory,
                    networkDataSourceFactory = invalidatingNetworkDataSourceFactory,
                    playbackCacheReuseIds = playbackCacheReuseIds,
                    allowPlaybackCacheReuse = { downloadId ->
                        val songId = sourceSongId(downloadId)
                        val song = database.getSongByIdBlocking(songId)?.song
                        !packKey(downloadId) && targetQualityCeiling == TargetQualityCeiling.LOSSY &&
                            SpotifyPlaybackResolver.spotifyTrackId(songId) == null &&
                            song?.spotifyTrackId == null && song?.isrc == null &&
                            database.getTrackAuditBlocking(songId)?.isrc == null
                    },
                )
            }

        val downloadNotificationHelper =
            DownloadNotificationHelper(context, ExoDownloadService.CHANNEL_ID)

        private val downloaderFactory =
            DefaultDownloaderFactory(
                CacheDataSource
                    .Factory()
                    .setCache(downloadCache)
                    .setUpstreamDataSourceFactory(downloadUpstreamDataSourceFactory)
                    .setCacheWriteDataSinkFactory(
                        CacheDataSink.Factory()
                            .setCache(downloadCache)
                            .setBufferSize(DOWNLOAD_WRITE_BUFFER_SIZE),
                    ).setFlags(FLAG_IGNORE_CACHE_ON_ERROR),
                downloadExecutor,
            )

        private val packPreferences = context.getSharedPreferences("offline-packs", Context.MODE_PRIVATE)
        private val packJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        private val packLock = Any()
        private val submitted = ConcurrentHashMap.newKeySet<String>()
        val readyMinutes = MutableStateFlow<Int?>(null)

        private fun storedPack(pinned: Boolean): TripPack? =
            packPreferences.getString(if (pinned) "mix" else "trip", null)?.let {
                runCatching { packJson.decodeFromString(TripPack.serializer(), it) }.getOrNull()
            }

        private fun verifiedSize(key: String): Long {
            val metadata = downloadCache.getContentMetadata(key)
            val length = ContentMetadata.getContentLength(metadata).takeIf { it > 0 }
                ?: metadata.get(DOWNLOAD_CONTENT_LENGTH_METADATA_KEY, -1L)
            return if (length > 0 && downloadCache.isCached(key, 0, length)) length else 0
        }

        fun playablePackKey(id: String): String? {
            for (pinned in listOf(true, false)) {
                val track = storedPack(pinned)?.decisions?.find {
                    it.reason in setOf("reuse", "pending", "download") && it.track.id == id &&
                        it.track.quality.equals(audioQuality.name, true)
                }?.track ?: continue
                val key = track.key(pinned)
                if (verifiedSize(key) == track.bytes) return key
                if (!pinned) currentSourceDownloadIds(id).firstOrNull { verifiedSize(it) == track.bytes }?.let { return it }
            }
            return null
        }

        private fun verifiedCopy(track: TripTrack, pinned: Boolean): Boolean {
            if (verifiedSize(track.key(true)) == track.bytes) return true
            return !pinned && (verifiedSize(track.key(false)) == track.bytes ||
                currentSourceDownloadIds(track.id).any { verifiedSize(it) == track.bytes })
        }

        private fun refreshPack() {
            downloadScope.launch {
                synchronized(packLock) {
                    val pack = storedPack(false) ?: return@synchronized
                    val tracks = runCatching { pack.selected(audioQuality.name) }.getOrDefault(emptyList())
                    readyMinutes.value = (tracks.filter { verifiedCopy(it, false) }.sumOf { it.durationMs } / 60_000).toInt()
                }
            }
        }

        fun queuePack(pack: TripPack) {
            downloadScope.launch {
                synchronized(packLock) {
                    val tracks = runCatching { pack.selected(audioQuality.name) }.getOrNull() ?: return@synchronized
                    val selected = tracks.map { it.key(pack.pinned) }.toSet()
                    val directory = StorageLocationRepository.cacheDirectory(context, StorageFolderKind.DOWNLOADS)
                    val usable = directory.usableSpace
                    var reserved = 0L
                    val requests = mutableListOf<DownloadRequest>()
                    for (track in tracks) {
                        if (verifiedCopy(track, pack.pinned)) continue
                        val key = track.key(pack.pinned)
                        val existing = downloadManager.downloadIndex.getDownload(key)
                        if (!canQueuePack(track.bytes, usable, reserved)) continue
                        reserved += track.bytes
                        if (key in submitted || (existing != null && existing.state != Download.STATE_FAILED)) continue
                        requests += DownloadRequest.Builder(key, track.id.toUri())
                            .setCustomCacheKey(key).setData(track.id.toByteArray()).build()
                    }
                    val previous = storedPack(pack.pinned)
                    packPreferences.edit().putString(if (pack.pinned) "mix" else "trip",
                        packJson.encodeToString(TripPack.serializer(), pack)).apply()
                    previous?.decisions?.filter { it.reason in setOf("reuse", "pending", "download") }
                        ?.map { it.track.key(pack.pinned) }?.filterNot { it in selected }?.forEach { key ->
                            DownloadService.sendRemoveDownload(context, ExoDownloadService::class.java, key, false)
                        }
                    requests.forEach {
                        DownloadService.sendAddDownload(context, ExoDownloadService::class.java, it, false)
                        submitted.add(it.id)
                    }
                    refreshPack()
                }
            }
        }

        val downloadManager: DownloadManager =
            DownloadManager(
                context,
                DefaultDownloadIndex(databaseProvider),
                DownloaderFactory { request ->
                    ResumingDownloader(request, downloaderFactory, ::resetDownloadContent)
                },
            ).apply {
                maxParallelDownloads = MAX_PARALLEL_DOWNLOADS
                minRetryCount = DOWNLOAD_MIN_RETRY_COUNT
                addListener(
                    object : DownloadManager.Listener {
                        override fun onInitialized(downloadManager: DownloadManager) {
                            refreshPack()
                            refreshActiveDownloadSnapshots()
                            updateNextDownloadPreload(downloadManager)
                        }

                        override fun onDownloadChanged(
                            downloadManager: DownloadManager,
                            download: Download,
                            finalException: Exception?,
                        ) {
                            submitted.remove(download.request.id)
                            refreshPack()
                            if (packKey(download.request.id)) {
                                updateNextDownloadPreload(downloadManager)
                                return
                            }
                            downloads.update { map ->
                                map.toMutableMap().apply {
                                    set(download.request.id, download.toProgressSnapshot())
                                }
                            }
                            if (download.state == Download.STATE_COMPLETED) {
                                playbackCacheReuseIds.remove(download.request.id)
                                downloadScope.launch {
                                    scheduleDownloadedArtwork(download.request.id).join()
                                    trackExportManager.processCompletedDownload(download.request.id)
                                }
                            } else if (download.state == Download.STATE_FAILED) {
                                playbackCacheReuseIds.remove(download.request.id)
                                invalidateResolvedStream(download.request.id)
                                Timber.tag(TAG).e(
                                    "Download failed for %s (reason=%d, bytes=%d, contentLength=%d, cause=%s)",
                                    download.request.id,
                                    download.failureReason,
                                    download.bytesDownloaded,
                                    download.contentLength,
                                    finalException.sanitizedCauseChain(),
                                )
                            }
                            updateNextDownloadPreload(downloadManager)
                        }

                        override fun onDownloadRemoved(
                            downloadManager: DownloadManager,
                            download: Download,
                        ) {
                            downloads.update { map -> map - download.request.id }
                            submitted.remove(download.request.id)
                            refreshPack()
                            if (packKey(download.request.id)) return
                            cancelDownloadedArtworkJob(download.request.id)
                            playbackCacheReuseIds.remove(download.request.id)
                            persistedMetadata.remove(download.request.id)
                            downloadScope.launch {
                                downloadedArtworkRepository.remove(download.request.id)
                                trackExportManager.removeManagedArtifacts(download.request.id)
                                database.deleteDownloadAudit(download.request.id)
                            }
                            updateNextDownloadPreload(downloadManager)
                        }
                    },
                )
            }

        init {
            downloadScope.launch {
                context.dataStore.data.map { it[AudioQualityKey] }.distinctUntilChanged().collect { refreshPack() }
            }
            downloadScope.launch {
                val result = mutableMapOf<String, Download>()
                downloadManager.downloadIndex.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) {
                        if (packKey(cursor.download.request.id)) continue
                        result[cursor.download.request.id] = cursor.download.toProgressSnapshot()
                    }
                }
                downloads.update { current ->
                    result.apply { putAll(current) }
                }
                downloadedArtworkRepository.retainForDownloads(result.keys)
                for (download in result.values) {
                    if (download.state == Download.STATE_COMPLETED) {
                        scheduleDownloadedArtwork(download.request.id).join()
                        val songId = sourceSongId(download.request.id)
                        if (database.getTrackAuditBlocking(songId)?.auditedAt == null) {
                            trackExportManager.processCompletedDownload(download.request.id)
                        }
                    }
                }
            }
            downloadScope.launch {
                while (isActive) {
                    delay(DOWNLOAD_PROGRESS_REFRESH_INTERVAL_MS)
                    refreshActiveDownloadSnapshots()
                }
            }
        }

        private fun refreshActiveDownloadSnapshots() {
            val activeDownloads = downloadManager.currentDownloads
            if (activeDownloads.isEmpty()) return
            downloads.update { current ->
                current.toMutableMap().apply {
                    activeDownloads.forEach { download ->
                        if (packKey(download.request.id)) return@forEach
                        set(download.request.id, download.toProgressSnapshot())
                    }
                }
            }
        }

        /**
         * The download request ID is a provider-scoped cache key.  Keeping this
         * distinct from the song ID prevents a stale stream/cache entry from a
         * different provider being reused for a new download.
         */
        data class DownloadTarget(
            val source: DownloadSource,
            val key: String,
            val legacyIds: List<String>,
        )

        fun currentSourceDownloadTarget(mediaId: String): DownloadTarget {
            // [FIX-ZCODE] Wave 9: SoundCloud tracks download through their own provider
            // resolver (progressive transcodings). Everything else still resolves through
            // the YouTube pipeline; YTM remains the safe fallback.
            if (mediaId.startsWith("soundcloud:")) {
                val key = DownloadSourceConfig.downloadCacheKey(DownloadSource.SOUNDCLOUD, mediaId)
                return DownloadTarget(
                    source = DownloadSource.SOUNDCLOUD,
                    key = key,
                    legacyIds = listOf(mediaId),
                )
            }
            val key = DownloadSourceConfig.downloadCacheKey(DownloadSource.YOUTUBE_MUSIC, mediaId)
            return DownloadTarget(
                source = DownloadSource.YOUTUBE_MUSIC,
                key = key,
                legacyIds = listOf(mediaId),
            )
        }

        fun currentSourceDownloadIds(mediaId: String): List<String> {
            val target = currentSourceDownloadTarget(mediaId)
            return (listOf(target.key) + target.legacyIds).distinct()
        }

        fun clearCurrentTargetCacheSpans(mediaId: String) {
            currentSourceDownloadIds(mediaId).forEach { key ->
                runCatching { downloadCache.removeResource(key) }
                runCatching { playerCache.removeResource(key) }
            }
        }

        private fun sourceSongId(downloadId: String): String =
            if (packKey(downloadId)) packSource(downloadId) else DownloadSourceConfig.downloadIdToSongId(downloadId)

        private fun invalidateResolvedStream(mediaId: String) =
            resolveAudioStream.invalidate(sourceSongId(mediaId), StreamPurpose.DOWNLOAD)

        private fun resetDownloadContent(mediaId: String) {
            (if (packKey(mediaId)) listOf(mediaId) else currentSourceDownloadIds(sourceSongId(mediaId))).forEach { key ->
                downloadCache.removeResource(key)
            }
            val mutations =
                ContentMetadataMutations()
                    .remove(DOWNLOAD_FORMAT_ID_METADATA_KEY)
                    .remove(DOWNLOAD_CONTENT_LENGTH_METADATA_KEY)
                    .remove(DOWNLOAD_SOURCE_METADATA_KEY)
            ContentMetadataMutations.setContentLength(mutations, C.LENGTH_UNSET.toLong())
            ContentMetadataMutations.setRedirectedUri(mutations, null)
            downloadCache.applyContentMetadataMutations(mediaId, mutations)
            playbackCacheReuseIds.remove(mediaId)
            persistedMetadata.remove(mediaId)
        }

        private fun resolveDownloadDataSpec(dataSpec: DataSpec): DataSpec {
            val downloadId = dataSpec.key ?: throw IOException("Download has no media id")
            val mediaId = sourceSongId(downloadId)
            // [FIX-ZCODE] Wave 9: SoundCloud downloads resolve through the SoundCloud
            // provider (progressive transcodings) instead of the YouTube pipeline.
            if (mediaId.startsWith("soundcloud:")) {
                return resolveSoundCloudDownloadDataSpec(dataSpec, downloadId, mediaId)
            }
            val nativeSpotifyId = SpotifyPlaybackResolver.spotifyTrackId(mediaId)
            val prefs = runCatching { runBlocking { context.dataStore.data.first() } }.getOrNull()
            val priorityOrder = DownloadProviderResolver.buildPriorityOrder(
                prefs?.get(DownloadSourceOrderKey), prefs?.get(DownloadSourceKey),
            )
            val ceiling = DownloadProviderResolver.parseQualityCeiling(prefs?.get(TargetQualityCeilingKey))

            val songWithArtists = database.getSongByIdBlocking(mediaId)
            val songTitle = songWithArtists?.song?.title?.takeIf { it.isNotBlank() } ?: mediaId
            val artists = songWithArtists?.artists?.map { it.name }?.filter { it.isNotBlank() }.orEmpty()
            val album = songWithArtists?.album?.title?.takeIf { it.isNotBlank() }
                ?: songWithArtists?.song?.albumName?.takeIf { it.isNotBlank() }
            val durationMs = songWithArtists?.song?.recordingDurationMs
                ?: songWithArtists?.song?.duration?.takeIf { it > 0 }?.times(1000L)
            val suppliedIsrc = songWithArtists?.song?.isrc ?: database.getTrackAuditBlocking(mediaId)?.isrc
            val isrc = if (ceiling == TargetQualityCeiling.LOSSY) suppliedIsrc else runBlocking {
                SpotifyPlaybackResolver.resolveIsrc(
                    nativeSpotifyId ?: songWithArtists?.song?.spotifyTrackId,
                    suppliedIsrc,
                    AntiRemixSwapGuard.Recording(songTitle, artists.joinToString(" "), durationMs),
                )
            }

            val pinnedFormatId =
                downloadCache
                    .getContentMetadata(downloadId)
                    .get(DOWNLOAD_FORMAT_ID_METADATA_KEY, -1L)
                    .takeIf { it > 0L }
                    ?.toInt()
                    ?: if (downloadCache.getCachedSpans(downloadId).isNotEmpty()) {
                        database.getFormatByIdBlocking(mediaId)?.itag?.takeIf { it > 0 }
                    } else {
                        null
                    }

            val resolution =
                DownloadProviderResolver.resolveForMedia(
                    mediaId = mediaId,
                    title = songTitle,
                    artists = artists,
                    album = album,
                    isrc = isrc,
                    durationMs = durationMs,
                    priorityOrder = priorityOrder,
                    targetCeiling = ceiling,
                    okHttpClient = mediaOkHttpClient,
                    cacheDir = context.cacheDir,
                    resolveYtmStream = {
                        resolveYtmStreamBlocking(
                            mediaId = mediaId,
                            title = songTitle,
                            artists = artists,
                            isSpotify = nativeSpotifyId != null,
                            durationMs = durationMs,
                            pinnedFormatId = pinnedFormatId,
                        )
                    },
                )

            verifyPackRendition(downloadId, resolution.contentLength)
            val metadata = downloadCache.getContentMetadata(downloadId)
            val previousLength =
                metadata.get(DOWNLOAD_CONTENT_LENGTH_METADATA_KEY, -1L)
                    .takeIf { it > 0L }
                    ?: ContentMetadata.getContentLength(metadata)
            val ytm = resolution.ytmResolvedStream
            val previousIdentity = metadata.get(DOWNLOAD_SOURCE_METADATA_KEY, "")
            val hasPartialData = downloadCache.getCachedSpans(downloadId).isNotEmpty()
            val identity = resolution.streamIdentity ?: resolution.sourceProvider
            val sourceChanged = hasPartialData && (
                (!previousIdentity.isNullOrEmpty() && previousIdentity != identity) ||
                    (previousIdentity.isNullOrEmpty() && (nativeSpotifyId != null || isrc != null))
            )
            val formatChanged =
                pinnedFormatId != null && ytm != null && ytm.formatId > 0 &&
                    pinnedFormatId != ytm.formatId
            val lengthChanged =
                previousLength > 0L && resolution.contentLength > 0L &&
                    previousLength != resolution.contentLength
            if (sourceChanged || formatChanged || lengthChanged) {
                throw DownloadContentChangedException()
            }
            val mutations = ContentMetadataMutations().set(DOWNLOAD_SOURCE_METADATA_KEY, identity)
            val formatIdToPin = ytm?.formatId ?: resolution.formatId ?: 0
            if (formatIdToPin > 0) {
                mutations.set(DOWNLOAD_FORMAT_ID_METADATA_KEY, formatIdToPin.toLong())
            }
            if (resolution.contentLength > 0L) {
                mutations.set(DOWNLOAD_CONTENT_LENGTH_METADATA_KEY, resolution.contentLength)
            }
            downloadCache.applyContentMetadataMutations(downloadId, mutations)
            if (!packKey(downloadId)) persistResolvedDownloadMetadata(mediaId, resolution, isrc)

            return dataSpec
                .buildUpon()
                .setUri(resolution.uri.toUri())
                .setKey(downloadId)
                .apply {
                    if (ytm != null && ytm.requestHeaders.isNotEmpty()) {
                        setHttpRequestHeaders(dataSpec.httpRequestHeaders + ytm.requestHeaders)
                    }
                    val remainingLength = resolution.contentLength - dataSpec.position
                    if (resolution.contentLength > 0L && remainingLength > 0L) {
                        setLength(
                            if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                                remainingLength
                            } else {
                                minOf(dataSpec.length, remainingLength)
                            },
                        )
                    }
                }.build()
        }

        private fun resolveYtmStreamBlocking(
            mediaId: String,
            title: String,
            artists: List<String>,
            isSpotify: Boolean,
            durationMs: Long?,
            pinnedFormatId: Int?,
        ): ResolvedAudioStream {
            val targetVideoId =
                if (isSpotify) {
                    runBlocking { SpotifyPlaybackResolver.findYouTubeMatch(title, artists, durationMs) }
                        ?: throw IOException("No matching YouTube recording for Spotify track $mediaId")
                } else {
                    mediaId
                }

            val baseRequest = createDownloadStreamRequest(targetVideoId)
            val request =
                if (pinnedFormatId != null && baseRequest.pinnedFormatId == null) {
                    baseRequest.copy(pinnedFormatId = pinnedFormatId)
                } else {
                    baseRequest
                }
            return try {
                resolveAudioStream.resolveBlocking(request).copy(resolvedMediaId = targetVideoId)
            } catch (exception: YTPlayerUtils.BotDetectionPlaybackException) {
                throw IOException("Download stream token resolution failed", exception)
            } catch (exception: YTPlayerUtils.BadStreamPlayerResponseException) {
                throw IOException("Download stream response was invalid", exception)
            }
        }

        private fun Download.toProgressSnapshot(): Download {
            val progressSnapshot =
                DownloadProgress().apply {
                    bytesDownloaded = this@toProgressSnapshot.bytesDownloaded
                    percentDownloaded = this@toProgressSnapshot.percentDownloaded
                }
            return Download(
                request,
                state,
                startTimeMs,
                updateTimeMs,
                contentLength,
                stopReason,
                failureReason,
                progressSnapshot,
            )
        }

        fun getDownload(songId: String): Flow<Download?> =
            downloads.map { downloadsById ->
                currentSourceDownloadIds(songId).firstNotNullOfOrNull { downloadsById[it] }
                    ?: DownloadSourceConfig.songIdToDownloadIds(songId).firstNotNullOfOrNull { downloadsById[it] }
                    ?: downloadsById[songId]
            }

        private fun resolveDownloadAudioQuality(lowDataModeActive: Boolean): AudioQuality =
            if (lowDataModeActive) AudioQuality.LOW else audioQuality

        private fun createDownloadStreamRequest(mediaId: String): AudioStreamRequest {
            val lowDataModeActive = context.isLowDataModeActive()
            val hasCachedContent = downloadCache.getCachedSpans(mediaId).isNotEmpty()
            val requiresSongMetadata = database.getSongByIdBlocking(mediaId) == null
            val pinnedFormatId =
                downloadCache
                    .getContentMetadata(mediaId)
                    .get(DOWNLOAD_FORMAT_ID_METADATA_KEY, -1L)
                    .takeIf { it > 0L }
                    ?.toInt()
                    ?: if (hasCachedContent) {
                        database.getFormatByIdBlocking(mediaId)?.itag?.takeIf { it > 0 }
                    } else {
                        null
                    }
            return AudioStreamRequest(
                mediaId = mediaId,
                quality = resolveDownloadAudioQuality(lowDataModeActive),
                networkMetered = lowDataModeActive,
                purpose = StreamPurpose.DOWNLOAD,
                authState = YouTube.currentPlaybackAuthState(),
                pinnedFormatId = pinnedFormatId,
                requiresSongMetadata = requiresSongMetadata,
            )
        }

        private fun updateNextDownloadPreload(downloadManager: DownloadManager) {
            val currentDownloads = downloadManager.currentDownloads
            val activeDownloadCount =
                currentDownloads.count { download ->
                    download.state == Download.STATE_DOWNLOADING ||
                        download.state == Download.STATE_RESTARTING
                }
            val nextTargetId =
                if (activeDownloadCount >= MAX_PARALLEL_DOWNLOADS) {
                    currentDownloads
                        .firstOrNull { download -> download.state == Download.STATE_QUEUED }
                        ?.request
                        ?.id
                } else {
                    null
                }
            val jobs =
                synchronized(downloadPreloadLock) {
                    if (downloadPreloadTargetId == nextTargetId) return

                    val previousJob = downloadPreloadJob
                    val nextJob =
                        nextTargetId?.let { mediaId ->
                            downloadScope.launch(start = CoroutineStart.LAZY) {
                                try {
                                    val request = createDownloadStreamRequest(sourceSongId(mediaId))
                                    if (resolveAudioStream.peek(request) == null) {
                                        resolveAudioStream.preload(request)
                                    }
                                } catch (exception: CancellationException) {
                                    throw exception
                                } catch (exception: Exception) {
                                    Timber.w(exception, "Failed to preload queued download stream for %s", mediaId)
                                } finally {
                                    val runningJob = currentCoroutineContext()[Job]
                                    synchronized(downloadPreloadLock) {
                                        if (downloadPreloadJob === runningJob) {
                                            downloadPreloadJob = null
                                        }
                                    }
                                }
                            }
                        }

                    downloadPreloadTargetId = nextTargetId
                    downloadPreloadJob = nextJob
                    previousJob to nextJob
                }
            jobs.first?.cancel()
            jobs.second?.start()
        }

        private fun verifyPackRendition(downloadId: String, length: Long) {
            if (packKey(downloadId)) {
                val pinned = downloadId.startsWith("mix:")
                val expected = storedPack(pinned)?.selected(audioQuality.name)?.find { it.key(pinned) == downloadId }
                val usable = StorageLocationRepository.cacheDirectory(context, StorageFolderKind.DOWNLOADS).usableSpace
                if (expected == null || length != expected.bytes || usable < expected.bytes) {
                    throw java.io.IOException("Pack rendition or available space changed")
                }
            }
        }

        private fun resolveSoundCloudDownloadDataSpec(
            dataSpec: DataSpec,
            downloadId: String,
            mediaId: String,
        ): DataSpec {
            val song = database.getSongByIdBlocking(mediaId)
            val title = song?.song?.title?.takeIf { it.isNotBlank() } ?: mediaId
            val artists = song?.artists?.map { it.name }?.takeIf { it.isNotEmpty() }.orEmpty()
            val durationMs = song?.song?.duration?.takeIf { it > 0 }?.times(1000L)
            val directStream =
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        SoundCloudAudioProvider.resolve(
                            query =
                                SoundCloudAudioProvider.Query(
                                    mediaId = mediaId,
                                    title = title,
                                    artists = artists,
                                    album = null,
                                    durationMs = durationMs,
                                ),
                        )
                    }
                }.getOrNull()
                    ?: throw IOException("Unable to resolve SoundCloud stream for download: $mediaId")
            if (directStream.mimeType == SoundCloudAudioProvider.HLS_MIME_TYPE) {
                throw IOException("SoundCloud HLS stream cannot be downloaded (no progressive transcoding): $mediaId")
            }
            verifyPackRendition(downloadId, directStream.contentLength ?: 0L)
            if (!packKey(downloadId)) persistSoundCloudDownloadMetadata(mediaId, directStream)
            // The resolved URI carries stream marker query params; the SoundCloud
            // interceptor on mediaOkHttpClient cleans them and adds playback headers.
            return dataSpec
                .buildUpon()
                .setUri(directStream.uri.toUri())
                .setKey(downloadId)
                .build()
        }

        private fun persistResolvedDownloadMetadata(
            mediaId: String,
            resolution: DownloadResolutionMetadata,
            isrc: String?,
        ) {
            try {
                val ytm = resolution.ytmResolvedStream
                val resolvedThumbnailUrl = ytm?.thumbnailUrl?.takeIf { it.isNotBlank() }
                val artworkUrls =
                    runBlocking {
                        database.withTransaction {
                            upsert(
                                FormatEntity(
                                    id = mediaId,
                                    itag = resolution.formatId ?: 0,
                                    mimeType = resolution.mimeType,
                                    codecs = resolution.codecs,
                                    bitrate = resolution.bitrateBps,
                                    sampleRate = resolution.sampleRate,
                                    contentLength = resolution.contentLength,
                                    loudnessDb = ytm?.loudnessDb,
                                    perceptualLoudnessDb = ytm?.perceptualLoudnessDb,
                                    playbackUrl = ytm?.playbackTrackingUrl,
                                    sourceProvider = resolution.sourceProvider,
                                ),
                            )

                            val now = LocalDateTime.now()
                            val existingSong = getSongByIdBlocking(mediaId)?.song
                            val updatedSong =
                                if (existingSong != null) {
                                    existingSong.copy(
                                        title =
                                            existingSong.title.takeIf { it.isNotBlank() }
                                                ?: resolution.matchedTitle
                                                ?: mediaId,
                                        thumbnailUrl =
                                            existingSong.thumbnailUrl?.takeIf { it.isNotBlank() }
                                                ?: resolvedThumbnailUrl,
                                        dateDownload = existingSong.dateDownload ?: now,
                                        isrc = isrc ?: existingSong.isrc,
                                    )
                                } else {
                                    SongEntity(
                                        id = mediaId,
                                        title = resolution.matchedTitle ?: ytm?.title ?: mediaId,
                                        duration = ytm?.durationSeconds ?: 0,
                                        thumbnailUrl = resolvedThumbnailUrl,
                                        dateDownload = now,
                                        isrc = isrc,
                                    )
                                }
                            upsert(updatedSong)

                            val existingAudit = getTrackAuditBlocking(mediaId)
                            val updatedAudit =
                                (existingAudit ?: TrackAuditEntity(songId = mediaId)).copy(
                                    container = resolution.container,
                                    codec = resolution.normalizedCodec,
                                    isrc = isrc ?: existingAudit?.isrc,
                                    sampleRate = resolution.sampleRate,
                                    bitDepth = resolution.bitDepth,
                                    bitrateKbps = resolution.bitrateKbps.takeIf { it > 0 },
                                    fileSizeBytes = resolution.contentLength.takeIf { it > 0L },
                                    sourceProvider = resolution.sourceProvider,
                                    targetQualityCeiling = resolution.targetCeiling.name,
                                    isDowngraded = resolution.isDowngraded,
                                    downgradeReason = resolution.downgradeReason,
                                    updatedAt = System.currentTimeMillis(),
                                )
                            upsert(updatedAudit)

                            listOf(updatedSong.thumbnailUrl, resolvedThumbnailUrl)
                        }
                    }
                scheduleDownloadedArtwork(mediaId, artworkUrls)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Timber.w(exception, "Failed to persist resolved download metadata for %s", mediaId)
            }
        }

        private fun persistSoundCloudDownloadMetadata(
            mediaId: String,
            directStream: moe.rukamori.archivetune.audiosource.DirectStream,
        ) {
            downloadScope.launch {
                try {
                    database.withTransaction {
                        val now = LocalDateTime.now()
                        val existing = getSongByIdBlocking(mediaId)?.song
                        val updated =
                            existing?.copy(
                                title = existing.title.takeIf { it.isNotBlank() } ?: directStream.matchedTitle.orEmpty(),
                                dateDownload = existing.dateDownload ?: now,
                            ) ?: SongEntity(
                                id = mediaId,
                                title = directStream.matchedTitle ?: mediaId,
                                duration = directStream.matchedDurationMs?.let { (it / 1000L).toInt() } ?: 0,
                                dateDownload = now,
                            )
                        upsert(updated)
                        upsert(
                            FormatEntity(
                                id = mediaId,
                                itag = 0,
                                mimeType = directStream.mimeType,
                                codecs = directStream.codecs,
                                bitrate = directStream.bitrate ?: 0,
                                sampleRate = directStream.sampleRate,
                                contentLength = directStream.contentLength ?: 0L,
                                loudnessDb = null,
                                perceptualLoudnessDb = null,
                                playbackUrl = null,
                            ),
                        )
                        val existingAudit = getTrackAuditBlocking(mediaId)
                        val classified =
                            DownloadProviderResolver.classifyStream(
                                sourceProvider = DownloadSource.SOUNDCLOUD.name,
                                targetCeiling = targetQualityCeiling,
                                uri = directStream.uri,
                                mimeType = directStream.mimeType,
                                codecs = directStream.codecs,
                                bitrateBps = directStream.bitrate ?: 0,
                                sampleRate = directStream.sampleRate,
                                bitDepth = directStream.bitDepth,
                                contentLength = directStream.contentLength ?: 0L,
                            )
                        upsert(
                            (existingAudit ?: TrackAuditEntity(songId = mediaId)).copy(
                                container = classified.container,
                                codec = classified.normalizedCodec,
                                sampleRate = classified.sampleRate ?: existingAudit?.sampleRate,
                                bitDepth = classified.bitDepth ?: existingAudit?.bitDepth,
                                bitrateKbps = classified.bitrateKbps.takeIf { it > 0 } ?: existingAudit?.bitrateKbps,
                                fileSizeBytes = classified.contentLength.takeIf { it > 0L } ?: existingAudit?.fileSizeBytes,
                                sourceProvider = classified.sourceProvider,
                                targetQualityCeiling = classified.targetCeiling.name,
                                isDowngraded = classified.isDowngraded,
                                downgradeReason = classified.downgradeReason,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.w(exception, "Failed to persist SoundCloud download metadata for %s", mediaId)
                }
            }
        }

        private fun persistPlaybackMetadata(
            mediaId: String,
            resolved: ResolvedAudioStream,
        ) {
            val signature = resolved.downloadMetadataSignature()
            if (persistedMetadata.put(mediaId, signature) == signature) return
            downloadScope.launch {
                try {
                    val artworkUrls =
                        database.withTransaction {
                            val existingFormat = getFormatByIdBlocking(mediaId)
                            upsert(
                                FormatEntity(
                                    id = mediaId,
                                    itag = resolved.formatId.takeIf { it > 0 } ?: existingFormat?.itag ?: -1,
                                    mimeType = resolved.mimeType.ifBlank { existingFormat?.mimeType.orEmpty() },
                                    codecs = resolved.codecs.ifBlank { existingFormat?.codecs.orEmpty() },
                                    bitrate = resolved.bitrate.takeIf { it > 0 } ?: existingFormat?.bitrate ?: 0,
                                    sampleRate = resolved.sampleRate ?: existingFormat?.sampleRate,
                                    contentLength =
                                        resolved.contentLength.takeIf { it > 0L }
                                            ?: existingFormat?.contentLength
                                            ?: 0L,
                                    loudnessDb = resolved.loudnessDb ?: existingFormat?.loudnessDb,
                                    perceptualLoudnessDb =
                                        resolved.perceptualLoudnessDb ?: existingFormat?.perceptualLoudnessDb,
                                    playbackUrl = resolved.playbackTrackingUrl ?: existingFormat?.playbackUrl,
                                ),
                            )

                        val now = LocalDateTime.now()
                        val existing = getSongByIdBlocking(mediaId)?.song
                        val resolvedThumbnailUrl =
                            resolved.thumbnailUrl?.takeIf { it.isNotBlank() }

                        val updatedSong =
                            if (existing != null) {
                                existing.copy(
                                    thumbnailUrl = existing.thumbnailUrl?.takeIf { it.isNotBlank() } ?: resolvedThumbnailUrl,
                                    dateDownload = existing.dateDownload ?: now,
                                )
                            } else {
                                SongEntity(
                                    id = mediaId,
                                    title = resolved.title ?: mediaId,
                                    duration = resolved.durationSeconds ?: 0,
                                    thumbnailUrl = resolvedThumbnailUrl,
                                    dateDownload = now,
                                )
                            }

                            upsert(updatedSong)
                            listOf(updatedSong.thumbnailUrl, resolvedThumbnailUrl)
                        }
                    scheduleDownloadedArtwork(mediaId, artworkUrls)
                } catch (exception: CancellationException) {
                    persistedMetadata.remove(mediaId, signature)
                    throw exception
                } catch (exception: Exception) {
                    persistedMetadata.remove(mediaId, signature)
                    Timber.w(exception, "Failed to persist download metadata")
                }
            }
        }

        private fun ResolvedAudioStream.downloadMetadataSignature(): DownloadMetadataSignature =
            DownloadMetadataSignature(
                formatId = formatId,
                mimeType = mimeType,
                codecs = codecs,
                bitrate = bitrate,
                sampleRate = sampleRate,
                contentLength = contentLength,
                title = title,
                durationSeconds = durationSeconds,
                thumbnailUrl = thumbnailUrl,
            )

        private fun DataSpec.withResolvedStream(resolved: ResolvedAudioStream): DataSpec =
            buildUpon()
                .setUri(resolved.url.toUri())
                .setHttpRequestHeaders(httpRequestHeaders + resolved.requestHeaders)
                .apply {
                    val remainingLength = resolved.contentLength - position
                    if (resolved.contentLength > 0L && remainingLength > 0L) {
                        setLength(
                            if (length == C.LENGTH_UNSET.toLong()) remainingLength else minOf(length, remainingLength),
                        )
                    }
                }
                .build()

        private fun scheduleDownloadedArtwork(
            mediaId: String,
            knownSourceUrls: Collection<String?> = emptyList(),
        ): Job =
            synchronized(artworkJobs) {
                val currentJob = artworkJobs[mediaId]
                if (currentJob?.isActive == true && knownSourceUrls.isEmpty()) return@synchronized currentJob
                currentJob?.cancel()

                val job =
                    downloadScope.launch(start = CoroutineStart.LAZY) {
                        try {
                            val databaseThumbnailUrl =
                                database.withTransaction {
                                    getSongByIdBlocking(mediaId)?.song?.thumbnailUrl
                                }
                            downloadedArtworkRepository.cache(
                                mediaId = mediaId,
                                sourceUrls = knownSourceUrls + databaseThumbnailUrl,
                            )
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (exception: Exception) {
                            Timber.w(exception, "Failed to cache downloaded artwork")
                        } finally {
                            val runningJob = currentCoroutineContext()[Job]
                            synchronized(artworkJobs) {
                                if (artworkJobs[mediaId] === runningJob) {
                                    artworkJobs.remove(mediaId)
                                }
                            }
                        }
                    }
                artworkJobs[mediaId] = job
                job.start()
                job
            }

        private fun cancelDownloadedArtworkJob(mediaId: String) {
            synchronized(artworkJobs) {
                artworkJobs.remove(mediaId)?.cancel()
            }
        }

        private data class DownloadMetadataSignature(
            val formatId: Int,
            val mimeType: String,
            val codecs: String,
            val bitrate: Int,
            val sampleRate: Int?,
            val contentLength: Long,
            val title: String?,
            val durationSeconds: Int?,
            val thumbnailUrl: String?,
        )

        private class InvalidatingDataSource(
            private val upstream: DataSource,
            private val onFailure: (String) -> Unit,
        ) : DataSource {
            private var mediaId: String? = null
            private var invalidated = false
            private var bytesRemaining = C.LENGTH_UNSET.toLong()

            override fun addTransferListener(transferListener: TransferListener) {
                upstream.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                mediaId = dataSpec.key
                invalidated = false
                return try {
                    upstream.open(dataSpec).also { bytesRemaining = it }
                } catch (exception: IOException) {
                    invalidateOnce()
                    throw exception
                }
            }

            override fun read(
                buffer: ByteArray,
                offset: Int,
                length: Int,
            ): Int =
                try {
                    val bytesRead = upstream.read(buffer, offset, length)
                    if (bytesRead == C.RESULT_END_OF_INPUT && bytesRemaining > 0L) {
                        throw EOFException("Download stream ended before the requested range was complete")
                    }
                    if (bytesRead > 0 && bytesRemaining != C.LENGTH_UNSET.toLong()) {
                        bytesRemaining -= bytesRead
                    }
                    bytesRead
                } catch (exception: IOException) {
                    invalidateOnce()
                    throw exception
                }

            override fun getUri(): Uri? = upstream.uri

            override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

            override fun close() {
                try {
                    upstream.close()
                } catch (exception: IOException) {
                    invalidateOnce()
                    throw exception
                } finally {
                    mediaId = null
                    bytesRemaining = C.LENGTH_UNSET.toLong()
                }
            }

            private fun invalidateOnce() {
                if (invalidated) return
                invalidated = true
                mediaId?.let(onFailure)
            }
        }

        private class SchemeRoutingDataSource(
            private val httpFactory: DataSource.Factory,
            private val tidalDashFactory: DataSource.Factory,
            private val deezerFactory: DataSource.Factory,
        ) : BaseDataSource(true) {
            private var delegate: DataSource? = null

            override fun open(dataSpec: DataSpec): Long {
                val scheme = dataSpec.uri.scheme.orEmpty().lowercase(java.util.Locale.US)
                val selected =
                    when (scheme) {
                        TidalAudioProvider.PROGRESSIVE_DASH_SCHEME -> tidalDashFactory.createDataSource()
                        DeezerCrypto.SCHEME -> deezerFactory.createDataSource()
                        "file" -> FileDataSource()
                        else -> httpFactory.createDataSource()
                    }
                delegate = selected
                return selected.open(dataSpec)
            }

            override fun read(
                buffer: ByteArray,
                offset: Int,
                length: Int,
            ): Int = checkNotNull(delegate).read(buffer, offset, length)

            override fun getUri(): Uri? = delegate?.uri

            override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders ?: emptyMap()

            override fun close() {
                val active = delegate
                delegate = null
                active?.close()
            }
        }

        private class CompletePlaybackCacheDataSource(
            private val downloadCache: Cache,
            private val playerCache: Cache,
            private val playbackCacheDataSourceFactory: DataSource.Factory,
            private val networkDataSourceFactory: DataSource.Factory,
            private val playbackCacheReuseIds: MutableSet<String>,
            private val allowPlaybackCacheReuse: (String) -> Boolean,
        ) : DataSource {
            private val transferListeners = mutableListOf<TransferListener>()
            private var delegate: DataSource? = null

            override fun addTransferListener(transferListener: TransferListener) {
                transferListeners += transferListener
                delegate?.addTransferListener(transferListener)
            }

            override fun open(dataSpec: DataSpec): Long {
                val mediaId = dataSpec.key
                val selectedFactory =
                    if (mediaId != null && shouldUsePlaybackCache(mediaId)) {
                        playbackCacheDataSourceFactory
                    } else {
                        networkDataSourceFactory
                    }
                return selectedFactory
                    .createDataSource()
                    .also { selected ->
                        transferListeners.forEach(selected::addTransferListener)
                        delegate = selected
                    }.open(dataSpec)
            }

            override fun read(
                buffer: ByteArray,
                offset: Int,
                length: Int,
            ): Int = checkNotNull(delegate).read(buffer, offset, length)

            override fun getUri(): Uri? = delegate?.uri

            override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders ?: emptyMap()

            override fun close() {
                val selected = delegate
                delegate = null
                selected?.close()
            }

            private fun shouldUsePlaybackCache(mediaId: String): Boolean {
                if (!allowPlaybackCacheReuse(mediaId)) return false
                if (mediaId in playbackCacheReuseIds) return true
                if (downloadCache.getCachedSpans(mediaId).isNotEmpty()) return false
                val contentLength =
                    ContentMetadata
                        .getContentLength(playerCache.getContentMetadata(mediaId))
                        .takeIf { it > 0L }
                        ?: return false
                if (!playerCache.isCached(mediaId, 0L, contentLength)) return false
                playbackCacheReuseIds += mediaId
                return true
            }
        }

        private fun Throwable?.sanitizedCauseChain(): String =
            generateSequence(this) { throwable -> throwable.cause }
                .take(MAX_LOGGED_CAUSE_DEPTH)
                .joinToString(separator = " <- ") { throwable ->
                    if (throwable is HttpDataSource.InvalidResponseCodeException) {
                        "${throwable.javaClass.simpleName}(HTTP ${throwable.responseCode})"
                    } else {
                        throwable.javaClass.simpleName.ifBlank { throwable.javaClass.name }
                    }
                }.ifBlank { "unknown" }

        companion object {
            private const val TAG = "DownloadUtil"
            private const val DOWNLOAD_SOURCE_METADATA_KEY = "archivetune_download_source"
            private const val DOWNLOAD_FORMAT_ID_METADATA_KEY = "archivetune_download_format_id"
            private const val DOWNLOAD_CONTENT_LENGTH_METADATA_KEY = "archivetune_download_content_length"
            private const val MAX_PARALLEL_DOWNLOADS = 3
            private const val DOWNLOAD_MIN_RETRY_COUNT = 10
            private const val MAX_IDLE_DOWNLOAD_CONNECTIONS = 12
            private const val MAX_DOWNLOAD_HTTP_REQUESTS = MAX_PARALLEL_DOWNLOADS
            private const val DOWNLOAD_READ_TIMEOUT_SECONDS = 30L
            private const val DOWNLOAD_PROGRESS_REFRESH_INTERVAL_MS = 1_000L
            private const val DOWNLOAD_CONNECTION_KEEP_ALIVE_MINUTES = 5L
            private const val DOWNLOAD_WRITE_BUFFER_SIZE = 256 * 1024
            private const val MAX_LOGGED_CAUSE_DEPTH = 6
        }
    }
