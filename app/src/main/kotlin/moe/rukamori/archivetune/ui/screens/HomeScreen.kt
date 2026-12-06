/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import moe.rukamori.archivetune.constants.HomeFeedStyle
import moe.rukamori.archivetune.constants.HomeFeedStyleKey
import moe.rukamori.archivetune.constants.HomeSectionOrderKey
import moe.rukamori.archivetune.constants.MinimalHomeModeKey
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import kotlinx.coroutines.CoroutineScope
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.spotify.SpotifyDiscoveryProvider
import moe.rukamori.archivetune.spotify.SpotifyLibraryViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import moe.rukamori.archivetune.constants.QuickPicks
import moe.rukamori.archivetune.home.HomeAction
import moe.rukamori.archivetune.home.HomeEvent
import moe.rukamori.archivetune.home.HomeScreenState
import moe.rukamori.archivetune.home.HomeSection
import moe.rukamori.archivetune.home.HomeUiState
import moe.rukamori.archivetune.home.hasVisibleContent
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.playback.queues.YouTubeQueue
import moe.rukamori.archivetune.ui.component.CustomizeHomeDialog
import moe.rukamori.archivetune.ui.component.ExpressivePullToRefreshBox
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.MenuState
import moe.rukamori.archivetune.ui.utils.SnapLayoutInfoProvider
import moe.rukamori.archivetune.viewmodels.HomeViewModel

