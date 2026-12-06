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
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.constants.QuickPicksDisplayMode
import moe.rukamori.archivetune.constants.RecommendationMode
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.models.SimilarRecommendation
import moe.rukamori.archivetune.podcast.PodcastPlaybackRequest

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
    val speedDialItems: ImmutableList<LocalItem>,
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
    val recommendationMode: RecommendationMode = RecommendationMode.SMART,
    val spotifyBlendRatio: Int = 50,
    val personalMixSongs: ImmutableList<Song> = ImmutableList.of(),
    val personalMixPoolSize: Int = 0,
    val hasMixedBlendSources: Boolean = false,
)

// [FIX-ZCODE] Wave 6 (owner request): home "mixes" section between quick picks and daily
// discover — one page = 9 recent tracks of one source; tapping a page immediately starts
// a mix/jam seeded by those tracks.
@Immutable
data class HomeMixPage(
    val id: String,
    val source: HomeMixSource,
    val tracks: List<Song>,
)

// [FIX-ZCODE] Wave 8 (owner request): mixes must draw from all recent sources —
// YouTube, Spotify and SoundCloud alike.
enum class HomeMixSource {
    YOUTUBE,
    SPOTIFY,
    SOUNDCLOUD,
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

    data class SetRecommendationMode(
        val mode: RecommendationMode,
    ) : HomeAction

    data class SetSpotifyBlendRatio(
        val ratio: Int,
    ) : HomeAction

    data object ShufflePersonalMix : HomeAction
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
