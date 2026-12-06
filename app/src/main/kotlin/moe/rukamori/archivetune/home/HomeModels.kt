/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.google.common.collect.ImmutableList
import java.net.URI
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.QuickPicksDisplayMode
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.models.SimilarRecommendation
import moe.rukamori.archivetune.podcast.PodcastPlaybackRequest
import moe.rukamori.archivetune.spotify.models.SpotifyPlaylist
import moe.rukamori.archivetune.spotify.models.SpotifyTrack

sealed interface HomeScreenState {
    data object Loading : HomeScreenState

    @Immutable
    data class Success(
        val uiState: HomeUiState,
    ) : HomeScreenState

    data object Empty : HomeScreenState

    @Immutable
    data class Error(
        @StringRes val messageResId: Int,
    ) : HomeScreenState
}

@Immutable
data class HomeUiState(
    val quickPicks: ImmutableList<Song>,
    val speedDialPages: ImmutableList<ImmutableList<HomeSpeedDialItem>>,
    val forgottenFavorites: ImmutableList<Song>,
    val keepListening: ImmutableList<LocalItem>,
    val similarRecommendations: ImmutableList<SimilarRecommendation>,
    val accountPlaylists: ImmutableList<PlaylistItem>,
    val homePage: HomePage?,
    val remoteQuickPicks: HomePage.Section?,
    val communitySection: HomePage.Section?,
    val selectedChip: HomePage.Chip?,
    val accountName: String,
    val accountImageUrl: String?,
    val quickPicksMode: QuickPicks,
    val quickPicksDisplayMode: QuickPicksDisplayMode,
    val showCategoryChips: Boolean,
    val showTonalBackdrop: Boolean,
    val isRefreshing: Boolean,
    val isLoadingMore: Boolean,
    val mixPages: ImmutableList<HomeMixPage> = ImmutableList.of(),
    val homeSectionsConfig: HomeSectionsConfig = HomeSectionsConfig(),
    val downloadedSongs: ImmutableList<Song> = ImmutableList.of(),
    val pinnedPlaylists: ImmutableList<Playlist> = ImmutableList.of(),
)

/**
 * One page of "Mixes for you" — up to 9 diverse tracks from the user's listening history
 * bucketed into 3 swipeable windows (Last 30 / Last 60 / Last 90) with zero cross-page dupes.
 */
@Immutable
data class HomeMixPage(
    val id: String,
    val windowSize: Int,
    val tracks: List<Song>,
)

/**
 * One tile inside the YTM-style "Speed dial" 3x3 grid (3 swipeable pages),
 * blending YTM discovery/playlists/library with semi-random Spotify tracks & playlists.
 */
@Immutable
sealed interface HomeSpeedDialItem {
    val stableKey: String
    val isPinned: Boolean

    @Immutable
    data class Local(
        val item: LocalItem,
        override val isPinned: Boolean = false,
    ) : HomeSpeedDialItem {
        override val stableKey: String get() = "local:${item.id}"
    }

    @Immutable
    data class YouTube(
        val item: YTItem,
        override val isPinned: Boolean = false,
    ) : HomeSpeedDialItem {
        override val stableKey: String get() = "yt:${item.id}"
    }

    @Immutable
    data class SpotifyPlaylistTile(
        val playlist: SpotifyPlaylist,
        override val isPinned: Boolean = false,
    ) : HomeSpeedDialItem {
        override val stableKey: String get() = "sp_pl:${playlist.id}"
    }

    @Immutable
    data class SpotifyTrackTile(
        val track: SpotifyTrack,
        override val isPinned: Boolean = false,
    ) : HomeSpeedDialItem {
        override val stableKey: String get() = "sp_tr:${track.id}"
    }
}

internal val HomeSpeedDialItem.artworkUrl: String?
    get() =
        when (this) {
            is HomeSpeedDialItem.Local ->
                when (val local = item) {
                    is Playlist -> sequenceOf(local.playlist.thumbnailUrl) + local.songThumbnails.asSequence()
                    else -> sequenceOf(local.thumbnailUrl)
                }

            is HomeSpeedDialItem.YouTube -> sequenceOf(item.thumbnail)
            is HomeSpeedDialItem.SpotifyPlaylistTile -> playlist.images.asSequence().map { it.url }
            is HomeSpeedDialItem.SpotifyTrackTile -> track.album?.images.orEmpty().asSequence().map { it.url }
        }.firstNotNullOfOrNull(::normalizeSpeedDialArtworkUrl)

private val spotifyArtworkId = Regex("[0-9a-fA-F]{40}")

internal fun normalizeSpeedDialArtworkUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
    if (value.startsWith("spotify:image:")) {
        val id = value.removePrefix("spotify:image:")
        return if (spotifyArtworkId.matches(id)) "https://i.scdn.co/image/$id" else null
    }
    val url = if (value.startsWith("//")) "https:$value" else value
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    return when (uri.scheme?.lowercase()) {
        "http", "https" -> url.takeIf { uri.host != null }
        "content" -> url.takeIf { !uri.authority.isNullOrBlank() }
        "file" -> url.takeIf { !uri.path.isNullOrBlank() }
        else -> null
    }
}

fun HomePage.Section.hasVisibleContent(): Boolean = items.isNotEmpty() || featuredCards.isNotEmpty()

sealed interface HomeAction {
    data object Refresh : HomeAction

    data class SelectChip(
        val chip: HomePage.Chip?,
    ) : HomeAction

    data class LoadMore(
        val continuation: String?,
    ) : HomeAction

    data class OpenRemoteItem(
        val itemId: String,
    ) : HomeAction

    data object ShuffleMixes : HomeAction

    data object RefreshSpeedDial : HomeAction

}

sealed interface HomeEvent {
    data class OpenPodcast(
        val browseId: String,
    ) : HomeEvent

    @Immutable
    data class PlayPodcastEpisode(
        val request: PodcastPlaybackRequest,
    ) : HomeEvent
}
