/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import kotlinx.coroutines.CancellationException
import moe.rukamori.archivetune.audiosource.DirectStream
import moe.rukamori.archivetune.constants.DownloadSource
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.constants.TargetQualityCeiling
import moe.rukamori.archivetune.constants.TidalAudioQuality
import moe.rukamori.archivetune.deezer.DeezerAudioProvider
import moe.rukamori.archivetune.playback.stream.ResolvedAudioStream
import moe.rukamori.archivetune.qobuz.QobuzAudioProvider
import moe.rukamori.archivetune.qobuz.QobuzBackupProvider
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.tidal.TidalAudioProvider
import moe.rukamori.archivetune.metadata.AntiRemixSwapGuard
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.File
import java.util.Locale

data class DownloadResolutionMetadata(
    val uri: String,
    val sourceProvider: String,
    val mimeType: String,
    val codecs: String,
    val container: String,
    val normalizedCodec: String,
    val bitrateBps: Int,
    val bitrateKbps: Int,
    val sampleRate: Int?,
    val bitDepth: Int?,
    val contentLength: Long,
    val isLossless: Boolean,
    val isDowngraded: Boolean,
    val downgradeReason: String?,
    val targetCeiling: TargetQualityCeiling,
    val formatId: Int? = null,
    val ytmResolvedStream: ResolvedAudioStream? = null,
    val matchedTitle: String? = null,
    val matchedArtist: String? = null,
    val matchedAlbum: String? = null,
    val streamIdentity: String? = null,
)

/**
 * Resolves download streams according to the configured provider priority chain and
 * target quality ceiling, ensuring any fallback to lossy audio is explicitly flagged
 * rather than silently treated as lossless.
 */
object DownloadProviderResolver {
    private const val TAG = "DownloadProvider"

    fun buildPriorityOrder(rawOrder: String?, legacySource: String? = null): List<DownloadSource> {
        val order = DownloadSourceConfig.parseOrder(rawOrder)
        val legacy = DownloadSource.entries.firstOrNull { it.name == legacySource && it != DownloadSource.AUTO }
        return if (rawOrder.isNullOrBlank() && legacy != null) (listOf(legacy) + order).distinct() else order
    }

