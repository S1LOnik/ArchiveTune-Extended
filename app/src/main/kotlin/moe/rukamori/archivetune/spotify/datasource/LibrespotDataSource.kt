/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.spotify.datasource

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import moe.rukamori.archivetune.spotify.session.SpotifySessionManager
import timber.log.Timber
import xyz.gianlu.librespot.audio.NormalizationData
import xyz.gianlu.librespot.audio.PlayableContentFeeder
import xyz.gianlu.librespot.audio.decoders.AudioQuality
import xyz.gianlu.librespot.audio.decoders.VorbisOnlyAudioQuality
import xyz.gianlu.librespot.core.Session
import xyz.gianlu.librespot.metadata.PlayableId
import java.io.IOException
import kotlin.math.min

/**
 * High-performance Media3/ExoPlayer DataSource for native Spotify playback:
 * 1. Directly receives decrypted Ogg Vorbis 320 kbps stream via Librespot ContentFeeder.
 * 2. Caches open stream handles to allow instant seeking without re-requesting AES keys from Spotify (anti-429).
 * 3. Extracts ReplayGain normalization parameters (track_gain_db, track_peak) for loudness matching.
 */
class LibrespotDataSource(
    private val sessionManager: SpotifySessionManager,
    private val dataSaver: () -> Boolean = { false },
    private val onTrackResolved: ((trackUri: String, name: String, artist: String, norm: NormalizationData?, totalSize: Long) -> Unit)? = null,
) : BaseDataSource(/* isNetwork = */ true) {

    private var currentDataSpec: DataSpec? = null
    private var bytesRemaining: Long = 0
    private var isOpened: Boolean = false
    private var currentReaderLease: SpotifyStreamCache.Lease<PlayableContentFeeder.LoadedStream>? = null

    companion object {
        private const val TAG = "LibrespotDataSource"
        private const val MAX_CACHED_STREAMS = 5

        private val streamCache = SpotifyStreamCache<Pair<Session, String>, PlayableContentFeeder.LoadedStream>(
            maxEntries = MAX_CACHED_STREAMS,
            isClosed = { it.`in`.stream().isClosed },
            closeStream = { runCatching { it.`in`.stream().close() } },
        )

        @Volatile
        private var qualityPicker = VorbisOnlyAudioQuality(AudioQuality.HIGH)

        fun clearCache() = streamCache.clear()

        fun invalidateTrack(rawUriOrKey: String?) {
            val canonicalUri = parseCanonicalSpotifyUri(rawUriOrKey) ?: return
            streamCache.removeMatching { (_, uri) -> uri == canonicalUri }
        }

        /**
         * Updates quality picker based on detected account type.
         * Free accounts: 160 kbps max to avoid AudioKeyFailure 403
         * Premium accounts: 320 kbps full quality
         */
        fun setQualityForAccountType(session: xyz.gianlu.librespot.core.Session?) {
            val accountType = moe.rukamori.archivetune.spotify.utils.SpotifyAccountTypeDetector.detectAccountType(session)
            val targetQuality = moe.rukamori.archivetune.spotify.utils.SpotifyAccountTypeDetector.getMaxQualityForAccount(accountType)
            qualityPicker = VorbisOnlyAudioQuality(targetQuality)
            timber.log.Timber.tag(TAG).i(
                "Audio quality set to %s for account type %s",
                targetQuality,
                accountType
            )
        }

        private val SPOTIFY_BASE62_ID_REGEX = Regex("^[A-Za-z0-9]{22}$")

        private fun canonicalSpotifyUri(type: String, rawId: String): String? {
            val id = rawId.substringBefore("/").trim()
            return if (SPOTIFY_BASE62_ID_REGEX.matches(id)) "spotify:$type:$id" else null
        }

        fun parseCanonicalSpotifyUri(rawUriOrKey: String?): String? {
            val clean = rawUriOrKey
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.substringBefore("?")
                ?.substringBefore("#")
                ?.trimEnd('/')
                ?: return null
            val lower = clean.lowercase()
            return when {
                lower.startsWith("spotify:track:") ->
                    canonicalSpotifyUri("track", clean.substring("spotify:track:".length))
                lower.startsWith("spotify:episode:") ->
                    canonicalSpotifyUri("episode", clean.substring("spotify:episode:".length))
                lower.startsWith("spotify://track/") ->
                    canonicalSpotifyUri("track", clean.substring("spotify://track/".length))
                lower.startsWith("spotify://episode/") ->
                    canonicalSpotifyUri("episode", clean.substring("spotify://episode/".length))
                lower.startsWith("spotify//track/") ->
                    canonicalSpotifyUri("track", clean.substring("spotify//track/".length))
                lower.startsWith("spotify//episode/") ->
                    canonicalSpotifyUri("episode", clean.substring("spotify//episode/".length))
                lower.startsWith("spotify://") ->
                    canonicalSpotifyUri("track", clean.substring("spotify://".length))
                lower.startsWith("spotify//") ->
                    canonicalSpotifyUri("track", clean.substring("spotify//".length))
                lower.startsWith("sp:") ->
                    canonicalSpotifyUri("track", clean.substring("sp:".length))
                lower.contains("spotify.com/") -> {
                    val trackIdx = lower.indexOf("/track/")
                    val episodeIdx = lower.indexOf("/episode/")
                    when {
                        trackIdx >= 0 -> canonicalSpotifyUri("track", clean.substring(trackIdx + "/track/".length))
                        episodeIdx >= 0 -> canonicalSpotifyUri("episode", clean.substring(episodeIdx + "/episode/".length))
                        else -> null
                    }
                }
                lower.startsWith("spotify:") -> {
                    val remainder = clean.substring("spotify:".length)
                    if (!remainder.contains(":")) canonicalSpotifyUri("track", remainder) else null
                }
                else -> null
            }
        }

        fun parseCanonicalSpotifyUri(uri: Uri?, customKey: String?): String? {
            parseCanonicalSpotifyUri(customKey)?.let { return it }
            parseCanonicalSpotifyUri(uri?.toString())?.let { return it }
            if (uri != null) {
                if (uri.scheme.equals("spotify", ignoreCase = true) && !uri.host.isNullOrBlank()) {
                    val host = uri.host!!.trim()
                    val firstSeg = uri.pathSegments.firstOrNull()?.trim()
                    when {
                        host.equals("track", ignoreCase = true) && firstSeg != null ->
                            canonicalSpotifyUri("track", firstSeg)?.let { return it }
                        host.equals("episode", ignoreCase = true) && firstSeg != null ->
                            canonicalSpotifyUri("episode", firstSeg)?.let { return it }
                        else ->
                            canonicalSpotifyUri("track", host)?.let { return it }
                    }
                }
                val path = uri.path
                if (path != null) {
                    val lowerPath = path.lowercase()
                    val trackIdx = lowerPath.indexOf("/track/")
                    if (trackIdx >= 0) {
                        canonicalSpotifyUri("track", path.substring(trackIdx + "/track/".length))?.let { return it }
                    }
                    val episodeIdx = lowerPath.indexOf("/episode/")
                    if (episodeIdx >= 0) {
                        canonicalSpotifyUri("episode", path.substring(episodeIdx + "/episode/".length))?.let { return it }
                    }
                }
            }
            return null
        }
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        currentDataSpec = dataSpec
        transferInitializing(dataSpec)

        if (!sessionManager.hasActiveSession() && sessionManager.hasRestorableCredentials()) {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withTimeoutOrNull(10000L) {
                    sessionManager.awaitInitialRestoreIfNeeded()
                }
            }
        }

        val generation = streamCache.generation()
        val session = sessionManager.getActiveSession()
            ?: throw IOException("Spotify session is not active. Please authenticate in Settings.")

        val spotifyUri = parseCanonicalSpotifyUri(dataSpec.uri, dataSpec.key)
            ?: throw IOException("Invalid Spotify track URI: ${dataSpec.uri}")

        try {
            val key = session to spotifyUri
            // Replay from the beginning uses a fresh stream to reset the Vorbis bitstream.
            val cached = if (dataSpec.position > 0) streamCache.acquire(key) else null
            val lease = cached ?: run {
                val playableId = PlayableId.fromUri(spotifyUri)
                val picker = if (dataSaver()) VorbisOnlyAudioQuality(AudioQuality.HIGH) else qualityPicker
                val loaded = session.contentFeeder().load(playableId, picker, false, null)
                streamCache.insert(key, loaded, generation)
            }
            currentReaderLease = lease

            val loaded = lease.stream
            val stream = loaded.`in`.stream()
            val totalSize = stream.size().toLong()
            if (dataSpec.position > totalSize) {
                throw androidx.media3.datasource.DataSourceException(
                    androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                )
            }
            if (dataSpec.position in 1 until totalSize) {
                stream.seek(dataSpec.position.toInt())
            }
            if (cached == null) {
                onTrackResolved?.invoke(
                    spotifyUri,
                    loaded.metadata.name,
                    loaded.metadata.artist,
                    loaded.normalizationData,
                    totalSize,
                )
            }
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                min(dataSpec.length, totalSize - dataSpec.position)
            } else {
                totalSize - dataSpec.position
            }

            isOpened = true
            transferStarted(dataSpec)
            return bytesRemaining
        } catch (e: Exception) {
            currentReaderLease?.discard()
            try {
                close()
            } catch (cleanupError: Exception) {
                if (cleanupError !== e) e.addSuppressed(cleanupError)
            }
            val msg = e.message.orEmpty()
            if (msg.contains("401") || msg.contains("Unauthorized", ignoreCase = true)) {
                Timber.tag(TAG).w("Spotify HTTP 401 Unauthorized encountered. Clearing invalid stream cache...")
                clearCache()
                throw IOException("Spotify authentication expired (HTTP 401). Please log in again in Settings.", e)
            }
            throw if (e is IOException) e else IOException("Failed to open Spotify stream ($spotifyUri): ${e.message}", e)
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val bytesToRead = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            min(length.toLong(), bytesRemaining).toInt()
        } else {
            length
        }

        val lease = currentReaderLease ?: throw IOException("Spotify stream is not ready for reading")
        val bytesRead: Int

        try {
            bytesRead = lease.read { it.`in`.stream().read(buffer, offset, bytesToRead) }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Failed to read Spotify chunk: ${e.message}", e)
        }

        if (bytesRead == -1) {
            return C.RESULT_END_OF_INPUT
        }

        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= bytesRead
        }

        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = currentDataSpec?.uri

    override fun close() {
        val wasOpened = isOpened
        val lease = currentReaderLease
        isOpened = false
        currentReaderLease = null
        currentDataSpec = null
        bytesRemaining = 0

        var callbackFailure: Throwable? = null
        try {
            if (wasOpened) transferEnded()
        } catch (failure: Throwable) {
            callbackFailure = failure
        } finally {
            try {
                lease?.close()
            } catch (cleanupFailure: Throwable) {
                val primary = callbackFailure
                if (primary != null) {
                    if (cleanupFailure !== primary) primary.addSuppressed(cleanupFailure)
                } else {
                    callbackFailure = cleanupFailure
                }
            }
        }
        callbackFailure?.let { throw it }
    }
}
