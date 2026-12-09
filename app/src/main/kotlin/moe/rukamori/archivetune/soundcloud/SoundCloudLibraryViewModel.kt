/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.soundcloud

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.utils.runWithBoundedTimeout
import timber.log.Timber
import javax.inject.Inject

private const val SOUNDCLOUD_LOAD_TIMEOUT_MS = 20_000L

@HiltViewModel
class SoundCloudLibraryViewModel
    @Inject
    constructor() : ViewModel() {

        val genres = listOf("Trending", "Phonk", "Electronic", "Hip-Hop", "Rock", "Pop", "Ambient")

        private val _selectedGenre = MutableStateFlow("Trending")
        val selectedGenre: StateFlow<String> = _selectedGenre.asStateFlow()

        private val _query = MutableStateFlow("")
        val query: StateFlow<String> = _query.asStateFlow()

        private val _tracks = MutableStateFlow<List<SoundCloudAudioProvider.SoundCloudTrackMetadata>>(emptyList())
        val tracks: StateFlow<List<SoundCloudAudioProvider.SoundCloudTrackMetadata>> = _tracks.asStateFlow()

        private val _playlists = MutableStateFlow<List<SoundCloudAudioProvider.SoundCloudPlaylistResult>>(emptyList())
        val playlists: StateFlow<List<SoundCloudAudioProvider.SoundCloudPlaylistResult>> = _playlists.asStateFlow()

        private val _isLoading = MutableStateFlow(false)
        val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

        private val _isRefreshing = MutableStateFlow(false)
        val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

        private val _errorMessage = MutableStateFlow<String?>(null)
        val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

        private var activeLoadJob: Job? = null
        private var loadGeneration = 0L

        init {
            loadGenreContent("Trending")
        }

        fun onGenreSelected(genre: String) {
            _selectedGenre.value = genre
            _query.value = ""
            loadGenreContent(genre)
        }

        fun onQueryChange(newQuery: String) {
            _query.value = newQuery
            if (newQuery.isBlank()) {
                loadGenreContent(_selectedGenre.value)
            } else {
                performSearch(newQuery)
            }
        }

        fun refresh() {
            launchBoundedLoad(isPullToRefresh = true, failureLabel = "SoundCloud refresh failed") {
                SoundCloudAudioProvider.invalidateClientId()
                if (_query.value.isNotBlank()) {
                    loadSearchContentInternal(_query.value)
                } else {
                    loadGenreContentInternal(_selectedGenre.value)
                }
            }
        }

        private fun loadGenreContent(genre: String) {
            launchBoundedLoad(
                isPullToRefresh = false,
                failureLabel = "Failed to load SoundCloud content for $genre",
            ) {
                loadGenreContentInternal(genre)
            }
        }

        private fun performSearch(searchQuery: String) {
            launchBoundedLoad(
                isPullToRefresh = false,
                failureLabel = "SoundCloud search failed for $searchQuery",
            ) {
                loadSearchContentInternal(searchQuery)
            }
        }

        private fun launchBoundedLoad(
            isPullToRefresh: Boolean,
            failureLabel: String,
            block: suspend () -> Unit,
        ) {
            activeLoadJob?.cancel()
            val generation = ++loadGeneration
            activeLoadJob =
                viewModelScope.launch(Dispatchers.IO) {
                    if (isPullToRefresh) {
                        _isRefreshing.value = true
                    } else {
                        _isLoading.value = true
                    }
                    _errorMessage.value = null
                    try {
                        runWithBoundedTimeout(SOUNDCLOUD_LOAD_TIMEOUT_MS, block)
                            .onFailure { error ->
                                Timber.tag("SoundCloudLibVM").e(error, failureLabel)
                                if (generation == loadGeneration) {
                                    _errorMessage.value = error.localizedMessage
                                }
                            }
                    } finally {
                        if (generation == loadGeneration) {
                            if (isPullToRefresh) {
                                _isRefreshing.value = false
                            } else {
                                _isLoading.value = false
                            }
                        }
                    }
                }
        }

        private suspend fun loadGenreContentInternal(genre: String) {
            val searchTerm = if (genre == "Trending") "top hits" else genre
            val (fetchedTracks, fetchedPlaylists) = loadSoundCloudContent(searchTerm)
            _tracks.value = fetchedTracks
            _playlists.value = fetchedPlaylists
        }

        private suspend fun loadSearchContentInternal(searchQuery: String) {
            val (fetchedTracks, fetchedPlaylists) = loadSoundCloudContent(searchQuery)
            _tracks.value = fetchedTracks
            _playlists.value = fetchedPlaylists
        }

        private suspend fun loadSoundCloudContent(
            term: String,
        ): Pair<List<SoundCloudAudioProvider.SoundCloudTrackMetadata>, List<SoundCloudAudioProvider.SoundCloudPlaylistResult>> {
            val fetchedTracks = SoundCloudAudioProvider.searchMetadata(term = term, limit = 30)
            val fetchedPlaylists = SoundCloudAudioProvider.searchPlaylists(term = term, limit = 15)
            return fetchedTracks to fetchedPlaylists
        }
    }
