/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */
package moe.rukamori.archivetune.youlyplus

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusLine
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusLyricsResponse
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusSyllable
import moe.rukamori.archivetune.youlyplus.models.YouLyPlusTtmlResponse
import java.util.Locale

object YouLyPlus {
    private const val TTML_PATH = "v1/ttml/get"
    private const val LYRICS_PATH = "v2/lyrics/get"

    private val baseUrls =
        listOf(
            "https://lyricsplus.binimum.org/",
        )

    private val jsonFormat by lazy {
        Json {
            isLenient = true
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
    }

    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 20000
                connectTimeoutMillis = 15000
                socketTimeoutMillis = 20000
            }

            defaultRequest {
                headers.append("Accept", "application/json")
                headers.append("User-Agent", "ArchiveTune/1.0")
            }

            expectSuccess = false
        }
    }

    var logger: ((String) -> Unit)? = null

    private fun cleanSearchString(input: String): String =
        input.trim()
            .replace(Regex("""^[\|]{1,3}|[\|]{1,3}$"""), "")
            .replace(Regex("""^【|】$"""), "")
            .replace(Regex("""^~+|~+$"""), "")
            .replace(Regex("""^#+"""), "")
            .replace(Regex("""\s*\((?:slowed|reverb|sped up|speed up|bass boosted|nightcore)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\[(?:slowed|reverb|sped up|speed up|bass boosted|nightcore)[^\]]*\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\((?:feat|ft|with)\.?\s+[^)]+\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\[(?:Official|Audio|Video|Music Video|HD|HQ|MV|Lyric Video)[^\]]*\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\((?:Official|Audio|Video|Music Video|HD|HQ|MV|Lyric Video)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .trim()

    private data class ParsedTrackInfo(val artist: String, val title: String)

    private fun parseEmbeddedArtistTitle(title: String, artist: String): List<ParsedTrackInfo> {
        val results = mutableListOf<ParsedTrackInfo>()

        // Original combination
        results.add(ParsedTrackInfo(artist, title))

        // Try splitting on " - " or " — "
        val separators = listOf(" - ", " — ")
        for (separator in separators) {
            if (title.contains(separator)) {
                val parts = title.split(separator, limit = 2)
                if (parts.size == 2) {
                    val prefixArtist = parts[0].trim()
                    val suffixTitle = parts[1].trim()

                    if (prefixArtist.isNotBlank() && suffixTitle.isNotBlank()) {
                        // Try: extracted artist + extracted title
                        results.add(ParsedTrackInfo(prefixArtist, suffixTitle))
                        // Try: original artist + extracted title
                        results.add(ParsedTrackInfo(artist, suffixTitle))
                    }
                }
                break
            }
        }

        return results
    }

    suspend fun getLyrics(
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
    ): Result<String> {
        if (title.isBlank() || artist.isBlank()) {
            return Result.failure(IllegalArgumentException("Song title and artist are required"))
        }

        return try {
            val parsedVariants = parseEmbeddedArtistTitle(title, artist)

            for ((variantArtist, variantTitle) in parsedVariants) {
                val cleanTitle = cleanSearchString(variantTitle)
                val cleanArtist = cleanSearchString(variantArtist)
                val cleanAlbum = album?.trim().orEmpty()

                val lyrics =
                    fetchLyricsAsLrc(cleanTitle, cleanArtist, cleanAlbum, durationSeconds)
                        ?: fetchTtml(cleanTitle, cleanArtist, cleanAlbum, durationSeconds)

                if (lyrics != null) {
                    return Result.success(lyrics)
                }
            }

            Result.failure(IllegalStateException("Lyrics unavailable"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllLyrics(
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int = -1,
        callback: (String) -> Unit,
    ) {
        getLyrics(
            title = title,
            artist = artist,
            album = album,
            durationSeconds = durationSeconds,
        ).onSuccess(callback)
    }

    private suspend fun fetchTtml(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Int,
    ): String? =
        fetchFromMirrors(TTML_PATH, title, artist, album, durationSeconds) { body ->
            val trimmed = body.trim()
            when {
                trimmed.startsWith("<") -> trimmed
                else -> jsonFormat.decodeFromString<YouLyPlusTtmlResponse>(body).ttml?.trim()
            }?.takeIf { it.isNotBlank() && it.startsWith("<") }
        }

    private suspend fun fetchLyricsAsLrc(
        title: String,
        artist: String,
        album: String,
        durationSeconds: Int,
    ): String? =
        fetchFromMirrors(LYRICS_PATH, title, artist, album, durationSeconds) { body ->
            val response = jsonFormat.decodeFromString<YouLyPlusLyricsResponse>(body)
            response.formatLyricsText()
        }

    private suspend fun fetchFromMirrors(
        path: String,
        title: String,
        artist: String,
        album: String,
        durationSeconds: Int,
        decode: (String) -> String?,
    ): String? {
        for (baseUrl in baseUrls) {
            currentCoroutineContext().ensureActive()
            val endpoint = baseUrl + path
            logger?.invoke("Fetching YouLyPlus lyrics from $endpoint")

            try {
                val response =
                    client.get(endpoint) {
                        parameter("title", title)
                        parameter("artist", artist)
                        if (album.isNotBlank()) parameter("album", album)
                        if (durationSeconds > 0) parameter("duration", durationSeconds)
                    }
                val body = response.bodyAsText()
                logger?.invoke("YouLyPlus $path response status: ${response.status}")

                if (!response.status.isSuccess()) {
                    continue
                }

                val lyrics = decode(body)
                if (!lyrics.isNullOrBlank()) {
                    logger?.invoke("YouLyPlus $path lyrics length: ${lyrics.length}")
                    return lyrics
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger?.invoke("YouLyPlus $path fetch error from $baseUrl: ${e.message}")
            }
        }

        return null
    }

    fun toLyricsText(response: YouLyPlusLyricsResponse): String? = response.formatLyricsText()

    private fun YouLyPlusLyricsResponse.formatLyricsText(): String? {
        if (lyrics.isEmpty()) return null

        val timedLines = lyrics.filter { it.time != null }
        if (timedLines.isNotEmpty()) {
            val isWordMode =
                type.equals("Word", ignoreCase = true) ||
                    type.equals("Syllable", ignoreCase = true) ||
                    type.isNullOrBlank()
            return timedLines
                .joinToString("\n") { line ->
                    buildString {
                        append(formatLrcTimestamp(line.time ?: 0L, bracketed = true))
                        val groupedSyllables = groupTimedSyllables(line.syllabus.orEmpty())
                        if (isWordMode && groupedSyllables.isNotEmpty()) {
                            for (index in groupedSyllables.indices) {
                                val (syllable, syllableText) = groupedSyllables[index]
                                val startMs = (syllable.time ?: 0L).coerceAtLeast(0L)
                                append(formatLrcTimestamp(startMs, bracketed = false))
                                append(syllableText)
                                val durationMs = syllable.duration ?: 0L
                                if (durationMs > 0L) {
                                    val endMs = startMs + durationMs
                                    val nextStartMs = groupedSyllables.getOrNull(index + 1)?.first?.time?.coerceAtLeast(0L)
                                    if (nextStartMs == null || nextStartMs > endMs) {
                                        append(formatLrcTimestamp(endMs, bracketed = false))
                                    }
                                }
                            }
                        } else {
                            append(line.text.orEmpty())
                        }
                    }
                }.takeIf { it.isNotBlank() }
        }

        return lyrics
            .mapNotNull(YouLyPlusLine::text)
            .map(String::trim)
            .filter(String::isNotBlank)
            .joinToString("\n")
            .takeIf(String::isNotBlank)
    }

    private fun groupTimedSyllables(
        raw: List<YouLyPlusSyllable>,
    ): List<Pair<YouLyPlusSyllable, String>> {
        val grouped = mutableListOf<Pair<YouLyPlusSyllable, StringBuilder>>()
        for (syllable in raw) {
            val text = syllable.text ?: continue
            if (text.isEmpty()) continue
            if (text.isBlank()) {
                if (grouped.isNotEmpty()) {
                    grouped.last().second.append(text)
                }
                continue
            }
            if (syllable.time != null) {
                grouped.add(syllable to StringBuilder(text))
            } else if (grouped.isNotEmpty()) {
                grouped.last().second.append(text)
            }
        }
        return grouped.map { (syllable, builder) -> syllable to builder.toString() }
    }

    private fun formatLrcTimestamp(
        timeMs: Long,
        bracketed: Boolean,
    ): String {
        val safeTime = timeMs.coerceAtLeast(0L)
        val minutes = safeTime / 60000L
        val seconds = (safeTime % 60000L) / 1000L
        val millis = safeTime % 1000L
        val timestamp = String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
        return if (bracketed) "[$timestamp]" else "<$timestamp>"
    }
}