    internal fun selectExactLossless(
        priorityOrder: List<DownloadSource>,
        ceiling: TargetQualityCeiling,
        resolve: (DownloadSource) -> DownloadResolutionMetadata?,
    ): DownloadResolutionMetadata? {
        if (ceiling == TargetQualityCeiling.LOSSY) return null
        for (source in priorityOrder.distinct()) {
            if (source !in DownloadSourceConfig.REQUIRES_POOL) continue
            val candidate = try {
                resolve(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Exact recording lookup failed for %s", source)
                null
            } ?: continue
            if (candidate.isLossless && !exceedsCeiling(ceiling, true, candidate.sampleRate, candidate.bitDepth)) {
                return candidate
            }
        }
        return null
    }

    fun resolveExactLossless(
        mediaId: String,
        title: String,
        artists: List<String>,
        album: String?,
        isrc: String?,
        durationMs: Long?,
        priorityOrder: List<DownloadSource>,
        targetCeiling: TargetQualityCeiling,
        cacheDir: File? = null,
    ): DownloadResolutionMetadata? {
        val code = AntiRemixSwapGuard.normalizeIsrc(isrc) ?: return null
        if (durationMs == null || durationMs <= 0) return null
        return selectExactLossless(priorityOrder, targetCeiling) { source ->
            when (source) {
                DownloadSource.QOBUZ -> resolveQobuz(mediaId, title, artists, album, durationMs, targetCeiling, code, exactIsrcOnly = true)
                DownloadSource.TIDAL -> resolveTidal(mediaId, title, artists, album, code, durationMs, targetCeiling, cacheDir, true)
                DownloadSource.DEEZER -> resolveDeezer(mediaId, title, artists, album, code, durationMs, targetCeiling, true)
                else -> null
            }
        }
    }

    fun parseQualityCeiling(rawCeiling: String?): TargetQualityCeiling =
        rawCeiling
            ?.let { raw -> runCatching { TargetQualityCeiling.valueOf(raw.trim().uppercase(Locale.US)) }.getOrNull() }
            ?: TargetQualityCeiling.HI_RES_24

    fun ceilingLabel(ceiling: TargetQualityCeiling): String =
        when (ceiling) {
            TargetQualityCeiling.HI_RES_24 -> "Hi-Res 24-bit"
            TargetQualityCeiling.CD_FLAC_16 -> "CD FLAC 16/44.1"
            TargetQualityCeiling.LOSSY -> "Lossy"
        }

    internal fun exceedsCeiling(ceiling: TargetQualityCeiling, lossless: Boolean, rate: Int?, depth: Int?): Boolean =
        lossless && when (ceiling) {
            TargetQualityCeiling.LOSSY -> true
            TargetQualityCeiling.CD_FLAC_16 -> (rate ?: 0) > 44_100 || (depth ?: 0) > 16
            TargetQualityCeiling.HI_RES_24 -> (depth ?: 0) > 24
        }

    internal fun isDowngrade(ceiling: TargetQualityCeiling, lossless: Boolean, rate: Int?, depth: Int?): Boolean =
        when (ceiling) {
            TargetQualityCeiling.LOSSY -> false
            TargetQualityCeiling.CD_FLAC_16 -> !lossless || (rate != null && rate < 44_100) || (depth != null && depth < 16)
            TargetQualityCeiling.HI_RES_24 -> !lossless || (depth != null && depth < 24)
        }

    fun classifyStream(
        sourceProvider: String,
        targetCeiling: TargetQualityCeiling,
        uri: String,
        mimeType: String,
        codecs: String,
        bitrateBps: Int,
        sampleRate: Int?,
        bitDepth: Int?,
        contentLength: Long,
        formatId: Int? = null,
        ytmResolvedStream: ResolvedAudioStream? = null,
        matchedTitle: String? = null,
        matchedArtist: String? = null,
        matchedAlbum: String? = null,
        streamIdentity: String? = null,
    ): DownloadResolutionMetadata {
        val lowerMime = mimeType.lowercase(Locale.US)
        val lowerCodecs = codecs.lowercase(Locale.US)
        val isProgressiveDash = uri.startsWith("${TidalAudioProvider.PROGRESSIVE_DASH_SCHEME}://", ignoreCase = true)

        val isFlac = lowerCodecs.contains("flac") || lowerMime.contains("flac")
        val isDashMp4 = !isProgressiveDash && (
            lowerMime.contains("mp4") ||
                lowerMime.contains("dash") ||
                lowerCodecs.contains("mp4") ||
                lowerCodecs.contains("cmfc") ||
                uri.contains(".mp4", ignoreCase = true)
            )
        val isOpus = lowerMime.contains("opus") || lowerCodecs.contains("opus") || lowerMime.contains("webm")
        val isAac = !isFlac && (lowerMime.contains("mp4") || lowerCodecs.contains("mp4a") || lowerCodecs.contains("aac"))
        val isMp3 = lowerMime.contains("mpeg") || lowerMime.contains("mp3") || lowerCodecs.contains("mp3")
        val isVorbis = lowerMime.contains("vorbis") || lowerCodecs.contains("vorbis")

        val container = when {
            isFlac && isDashMp4 -> "fMP4/DASH"
            isFlac -> "Native FLAC"
            isOpus -> "Opus"
            isAac -> "M4A"
            isMp3 -> "MP3"
            isVorbis -> "OGG"
            else -> if (lowerMime.isNotBlank()) mimeType else "Audio"
        }

        val normalizedCodec = when {
            isFlac -> "FLAC"
            isOpus -> "OPUS"
            isAac -> "AAC"
            isMp3 -> "MP3"
            isVorbis -> "VORBIS"
            lowerCodecs.isNotBlank() -> codecs.trim().uppercase(Locale.US)
            else -> container.uppercase(Locale.US)
        }

        val effectiveBitDepth = bitDepth?.takeIf { it > 0 }
        val effectiveSampleRate = sampleRate?.takeIf { it > 0 }
        val kbps = if (bitrateBps > 0) (bitrateBps / 1000).coerceAtLeast(1) else 0
        val isLossless = isFlac
        val isDowngraded = isDowngrade(targetCeiling, isLossless, effectiveSampleRate, effectiveBitDepth)
        val downgradeReason = if (isDowngraded) {
            val actualDesc = when {
                effectiveBitDepth != null -> "$normalizedCodec $effectiveBitDepth-bit"
                kbps > 0 -> "$normalizedCodec $kbps kbps"
                else -> normalizedCodec
            }
            "Requested ${ceilingLabel(targetCeiling)}, resolved $container ($actualDesc) from $sourceProvider"
        } else {
            null
        }

        return DownloadResolutionMetadata(
            uri = uri,
            sourceProvider = sourceProvider,
            mimeType = mimeType,
            codecs = codecs,
            container = container,
            normalizedCodec = normalizedCodec,
            bitrateBps = bitrateBps,
            bitrateKbps = kbps,
            sampleRate = effectiveSampleRate,
            bitDepth = effectiveBitDepth,
            contentLength = contentLength,
            isLossless = isLossless,
            isDowngraded = isDowngraded,
            downgradeReason = downgradeReason,
            targetCeiling = targetCeiling,
            formatId = formatId,
            ytmResolvedStream = ytmResolvedStream,
            matchedTitle = matchedTitle,
            matchedArtist = matchedArtist,
            matchedAlbum = matchedAlbum,
            streamIdentity = streamIdentity?.let { "$sourceProvider:$it" },
        )
    }

    /**
     * Pure priority-chain selection logic:
     * When [targetCeiling] expects lossless audio, providers are tried in priority order and any
     * lossy resolution is held as a fallback while remaining providers are queried for FLAC.
     * If no provider yields lossless, the highest-priority lossy candidate (or YTM fallback) is
     * returned with `isDowngraded = true`.
     */
    fun resolveFromPriorityOrder(
        priorityOrder: List<DownloadSource>,
        targetCeiling: TargetQualityCeiling,
        resolveCandidate: (DownloadSource, TargetQualityCeiling) -> DownloadResolutionMetadata?,
        resolveYtmFallback: () -> DownloadResolutionMetadata?,
    ): DownloadResolutionMetadata? {
        var lossyFallback: DownloadResolutionMetadata? = null
        var losslessFallback: DownloadResolutionMetadata? = null

        for (source in (priorityOrder + DownloadSource.YOUTUBE_MUSIC).distinct()) {
            if (source == DownloadSource.AUTO || source == DownloadSource.SOUNDCLOUD) continue
            val candidate = try {
                if (source == DownloadSource.YOUTUBE_MUSIC) {
                    if (losslessFallback != null || lossyFallback != null) continue
                    resolveYtmFallback()
                } else {
                    resolveCandidate(source, targetCeiling)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Provider %s failed during download resolution", source)
                null
            } ?: continue
            if (exceedsCeiling(targetCeiling, candidate.isLossless, candidate.sampleRate, candidate.bitDepth)) continue
            if (!candidate.isDowngraded) return candidate
            if (candidate.isLossless) {
                if (losslessFallback == null) losslessFallback = candidate
            } else if (lossyFallback == null) {
                lossyFallback = candidate
            }
        }

        return losslessFallback ?: lossyFallback
    }

    fun resolveForMedia(
        mediaId: String,
        title: String,
        artists: List<String>,
        album: String?,
        isrc: String?,
        durationMs: Long?,
        priorityOrder: List<DownloadSource>,
        targetCeiling: TargetQualityCeiling,
        okHttpClient: OkHttpClient,
        cacheDir: File? = null,
        resolveYtmStream: () -> ResolvedAudioStream,
    ): DownloadResolutionMetadata {
        resolveExactLossless(mediaId, title, artists, album, isrc, durationMs, priorityOrder, targetCeiling, cacheDir)
            ?.let { return it }
        val identifiedRecording = AntiRemixSwapGuard.normalizeIsrc(isrc) != null ||
            SpotifyPlaybackResolver.spotifyTrackId(mediaId) != null
        return resolveFromPriorityOrder(
            priorityOrder = if (identifiedRecording) emptyList() else priorityOrder,
            targetCeiling = targetCeiling,
            resolveCandidate = { source, ceiling ->
                when (source) {
                    DownloadSource.QOBUZ -> resolveQobuz(
                        mediaId = mediaId,
                        title = title,
                        artists = artists,
                        album = album,
                        durationMs = durationMs,
                        targetCeiling = ceiling,
                    )
                    DownloadSource.QOBUZ_BACKUP -> resolveQobuzBackup(
                        mediaId = mediaId,
                        title = title,
                        artists = artists,
                        album = album,
                        targetCeiling = ceiling,
                        client = okHttpClient,
                    )
                    DownloadSource.TIDAL -> resolveTidal(
                        mediaId = mediaId,
                        title = title,
                        artists = artists,
                        album = album,
                        isrc = isrc,
                        durationMs = durationMs,
                        targetCeiling = ceiling,
                        cacheDir = cacheDir,
                    )
                    DownloadSource.DEEZER -> resolveDeezer(
                        mediaId = mediaId,
                        title = title,
                        artists = artists,
                        album = album,
                        isrc = isrc,
                        durationMs = durationMs,
                        targetCeiling = ceiling,
                    )
                    else -> null
                }
            },
            resolveYtmFallback = {
                val ytm = resolveYtmStream()
                classifyStream(
                    sourceProvider = DownloadSource.YOUTUBE_MUSIC.name,
                    targetCeiling = targetCeiling,
                    uri = ytm.url,
                    mimeType = ytm.mimeType,
                    codecs = ytm.codecs,
                    bitrateBps = ytm.bitrate,
                    sampleRate = ytm.sampleRate,
                    bitDepth = null,
                    contentLength = ytm.contentLength,
                    formatId = ytm.formatId,
                    ytmResolvedStream = ytm,
                    matchedTitle = ytm.title,
                    streamIdentity = ytm.resolvedMediaId?.let { "$it:${ytm.formatId}" },
                )
            },
        ) ?: throw java.io.IOException("No download stream resolved for $mediaId")
    }

    private fun resolveQobuz(
        mediaId: String,
        title: String,
        artists: List<String>,
        album: String?,
        durationMs: Long?,
        targetCeiling: TargetQualityCeiling,
        isrc: String? = null,
        exactIsrcOnly: Boolean = false,
    ): DownloadResolutionMetadata? {
        val query = QobuzAudioProvider.Query(
            mediaId = mediaId,
            title = title,
            artists = artists,
            album = album,
            durationMs = durationMs,
            isrc = isrc,
            exactIsrcOnly = exactIsrcOnly,
        )
        val formatsToTry = when (targetCeiling) {
            TargetQualityCeiling.HI_RES_24 -> listOf(27, 7, 6)
            TargetQualityCeiling.CD_FLAC_16 -> listOf(6)
            TargetQualityCeiling.LOSSY -> listOf(5)
        }
        for (formatId in formatsToTry) {
            val stream: DirectStream = QobuzAudioProvider.resolve(query, formatId) ?: continue
            val candidate = classifyStream(
                sourceProvider = DownloadSource.QOBUZ.name,
                targetCeiling = targetCeiling,
                uri = stream.uri,
                mimeType = stream.mimeType,
                codecs = stream.codecs,
                bitrateBps = stream.bitrate ?: 0,
                sampleRate = stream.sampleRate,
                bitDepth = stream.bitDepth,
                contentLength = stream.contentLength ?: 0L,
                formatId = stream.formatId,
                matchedTitle = stream.matchedTitle,
                matchedArtist = stream.matchedArtist,
                matchedAlbum = stream.matchedAlbum,
                streamIdentity = stream.trackId?.let { "$it:${stream.formatId ?: formatId}" },
            )
            if (!exactIsrcOnly || (candidate.isLossless &&
                !exceedsCeiling(targetCeiling, true, candidate.sampleRate, candidate.bitDepth))
            ) return candidate
        }
        return null
    }

    private fun resolveQobuzBackup(
        mediaId: String,
        title: String,
        artists: List<String>,
        album: String?,
        targetCeiling: TargetQualityCeiling,
        client: OkHttpClient,
    ): DownloadResolutionMetadata? {
        if (targetCeiling == TargetQualityCeiling.LOSSY) return null
        if (mediaId.contains(":") ||
            AntiRemixSwapGuard.versionTokens(AntiRemixSwapGuard.Recording(title, artists.joinToString(" "), null)).isNotEmpty()
        ) return null
        val resolved = QobuzBackupProvider.resolveStream(mediaId, client) ?: return null
        return classifyStream(
            sourceProvider = DownloadSource.QOBUZ_BACKUP.name,
            targetCeiling = targetCeiling,
            uri = resolved.uri,
            mimeType = resolved.mimeType,
            codecs = resolved.codecs,
            bitrateBps = if (resolved.isLossless) 900_000 else 320_000,
            sampleRate = resolved.sampleRate,
            bitDepth = resolved.bitDepth,
            contentLength = resolved.contentLength ?: 0L,
            matchedTitle = title,
            matchedArtist = artists.firstOrNull(),
            matchedAlbum = album,
        )
    }

    private fun resolveTidal(
        mediaId: String,
        title: String,
        artists: List<String>,
        album: String?,
        isrc: String?,
        durationMs: Long?,
        targetCeiling: TargetQualityCeiling,
        cacheDir: File?,
        exactIsrcOnly: Boolean = false,
    ): DownloadResolutionMetadata? {
        val quality = when (targetCeiling) {
            TargetQualityCeiling.HI_RES_24 -> TidalAudioQuality.HI_RES_LOSSLESS
            TargetQualityCeiling.CD_FLAC_16 -> TidalAudioQuality.FLAC
            TargetQualityCeiling.LOSSY -> TidalAudioQuality.AAC_320
        }
        val query = TidalAudioProvider.Query(
            mediaId = mediaId,
            title = title,
            artists = artists,
            album = album.orEmpty(),
            isrc = isrc,
            durationMs = durationMs,
            exactIsrcOnly = exactIsrcOnly,
        )
        val resolved = TidalAudioProvider.resolve(
            query = query,
            cacheDir = cacheDir,
            audioQuality = quality,
        )
        return classifyStream(
            sourceProvider = DownloadSource.TIDAL.name,
            targetCeiling = targetCeiling,
            uri = resolved.mediaUri,
            mimeType = resolved.mimeType,
            codecs = resolved.codecs,
            bitrateBps = resolved.bitrate,
            sampleRate = resolved.sampleRate,
            bitDepth = resolved.bitDepth,
            contentLength = resolved.contentLength ?: 0L,
            matchedTitle = resolved.matchedTitle,
            matchedArtist = resolved.matchedArtist,
            matchedAlbum = resolved.matchedAlbum,
            streamIdentity = "${resolved.trackId}:${resolved.codecs}:${resolved.sampleRate}:${resolved.bitDepth}:${resolved.bitrate}",
        )
    }

    private fun resolveDeezer(
        mediaId: String,
        title: String,
        artists: List<String>,
        album: String?,
        isrc: String?,
        durationMs: Long?,
        targetCeiling: TargetQualityCeiling,
        exactIsrcOnly: Boolean = false,
    ): DownloadResolutionMetadata? {
        val format = when (targetCeiling) {
            TargetQualityCeiling.LOSSY -> DeezerAudioProvider.FORMAT_MP3_320
            else -> DeezerAudioProvider.FORMAT_FLAC
        }
        val query = DeezerAudioProvider.Query(
            mediaId = mediaId,
            title = title,
            artists = artists,
            album = album,
            durationMs = durationMs,
            isrc = isrc,
            exactIsrcOnly = exactIsrcOnly,
        )
        val resolved = DeezerAudioProvider.resolve(query, format)
            ?: if (!exactIsrcOnly && targetCeiling != TargetQualityCeiling.LOSSY) {
                DeezerAudioProvider.resolve(query, DeezerAudioProvider.FORMAT_MP3_320)
            } else {
                null
            }
            ?: return null

        val isFlac = resolved.codecs.equals("flac", ignoreCase = true) ||
            resolved.mimeType.contains("flac", ignoreCase = true)
        return classifyStream(
            sourceProvider = DownloadSource.DEEZER.name,
            targetCeiling = targetCeiling,
            uri = resolved.uri,
            mimeType = resolved.mimeType,
            codecs = resolved.codecs,
            bitrateBps = when {
                resolved.label.endsWith("320") -> 320_000
                resolved.label.endsWith("128") -> 128_000
                else -> 0
            },
            sampleRate = resolved.sampleRate ?: if (isFlac) 44100 else null,
            bitDepth = resolved.bitDepth ?: if (isFlac) 16 else null,
            contentLength = resolved.contentLength ?: 0L,
            matchedTitle = resolved.matchedTitle,
            matchedArtist = resolved.matchedArtist,
            matchedAlbum = resolved.matchedAlbum,
            streamIdentity = "${resolved.trackId}:${resolved.label}",
        )
    }
}