private val HomeFeedMaxWidth = 1_200.dp
internal val LocalHomeFeedStyle = staticCompositionLocalOf { HomeFeedStyle.STANDARD }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel,
    headerScrollConnection: NestedScrollConnection? = null,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val menuState = LocalMenuState.current
    val haptic = LocalHapticFeedback.current

    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel, playerConnection, navController) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.OpenPodcast -> navController.navigate("podcast/${Uri.encode(event.browseId)}")
                is HomeEvent.PlayPodcastEpisode -> {
                    playerConnection.playQueue(
                        ListQueue(
                            title = event.request.title,
                            items = event.request.items.map { metadata -> metadata.toMediaItem() },
                            startIndex = event.request.startIndex,
                        ),
                    )
                }
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val forgottenFavoritesGridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val scrollToTop =
        backStackEntry
            ?.savedStateHandle
            ?.getStateFlow("scrollToTop", false)
            ?.collectAsStateWithLifecycle()

    LaunchedEffect(scrollToTop?.value) {
        if (scrollToTop?.value == true) {
            lazyListState.animateScrollToItem(0)
            backStackEntry?.savedStateHandle?.set("scrollToTop", false)
        }
    }

    val successState = screenState as? HomeScreenState.Success
    val uiState = successState?.uiState
    val selectedChip = uiState?.selectedChip

    LaunchedEffect(uiState?.homePage?.continuation) {
        val continuation = uiState?.homePage?.continuation ?: return@LaunchedEffect
        snapshotFlow {
            val layoutInfo = lazyListState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
            lastVisibleIndex != null && lastVisibleIndex >= layoutInfo.totalItemsCount - 3
        }.collect { shouldLoadMore ->
            if (shouldLoadMore) {
                viewModel.onAction(HomeAction.LoadMore(continuation))
            }
        }
    }

    var lastForgottenIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val currentForgottenIds = remember(uiState?.forgottenFavorites) {
        uiState?.forgottenFavorites?.map { it.id }.orEmpty()
    }
    LaunchedEffect(currentForgottenIds) {
        if (currentForgottenIds.isNotEmpty() && lastForgottenIds.isNotEmpty() && currentForgottenIds != lastForgottenIds) {
            forgottenFavoritesGridState.scrollToItem(0)
        }
        if (currentForgottenIds.isNotEmpty()) {
            lastForgottenIds = currentForgottenIds
        }
    }

    if (selectedChip != null) {
        BackHandler {
            viewModel.onAction(HomeAction.SelectChip(selectedChip))
        }
    }

    LaunchedEffect(uiState?.showCategoryChips, selectedChip) {
        if (uiState?.showCategoryChips == false && selectedChip != null) {
            viewModel.onAction(HomeAction.SelectChip(selectedChip))
        }
    }

    // Attach the shell's floating-header connection inside this screen (Step 2b) so
    // Home's scroll/fling writes Home's own header state and can't leak into another
    // route's header. Bubbling reaches this ancestor Box before any shell connection.
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .then(
                    if (headerScrollConnection != null) {
                        Modifier.nestedScroll(headerScrollConnection)
                    } else {
                        Modifier
                    },
                ),
    ) {
        when (val state = screenState) {
            HomeScreenState.Loading -> {
                HomeStatePane(
                    iconResId = null,
                    messageResId = null,
                    showLoadingIndicator = true,
                )
            }

            HomeScreenState.Empty -> {
                HomeStatePane(
                    iconResId = R.drawable.music_note,
                    messageResId = R.string.no_results_found,
                    actionResId = R.string.retry,
                    onAction = { viewModel.onAction(HomeAction.Refresh) },
                )
            }

            is HomeScreenState.Error -> {
                HomeStatePane(
                    iconResId = R.drawable.info,
                    messageResId = state.messageResId,
                    actionResId = R.string.retry,
                    onAction = { viewModel.onAction(HomeAction.Refresh) },
                )
            }

            is HomeScreenState.Success -> {
                val (homeStyle) = rememberEnumPreference(HomeFeedStyleKey, HomeFeedStyle.STANDARD)
                CompositionLocalProvider(LocalHomeFeedStyle provides homeStyle) {
                    HomeContent(
                        uiState = state.uiState,
                        mediaMetadata = mediaMetadata,
                        isPlaying = isPlaying,
                        navController = navController,
                        playerConnection = playerConnection,
                        menuState = menuState,
                        haptic = haptic,
                        scope = scope,
                        lazyListState = lazyListState,
                        forgottenFavoritesGridState = forgottenFavoritesGridState,
                        onAction = viewModel::onAction,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeStatePane(
    @DrawableRes iconResId: Int?,
    @StringRes messageResId: Int?,
    modifier: Modifier = Modifier,
    @StringRes actionResId: Int? = null,
    showLoadingIndicator: Boolean = false,
    onAction: (() -> Unit)? = null,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .fillMaxSize()
                .padding(LocalPlayerAwareWindowInsets.current.asPaddingValues()),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            if (showLoadingIndicator) {
                LoadingIndicator()
            } else {
                iconResId?.let {
                    Icon(
                        painter = painterResource(it),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                }
                messageResId?.let {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(it),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (actionResId != null && onAction != null) {
                    Spacer(Modifier.height(20.dp))
                    FilledTonalButton(onClick = onAction) {
                        Text(stringResource(actionResId))
                    }
                }
            }
        }
    }
}

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun HomeContent(
    uiState: HomeUiState,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    lazyListState: androidx.compose.foundation.lazy.LazyListState,
    forgottenFavoritesGridState: LazyGridState,
    onAction: (HomeAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val remoteQuickPicks =
        uiState
            .takeIf { it.quickPicksMode == QuickPicks.QUICK_PICKS }
            ?.remoteQuickPicks
    val feedWidth = when (LocalHomeFeedStyle.current) {
        HomeFeedStyle.COMPACT, HomeFeedStyle.NOW -> 760.dp
        HomeFeedStyle.GALLERY, HomeFeedStyle.COVERS -> 1_400.dp
        HomeFeedStyle.STANDARD -> HomeFeedMaxWidth
    }
    val tonalStart = MaterialTheme.colorScheme.primaryContainer
    val tonalMiddle = MaterialTheme.colorScheme.secondaryContainer
    Box(modifier = modifier.fillMaxSize()) {
        if (uiState.showTonalBackdrop) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(430.dp)
                        .align(Alignment.TopCenter)
                        .drawWithCache {
                            val brush =
                                Brush.verticalGradient(
                                    0f to tonalStart.copy(alpha = 0.30f),
                                    0.42f to tonalMiddle.copy(alpha = 0.14f),
                                    1f to Color.Transparent,
                                )
                            onDrawBehind { drawRect(brush) }
                        },
            )
        }

        var userPullRefreshing by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(uiState.isRefreshing) {
            if (!uiState.isRefreshing) {
                userPullRefreshing = false
            }
        }
        val showPullToRefreshIndicator =
            uiState.isRefreshing &&
                (
                    userPullRefreshing ||
                        (
                            uiState.keepListening.isEmpty() &&
                                uiState.quickPicks.isEmpty() &&
                                uiState.remoteQuickPicks == null
                            )
                    )

        ExpressivePullToRefreshBox(
            isRefreshing = showPullToRefreshIndicator,
            onRefresh = {
                userPullRefreshing = true
                onAction(HomeAction.Refresh)
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val forgottenItemWidthFactor = if (maxWidth * 0.475f >= 320.dp) 0.475f else 0.9f
                val forgottenItemWidth = maxWidth.coerceAtMost(feedWidth) * forgottenItemWidthFactor
                val forgottenSnapLayoutInfoProvider =
                    remember(forgottenFavoritesGridState, forgottenItemWidthFactor) {
                        SnapLayoutInfoProvider(
                            lazyGridState = forgottenFavoritesGridState,
                            positionInLayout = { layoutSize, itemSize ->
                                layoutSize * forgottenItemWidthFactor / 2f - itemSize / 2f
                            },
                        )
                    }

                val discoverPool =
                    remember(uiState.keepListening, uiState.quickPicks, uiState.forgottenFavorites) {
                        (uiState.keepListening + uiState.quickPicks + uiState.forgottenFavorites).distinctBy(LocalItem::stableHomeKey)
                    }
                val remoteTrending =
                    remember(uiState.remoteQuickPicks) {
                        uiState.remoteQuickPicks?.items?.filterIsInstance<SongItem>() ?: emptyList()
                    }
                // [FIX-ZCODE] Wave 8 (owner request): Daily Mix 1/2 shipped with made-up
                // IDs and never opened. The shelf is now built from the user's real
                // Spotify playlists (personalized "made for you" ones first), with the
                // curated public playlists only as fallback.
                val spotifyLibraryViewModel: SpotifyLibraryViewModel = hiltViewModel()
                val spotifyUserPlaylists by spotifyLibraryViewModel.playlists.collectAsStateWithLifecycle()
                var hasRefreshedSpotify by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (!hasRefreshedSpotify) {
                        hasRefreshedSpotify = true
                        spotifyLibraryViewModel.refreshPlaylists()
                    }
                }
                val spotifyPlaylists =
                    remember(spotifyUserPlaylists) {
                        SpotifyDiscoveryProvider.homePlaylists(spotifyUserPlaylists)
                    }
                val spotifyTracks = remember { SpotifyDiscoveryProvider.trendingTracks }
                var showCustomizeHomeDialog by rememberSaveable { mutableStateOf(false) }

                if (showCustomizeHomeDialog) {
                    CustomizeHomeDialog(
                        initialConfig = uiState.homeSectionsConfig,
                        onDismiss = { showCustomizeHomeDialog = false },
                        onConfirm = { updatedConfig ->
                            onAction(HomeAction.UpdateHomeSections(updatedConfig))
                            showCustomizeHomeDialog = false
                        },
                    )
                }

                var showHomeCustomizer by rememberSaveable { mutableStateOf(false) }
                val (homeSectionOrderRaw) = rememberPreference(HomeSectionOrderKey, "")
                val (minimalMode) = rememberPreference(MinimalHomeModeKey, false)
                val homeFeedStyle = LocalHomeFeedStyle.current
                val orderedVisibleSections =
                    remember(homeSectionOrderRaw, uiState.homeHiddenSections, minimalMode) {
                        HomeLayoutPolicy.visibleSections(homeSectionOrderRaw, uiState.homeHiddenSections)
                            .filter { !minimalMode || it == HomeSectionId.CONTINUE_LISTEN }
                    }

                if (showHomeCustomizer) {
                    HomeCustomizerSheet(
                        currentStyle = homeFeedStyle,
                        sectionOrderRaw = homeSectionOrderRaw,
                        hiddenSections = uiState.homeHiddenSections,
                        onDismiss = { showHomeCustomizer = false },
                    )
                }

                LazyColumn(
                    state = lazyListState,
                    contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
                    modifier =
                        Modifier
                            .widthIn(max = feedWidth)
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                ) {
                    if (homeFeedStyle == HomeFeedStyle.NOW || homeFeedStyle == HomeFeedStyle.COVERS) {
                        item(
                            key = "home_customize_bar",
                            contentType = "customize_bar",
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                FilterChip(
                                    selected = showHomeCustomizer,
                                    onClick = { showHomeCustomizer = !showHomeCustomizer },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.tune),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(stringResource(R.string.home_customize_button)) },
                                )
                            }
                        }
                    }

                    if (uiState.showCategoryChips) {
                        item(
                            key = "home_category_chips",
                            contentType = "category_chips",
                        ) {
                            HomeCategoryChips(
                                chips = uiState.homePage?.chips.orEmpty(),
                                selectedChip = uiState.selectedChip,
                                onChipSelected = { onAction(HomeAction.SelectChip(it)) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }

                    when (homeFeedStyle) {
                        HomeFeedStyle.NOW ->
                            renderNowLayout(
                                uiState = uiState,
                                orderedVisibleSections = orderedVisibleSections,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                scope = scope,
                                forgottenFavoritesGridState = forgottenFavoritesGridState,
                                forgottenItemWidth = forgottenItemWidth,
                                forgottenSnapLayoutInfoProvider = forgottenSnapLayoutInfoProvider,
                                spotifyPlaylists = spotifyPlaylists,
                                spotifyTracks = spotifyTracks,
                                onAction = onAction,
                                sectionSpacer = { spacerKey -> sectionSpacer(spacerKey) },
                            )

                        HomeFeedStyle.COVERS ->
                            renderCoversLayout(
                                uiState = uiState,
                                orderedVisibleSections = orderedVisibleSections,
                                mediaMetadata = mediaMetadata,
                                isPlaying = isPlaying,
                                navController = navController,
                                playerConnection = playerConnection,
                                menuState = menuState,
                                haptic = haptic,
                                scope = scope,
                                forgottenFavoritesGridState = forgottenFavoritesGridState,
                                forgottenItemWidth = forgottenItemWidth,
                                forgottenSnapLayoutInfoProvider = forgottenSnapLayoutInfoProvider,
                                spotifyPlaylists = spotifyPlaylists,
                                spotifyTracks = spotifyTracks,
                                onAction = onAction,
                                sectionSpacer = { spacerKey -> sectionSpacer(spacerKey) },
                            )

                        HomeFeedStyle.STANDARD,
                        HomeFeedStyle.COMPACT,
                        HomeFeedStyle.GALLERY,
                        -> {
                            var hasRenderedSection = false
                            fun emitSectionSpacerIfNeeded(key: String) {
                                if (hasRenderedSection) {
                                    sectionSpacer(key)
                                }
                                hasRenderedSection = true
                            }

                            uiState.homeSectionsConfig.enabledOrder.forEach { section ->
                                when (section) {
                                    HomeSection.MIXES_FOR_YOU -> {
                                        if (uiState.mixPages.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("home_mix_pages")
                                            item(
                                                key = "home_mix_pages_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.home_mix_pages_title),
                                                    actionContent = {
                                                        IconButton(onClick = { onAction(HomeAction.ShuffleMixes) }) {
                                                            Icon(
                                                                painter = painterResource(R.drawable.shuffle),
                                                                contentDescription = stringResource(R.string.home_mix_shuffle_desc),
                                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.size(20.dp),
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_mix_pages",
                                                contentType = "mix_pages",
                                            ) {
                                                HomeMixPagesSection(
                                                    pages = uiState.mixPages,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    scope = scope,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.SPEED_DIAL -> {
                                        if (uiState.speedDialPages.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("speed_dial")
                                            item(
                                                key = "home_speed_dial_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.speed_dial),
                                                    actionContent = {
                                                        IconButton(onClick = { onAction(HomeAction.RefreshSpeedDial) }) {
                                                            Icon(
                                                                painter = painterResource(R.drawable.cached),
                                                                contentDescription = stringResource(R.string.speed_dial_refresh_desc),
                                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.size(20.dp),
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_speed_dial",
                                                contentType = "speed_dial",
                                            ) {
                                                SpeedDialSection(
                                                    speedDialPages = uiState.speedDialPages,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    scope = scope,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.QUICK_PICKS -> {
                                        if (remoteQuickPicks?.items?.isNotEmpty() == true) {
                                            emitSectionSpacerIfNeeded("remote_quick_picks")
                                            item(
                                                key = "home_remote_quick_picks_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.quick_picks),
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_remote_quick_picks",
                                                contentType = "quick_picks",
                                            ) {
                                                RemoteQuickPicksSection(
                                                    section = remoteQuickPicks,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    displayMode = uiState.quickPicksDisplayMode,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        } else if (
                                            uiState.quickPicksMode == QuickPicks.LAST_LISTEN &&
                                                uiState.quickPicks.isNotEmpty()
                                        ) {
                                            emitSectionSpacerIfNeeded("quick_picks")
                                            item(
                                                key = "home_quick_picks_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.quick_picks),
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_quick_picks",
                                                contentType = "quick_picks",
                                            ) {
                                                QuickPicksSection(
                                                    quickPicks = uiState.quickPicks,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    displayMode = uiState.quickPicksDisplayMode,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.SPOTIFY_DAILY_DISCOVER -> {
                                        if (spotifyPlaylists.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("spotify_daily_discover")
                                            item(
                                                key = "home_spotify_discover_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.your_daily_discover),
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_spotify_discover",
                                                contentType = "media_shelf",
                                            ) {
                                                SpotifyDailyDiscoverSection(
                                                    playlists = spotifyPlaylists,
                                                    navController = navController,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.SPOTIFY_TRENDING -> {
                                        if (spotifyTracks.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("spotify_trending_songs")
                                            item(
                                                key = "home_spotify_trending_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.trending_songs_for_you),
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_spotify_trending",
                                                contentType = "media_shelf",
                                            ) {
                                                SpotifyTrendingSection(
                                                    tracks = spotifyTracks,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    playerConnection = playerConnection,
                                                    scope = scope,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.COMMUNITY -> {
                                        uiState.communitySection?.takeIf { s -> s.featuredCards.isNotEmpty() }?.let { community ->
                                            emitSectionSpacerIfNeeded("community")
                                            item(
                                                key = "home_community_header",
                                                contentType = "section_header",
                                            ) {
                                                val playAll =
                                                    remember(community.playEndpoint, playerConnection) {
                                                        community.playEndpoint?.let { endpoint ->
                                                            { playerConnection.playQueue(YouTubeQueue.playlist(endpoint)) }
                                                        }
                                                    }
                                                HomePageSectionTitle(
                                                    section = community,
                                                    navController = navController,
                                                    onPlayAll = playAll,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_community",
                                                contentType = "featured_playlist_shelf",
                                            ) {
                                                HomePageSectionContent(
                                                    section = community,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    scope = scope,
                                                    onOpenRemoteItem = { itemId -> onAction(HomeAction.OpenRemoteItem(itemId)) },
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.ACCOUNT_PLAYLISTS -> {
                                        if (uiState.accountPlaylists.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("account_playlists")
                                            item(
                                                key = "home_account_playlists",
                                                contentType = "media_shelf",
                                            ) {
                                                Column(modifier = Modifier.animateItem()) {
                                                    AccountPlaylistsTitle(
                                                        accountName = uiState.accountName,
                                                        accountImageUrl = uiState.accountImageUrl,
                                                        onClick = { navController.navigate("account") },
                                                    )
                                                    AccountPlaylistsSection(
                                                        accountPlaylists = uiState.accountPlaylists,
                                                        mediaMetadata = mediaMetadata,
                                                        isPlaying = isPlaying,
                                                        navController = navController,
                                                        playerConnection = playerConnection,
                                                        menuState = menuState,
                                                        haptic = haptic,
                                                        scope = scope,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    HomeSection.FORGOTTEN_FAVORITES -> {
                                        if (uiState.forgottenFavorites.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("forgotten_favorites")
                                            item(
                                                key = "home_forgotten_favorites_header",
                                                contentType = "section_header",
                                            ) {
                                                HomeSectionHeader(
                                                    title = stringResource(R.string.forgotten_favorites),
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                            item(
                                                key = "home_forgotten_favorites",
                                                contentType = "song_shelf",
                                            ) {
                                                ForgottenFavoritesSection(
                                                    forgottenFavorites = uiState.forgottenFavorites,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    horizontalLazyGridItemWidth = forgottenItemWidth,
                                                    lazyGridState = forgottenFavoritesGridState,
                                                    snapLayoutInfoProvider = forgottenSnapLayoutInfoProvider,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.SIMILAR_RECOMMENDATIONS -> {
                                        if (uiState.similarRecommendations.isNotEmpty()) {
                                            emitSectionSpacerIfNeeded("similar_recommendations")
                                            item(
                                                key = "home_similar_recommendations",
                                                contentType = "discovery_decks",
                                            ) {
                                                SimilarRecommendationsSection(
                                                    recommendations = uiState.similarRecommendations,
                                                    mediaMetadata = mediaMetadata,
                                                    isPlaying = isPlaying,
                                                    navController = navController,
                                                    playerConnection = playerConnection,
                                                    menuState = menuState,
                                                    haptic = haptic,
                                                    scope = scope,
                                                    modifier = Modifier.animateItem(),
                                                )
                                            }
                                        }
                                    }

                                    HomeSection.YOUTUBE_HOME_SECTIONS -> {
                                        uiState.homePage
                                            ?.sections
                                            .orEmpty()
                                            .filter(HomePage.Section::hasVisibleContent)
                                            .forEachIndexed { index, remoteSection ->
                                                val sectionKey = "${remoteSection.endpoint?.browseId ?: remoteSection.title}_$index"
                                                emitSectionSpacerIfNeeded("remote_$sectionKey")
                                                item(
                                                    key = "home_remote_header_$sectionKey",
                                                    contentType = "section_header",
                                                ) {
                                                    val playAll =
                                                        remember(remoteSection.playEndpoint, playerConnection) {
                                                            remoteSection.playEndpoint?.let { endpoint ->
                                                                { playerConnection.playQueue(YouTubeQueue.playlist(endpoint)) }
                                                            }
                                                        }
                                                    HomePageSectionTitle(
                                                        section = remoteSection,
                                                        navController = navController,
                                                        onPlayAll = playAll,
                                                        modifier = Modifier.animateItem(),
                                                    )
                                                }
                                                item(
                                                    key = "home_remote_$sectionKey",
                                                    contentType = "media_shelf",
                                                ) {
                                                    HomePageSectionContent(
                                                        section = remoteSection,
                                                        mediaMetadata = mediaMetadata,
                                                        isPlaying = isPlaying,
                                                        navController = navController,
                                                        playerConnection = playerConnection,
                                                        menuState = menuState,
                                                        haptic = haptic,
                                                        scope = scope,
                                                        onOpenRemoteItem = { itemId -> onAction(HomeAction.OpenRemoteItem(itemId)) },
                                                        modifier = Modifier.animateItem(),
                                                    )
                                                }
                                            }
                                    }
                                }
                            }

                            item(
                                key = "home_customize_footer",
                                contentType = "customize_home_footer",
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp)
                                            .animateItem(),
                                ) {
                                    OutlinedButton(onClick = { showCustomizeHomeDialog = true }) {
                                        Icon(
                                            painter = painterResource(R.drawable.tune),
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(text = stringResource(R.string.customize_home_title))
                                    }
                                }
                            }
                        }
                    }
                    if (uiState.isLoadingMore) {
                        item(
                            key = "home_loading_more",
                            contentType = "loading",
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp)
                                        .animateItem(),
                            ) {
                                LoadingIndicator()
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.sectionSpacer(key: String) {
    item(
        key = "home_section_spacer_$key",
        contentType = "section_spacer",
    ) {
        Spacer(Modifier.height(
            when (LocalHomeFeedStyle.current) {
                HomeFeedStyle.COMPACT, HomeFeedStyle.NOW -> 6.dp
                HomeFeedStyle.GALLERY, HomeFeedStyle.COVERS -> 26.dp
                HomeFeedStyle.STANDARD -> 18.dp
            },
        ))
    }
}
