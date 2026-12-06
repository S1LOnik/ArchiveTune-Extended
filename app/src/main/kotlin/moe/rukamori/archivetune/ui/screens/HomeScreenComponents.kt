/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.home.HomeMixPage
import moe.rukamori.archivetune.home.HomeSpeedDialItem
import moe.rukamori.archivetune.home.MixSourceKind
import moe.rukamori.archivetune.home.RecommendationEngine
import moe.rukamori.archivetune.spotify.Spotify
import moe.rukamori.archivetune.spotify.SpotifyPlaybackResolver
import moe.rukamori.archivetune.spotify.SpotifyPlaylistQueue
import moe.rukamori.archivetune.spotify.models.SpotifyImage
import moe.rukamori.archivetune.spotify.models.SpotifyPlaylist
import moe.rukamori.archivetune.spotify.models.SpotifySimpleAlbum
import moe.rukamori.archivetune.spotify.models.SpotifySimpleArtist
import moe.rukamori.archivetune.spotify.models.SpotifyTrack
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ListItemHeight
import moe.rukamori.archivetune.constants.ListThumbnailSize
import moe.rukamori.archivetune.constants.QuickPicksDisplayMode
import moe.rukamori.archivetune.constants.ShowMixSongTitlesKey
import moe.rukamori.archivetune.constants.ThumbnailCornerRadius
import androidx.compose.ui.unit.sp
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.LocalItem
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.EpisodeItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.PodcastItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.innertube.models.YTItem
import moe.rukamori.archivetune.innertube.pages.HomePage
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.SimilarRecommendation
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.soundcloud.SoundCloudAudioProvider
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.playback.queues.YouTubeQueue
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ItemThumbnail
import moe.rukamori.archivetune.ui.component.MenuState
import moe.rukamori.archivetune.ui.component.SongListItem
import moe.rukamori.archivetune.ui.component.SpeedDialGridItem
import moe.rukamori.archivetune.ui.component.YouTubeGridItem
import moe.rukamori.archivetune.ui.component.YouTubeListItem
import moe.rukamori.archivetune.ui.menu.AlbumMenu
import moe.rukamori.archivetune.ui.menu.ArtistMenu
import moe.rukamori.archivetune.ui.menu.PlaylistMenu
import moe.rukamori.archivetune.ui.menu.SongMenu
import moe.rukamori.archivetune.ui.menu.SpotifyTrackMenu
import moe.rukamori.archivetune.ui.menu.YouTubeAlbumMenu
import moe.rukamori.archivetune.ui.menu.YouTubeArtistMenu
import moe.rukamori.archivetune.ui.menu.YouTubePlaylistMenu
import moe.rukamori.archivetune.ui.menu.YouTubeSongMenu
import moe.rukamori.archivetune.ui.utils.YtimgResizePolicy
import moe.rukamori.archivetune.ui.utils.resize
import moe.rukamori.archivetune.utils.TrackMetadataNormalizer
import moe.rukamori.archivetune.utils.joinByBullet
import moe.rukamori.archivetune.utils.makeTimeString
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import moe.rukamori.archivetune.ui.utils.SnapLayoutInfoProvider as buildSnapLayoutInfoProvider

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeCategoryChips(
    chips: List<HomePage.Chip>,
    selectedChip: HomePage.Chip?,
    onChipSelected: (HomePage.Chip) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        chips.forEach { chip ->
            val selected = chip == selectedChip
            FilterChip(
                selected = selected,
                onClick = { onChipSelected(chip) },
                label = {
                    Text(
                        text = chip.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon =
                    if (selected) {
                        {
                            Icon(
                                painter = painterResource(R.drawable.done),
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    },
                shapes = FilterChipDefaults.shapes(),
                colors =
                    FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                border = null,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    thumbnail: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    actionContent: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .then(if (onClick != null && actionContent == null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        thumbnail?.invoke()
        Column(
            verticalArrangement = Arrangement.Center,
            modifier =
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .then(if (onClick != null && actionContent != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            label?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLargeEmphasized,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (actionContent != null) {
            actionContent()
        } else if (onClick != null) {
            Icon(
                painter = painterResource(R.drawable.arrow_forward),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
)
@Composable
fun QuickPicksSection(
    quickPicks: List<Song>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    displayMode: QuickPicksDisplayMode,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    modifier: Modifier = Modifier,
) {
    val distinctQuickPicks = remember(quickPicks) { quickPicks.distinctBy { it.id } }

    when (displayMode) {
        QuickPicksDisplayMode.CARD -> {
            BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
                val heroHeight =
                    when {
                        maxWidth >= 840.dp -> 380.dp
                        maxWidth >= 600.dp -> 356.dp
                        else -> 332.dp
                    }
                val heroMaxWidth =
                    (maxWidth - 48.dp)
                        .coerceAtLeast(232.dp)
                        .coerceAtMost(440.dp)
                val density = LocalDensity.current
                val requestWidthPx = with(density) { heroMaxWidth.roundToPx().coerceAtLeast(1) }
                val requestHeightPx = with(density) { heroHeight.roundToPx().coerceAtLeast(1) }

                HorizontalCenteredHeroCarousel(
                    state = rememberCarouselState { distinctQuickPicks.size },
                    maxItemWidth = heroMaxWidth,
                    itemSpacing = 10.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(heroHeight),
                ) { index ->
                    val song = distinctQuickPicks[index]
                    val isActive = song.id == mediaMetadata?.id
                    val context = LocalContext.current
                    val imageRequest =
                        remember(song.song.thumbnailUrl, requestWidthPx, requestHeightPx) {
                            ImageRequest
                                .Builder(context)
                                .data(song.song.thumbnailUrl)
                                .size(Size(requestWidthPx, requestHeightPx))
                                .crossfade(true)
                                .build()
                        }

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .maskClip(MaterialTheme.shapes.extraLarge)
                                .maskBorder(
                                    BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                                    ),
                                    MaterialTheme.shapes.extraLarge,
                                ).focusable()
                                .combinedClickable(
                                    onClick = {
                                        if (isActive) {
                                            playerConnection.player.togglePlayPause()
                                        } else {
                                            playerConnection.playQueue(
                                                if (song.song.isLocal) {
                                                    ListQueue(items = listOf(song.toMediaItem()))
                                                } else {
                                                    YouTubeQueue.radio(song.toMediaMetadata())
                                                },
                                            )
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuState.show {
                                            SongMenu(
                                                originalSong = song,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                ),
                    ) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.48f to Color.Black.copy(alpha = 0.08f),
                                            1f to Color.Black.copy(alpha = 0.84f),
                                        ),
                                    ),
                        )

                        if (isActive && isPlaying) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = CircleShape,
                                tonalElevation = 2.dp,
                                modifier =
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(14.dp)
                                        .size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.volume_up),
                                        contentDescription = null,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(20.dp),
                        ) {
                            Text(
                                text = song.song.title,
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artists.joinToString { it.name },
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        QuickPicksDisplayMode.LIST -> {
            BoxWithConstraints(
                modifier = modifier.fillMaxWidth(),
            ) {
                val widthFactor = if (maxWidth * 0.475f >= 320.dp) 0.475f else 0.9f
                val itemWidth = maxWidth * widthFactor
                val lazyGridState = rememberLazyGridState()
                val snapLayoutInfoProvider =
                    remember(lazyGridState, widthFactor) {
                        buildSnapLayoutInfoProvider(
                            lazyGridState = lazyGridState,
                            positionInLayout = { layoutSize, itemSize ->
                                layoutSize * widthFactor / 2f - itemSize / 2f
                            },
                        )
                    }
                LazyHorizontalGrid(
                    state = lazyGridState,
                    rows = GridCells.Fixed(4),
                    flingBehavior = rememberSnapFlingBehavior(snapLayoutInfoProvider),
                    contentPadding =
                        WindowInsets.systemBars
                            .only(WindowInsetsSides.Horizontal)
                            .asPaddingValues(),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(ListItemHeight * 4),
                ) {
                    items(
                        items = distinctQuickPicks,
                        key = { it.id },
                        contentType = { "quick_pick_song" },
                    ) { song ->
                        SongListItem(
                            song = song,
                            showInLibraryIcon = true,
                            isActive = song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            isSwipeable = false,
                            trailingContent = {
                                IconButton(
                                    onClick = {
                                        menuState.show {
                                            SongMenu(
                                                originalSong = song,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.more_vert),
                                        contentDescription = null,
                                    )
                                }
                            },
                            modifier =
                                Modifier
                                    .width(itemWidth)
                                    .combinedClickable(
                                        onClick = {
                                            if (song.id == mediaMetadata?.id) {
                                                playerConnection.player.togglePlayPause()
                                            } else {
                                                playerConnection.playQueue(
                                                    if (song.song.isLocal) {
                                                        ListQueue(items = listOf(song.toMediaItem()))
                                                    } else {
                                                        YouTubeQueue.radio(song.toMediaMetadata())
                                                    },
                                                )
                                            }
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            menuState.show {
                                                SongMenu(
                                                    originalSong = song,
                                                    navController = navController,
                                                    onDismiss = menuState::dismiss,
                                                )
                                            }
                                        },
                                    ),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun RemoteQuickPicksSection(
    section: HomePage.Section,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    displayMode: QuickPicksDisplayMode,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    modifier: Modifier = Modifier,
) {
    val songs =
        remember(section.items) {
            section.items.filterIsInstance<SongItem>().distinctBy(SongItem::id)
        }

    when (displayMode) {
        QuickPicksDisplayMode.CARD -> {
            BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
                val heroHeight =
                    when {
                        maxWidth >= 840.dp -> 380.dp
                        maxWidth >= 600.dp -> 356.dp
                        else -> 332.dp
                    }
                val heroMaxWidth =
                    (maxWidth - 48.dp)
                        .coerceAtLeast(232.dp)
                        .coerceAtMost(440.dp)
                val density = LocalDensity.current
                val requestWidthPx = with(density) { heroMaxWidth.roundToPx().coerceAtLeast(1) }
                val requestHeightPx = with(density) { heroHeight.roundToPx().coerceAtLeast(1) }

                HorizontalCenteredHeroCarousel(
                    state = rememberCarouselState { songs.size },
                    maxItemWidth = heroMaxWidth,
                    itemSpacing = 10.dp,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(heroHeight),
                ) { index ->
                    val song = songs[index]
                    val isActive = song.id == mediaMetadata?.id
                    val context = LocalContext.current
                    val imageRequest =
                        remember(song.thumbnail, requestWidthPx, requestHeightPx) {
                            ImageRequest
                                .Builder(context)
                                .data(song.thumbnail)
                                .size(Size(requestWidthPx, requestHeightPx))
                                .crossfade(true)
                                .build()
                        }

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .maskClip(MaterialTheme.shapes.extraLarge)
                                .maskBorder(
                                    BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                                    ),
                                    MaterialTheme.shapes.extraLarge,
                                ).focusable()
                                .combinedClickable(
                                    onClick = {
                                        if (isActive) {
                                            playerConnection.player.togglePlayPause()
                                        } else {
                                            playerConnection.playQueue(
                                                YouTubeQueue(
                                                    endpoint = song.endpoint ?: WatchEndpoint(videoId = song.id),
                                                    preloadItem = song.toMediaMetadata(),
                                                ),
                                            )
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menuState.show {
                                            YouTubeSongMenu(
                                                song = song,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                ),
                    ) {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.48f to Color.Black.copy(alpha = 0.08f),
                                            1f to Color.Black.copy(alpha = 0.84f),
                                        ),
                                    ),
                        )

                        if (isActive && isPlaying) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = CircleShape,
                                tonalElevation = 2.dp,
                                modifier =
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(14.dp)
                                        .size(36.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.volume_up),
                                        contentDescription = null,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }

                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(20.dp),
                        ) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleLargeEmphasized,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artists.joinToString { artist -> artist.name },
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        QuickPicksDisplayMode.LIST -> {
            BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
                val widthFactor = if (maxWidth * 0.475f >= 320.dp) 0.475f else 0.9f
                val itemWidth = maxWidth * widthFactor
                val lazyGridState = rememberLazyGridState()
                val snapLayoutInfoProvider =
                    remember(lazyGridState, widthFactor) {
                        buildSnapLayoutInfoProvider(
                            lazyGridState = lazyGridState,
                            positionInLayout = { layoutSize, itemSize ->
                                layoutSize * widthFactor / 2f - itemSize / 2f
                            },
                        )
                    }
                LazyHorizontalGrid(
                    state = lazyGridState,
                    rows = GridCells.Fixed(4),
                    flingBehavior = rememberSnapFlingBehavior(snapLayoutInfoProvider),
                    contentPadding =
                        WindowInsets.systemBars
                            .only(WindowInsetsSides.Horizontal)
                            .asPaddingValues(),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(ListItemHeight * 4),
                ) {
                    items(
                        items = songs,
                        key = SongItem::id,
                        contentType = { "remote_quick_pick_song" },
                    ) { song ->
                        YouTubeListItem(
                            item = song,
                            isActive = song.id == mediaMetadata?.id,
                            isPlaying = isPlaying,
                            isSwipeable = false,
                            trailingContent = {
                                IconButton(
                                    onClick = {
                                        menuState.show {
                                            YouTubeSongMenu(
                                                song = song,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }
                                    },
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.more_vert),
                                        contentDescription = null,
                                    )
                                }
                            },
                            modifier =
                                Modifier
                                    .width(itemWidth)
                                    .combinedClickable(
                                        onClick = {
                                            if (song.id == mediaMetadata?.id) {
                                                playerConnection.player.togglePlayPause()
                                            } else {
                                                playerConnection.playQueue(
                                                    YouTubeQueue(
                                                        endpoint = song.endpoint ?: WatchEndpoint(videoId = song.id),
                                                        preloadItem = song.toMediaMetadata(),
                                                    ),
                                                )
                                            }
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            menuState.show {
                                                YouTubeSongMenu(
                                                    song = song,
                                                    navController = navController,
                                                    onDismiss = menuState::dismiss,
                                                )
                                            }
                                        },
                                    ),
                        )
                    }
                }
            }
        }
    }
}

private const val SpeedDialGridRows = 3
private const val SpeedDialGridColumns = 3
private const val SpeedDialItemsPerPage = SpeedDialGridRows * SpeedDialGridColumns

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpeedDialSection(
    speedDialPages: List<List<HomeSpeedDialItem>>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val nonEmptyPages = remember(speedDialPages) { speedDialPages.filter { it.isNotEmpty() } }
    if (nonEmptyPages.isEmpty()) return

    val speedDialTitle = stringResource(R.string.speed_dial)
    val spotifyJamTitle = stringResource(R.string.home_mix_spotify_label)
    val soundCloudMixTitle = stringResource(R.string.home_mix_soundcloud_label)
    val spacing = 10.dp

    val visibleGridRows =
        remember(nonEmptyPages) {
            if (nonEmptyPages.size == 1) {
                ((nonEmptyPages.first().size + SpeedDialGridColumns - 1) / SpeedDialGridColumns)
                    .coerceIn(1, SpeedDialGridRows)
            } else {
                SpeedDialGridRows
            }
        }
    val pagerState =
        rememberPagerState(
            pageCount = { nonEmptyPages.size },
        )

    LaunchedEffect(nonEmptyPages.size) {
        if (pagerState.currentPage > nonEmptyPages.lastIndex) {
            pagerState.scrollToPage(nonEmptyPages.lastIndex.coerceAtLeast(0))
        }
    }

    val selectedDotIndex by
        remember(pagerState, nonEmptyPages) {
            derivedStateOf {
                (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                    .roundToInt()
                    .coerceIn(0, (nonEmptyPages.size - 1).coerceAtLeast(0))
            }
        }
    val motionScheme = MaterialTheme.motionScheme

    fun playLocalSong(
        song: Song,
        pageSongs: List<Song>,
    ) {
        val id = song.song.id
        when {
            id.startsWith("spotify:track:") || id.startsWith("spotify://") -> {
                scope.launch(Dispatchers.IO) {
                    val seedTrack = song.toSpotifyTrack()
                    val preload = SpotifyPlaybackResolver.resolveToMetadata(seedTrack)
                    val jamTracks =
                        runCatching {
                            Spotify.recommendations(
                                seedTrackIds = listOf(seedTrack.id),
                                limit = 15,
                            ).getOrNull()?.tracks.orEmpty()
                        }.getOrDefault(emptyList())
                    val queueTracks = (listOf(seedTrack) + jamTracks).distinctBy { it.id }
                    withContext(Dispatchers.Main) {
                        playerConnection.playQueue(
                            SpotifyPlaylistQueue(
                                title = spotifyJamTitle,
                                initialTracks = queueTracks,
                                startIndex = 0,
                                preloadItem = preload,
                            ),
                        )
                    }
                }
            }

            id.startsWith("soundcloud:") -> {
                scope.launch(Dispatchers.IO) {
                    val term =
                        listOfNotNull(song.song.title, song.artists.firstOrNull()?.name)
                            .joinToString(" ")
                            .trim()
                    val related =
                        if (term.isBlank()) {
                            emptyList()
                        } else {
                            runCatching { SoundCloudAudioProvider.searchMetadata(term, limit = 16) }
                                .getOrDefault(emptyList())
                        }
                    val seedNumericId = id.substringAfter("soundcloud:tracks:").substringBefore("?")
                    val items =
                        buildList {
                            add(song.toMediaMetadata().toMediaItem())
                            related
                                .filter { it.trackId != seedNumericId }
                                .take(15)
                                .forEach { scTrack ->
                                    add(
                                        MediaMetadata(
                                            id = "soundcloud:tracks:${scTrack.trackId}",
                                            title = scTrack.title,
                                            artists = listOf(MediaMetadata.Artist(id = null, name = scTrack.artist)),
                                            duration = scTrack.durationMs?.takeIf { it > 0 }?.let { (it / 1000).toInt() } ?: -1,
                                            thumbnailUrl = scTrack.artworkUrl,
                                        ).toMediaItem(),
                                    )
                                }
                        }
                    withContext(Dispatchers.Main) {
                        playerConnection.playQueue(
                            ListQueue(
                                title = soundCloudMixTitle,
                                items = items,
                                startIndex = 0,
                            ),
                        )
                    }
                }
            }

            song.song.isLocal -> {
                val songs = pageSongs.ifEmpty { listOf(song) }
                val startIndex = songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
                playerConnection.playQueue(
                    ListQueue(
                        title = speedDialTitle,
                        items = songs.map { it.toMediaItem() },
                        startIndex = startIndex,
                    ),
                )
            }

            else -> {
                playerConnection.playQueue(YouTubeQueue.radio(song.toMediaMetadata()))
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 1.dp,
        modifier =
            modifier
                .padding(horizontal = 12.dp)
                .fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            BoxWithConstraints(
                modifier =
                    Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth(),
            ) {
                val tileSize = (maxWidth - spacing * (SpeedDialGridColumns - 1)) / SpeedDialGridColumns
                val gridHeight = (tileSize * visibleGridRows) + (spacing * (visibleGridRows - 1))

                HorizontalPager(
                    state = pagerState,
                    pageSize = PageSize.Fill,
                    pageSpacing = spacing,
                    key = { page ->
                        val firstKey = nonEmptyPages.getOrNull(page)?.firstOrNull()?.stableKey ?: "empty"
                        "speed_dial_page_${page}_$firstKey"
                    },
                    verticalAlignment = Alignment.Top,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(gridHeight),
                ) { page ->
                    val pageTiles = nonEmptyPages.getOrNull(page)
                    if (pageTiles == null) {
                        Box(modifier = Modifier.fillMaxSize())
                        return@HorizontalPager
                    }
                    val pageLocalSongs =
                        remember(pageTiles) {
                            pageTiles.mapNotNull { (it as? HomeSpeedDialItem.Local)?.item as? Song }
                        }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(spacing),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        pageTiles
                            .take(SpeedDialItemsPerPage)
                            .chunked(SpeedDialGridColumns)
                            .forEach { rowTiles ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(spacing),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    rowTiles.forEach { tile ->
                                        val ytItem = remember(tile) { tile.toSpeedDialYtItem() }
                                        val isActive =
                                            when (tile) {
                                                is HomeSpeedDialItem.Local ->
                                                    when (val local = tile.item) {
                                                        is Song -> local.id == mediaMetadata?.id
                                                        is Album -> local.id == mediaMetadata?.album?.id
                                                        is Artist -> false
                                                        is Playlist -> false
                                                    }

                                                is HomeSpeedDialItem.YouTube ->
                                                    when (val yt = tile.item) {
                                                        is SongItem -> yt.id == mediaMetadata?.id
                                                        is AlbumItem -> yt.id == mediaMetadata?.album?.id
                                                        else -> false
                                                    }

                                                is HomeSpeedDialItem.SpotifyPlaylistTile -> false

                                                is HomeSpeedDialItem.SpotifyTrackTile ->
                                                    mediaMetadata?.spotifyTrackId == tile.track.id ||
                                                        mediaMetadata?.id == "spotify:track:${tile.track.id}"
                                            }

                                        Box(
                                            modifier =
                                                Modifier
                                                    .size(tileSize)
                                                    .clip(MaterialTheme.shapes.large)
                                                    .focusable()
                                                    .combinedClickable(
                                                        onClick = {
                                                            when (tile) {
                                                                is HomeSpeedDialItem.Local -> {
                                                                    when (val local = tile.item) {
                                                                        is Song -> {
                                                                            if (isActive) {
                                                                                playerConnection.player.togglePlayPause()
                                                                            } else {
                                                                                playLocalSong(local, pageLocalSongs)
                                                                            }
                                                                        }

                                                                        is Album -> {
                                                                            navController.navigate("album/${local.id}")
                                                                        }

                                                                        is Artist -> {
                                                                            navController.navigate("artist/${local.id}")
                                                                        }

                                                                        is Playlist -> {
                                                                            navController.navigate("local_playlist/${local.id}")
                                                                        }
                                                                    }
                                                                }

                                                                is HomeSpeedDialItem.YouTube -> {
                                                                    when (val yt = tile.item) {
                                                                        is SongItem -> {
                                                                            if (isActive) {
                                                                                playerConnection.player.togglePlayPause()
                                                                            } else {
                                                                                playerConnection.playQueue(
                                                                                    YouTubeQueue(
                                                                                        yt.endpoint ?: WatchEndpoint(videoId = yt.id),
                                                                                        yt.toMediaMetadata(),
                                                                                    ),
                                                                                )
                                                                            }
                                                                        }

                                                                        is AlbumItem -> {
                                                                            navController.navigate("album/${yt.id}")
                                                                        }

                                                                        is ArtistItem -> {
                                                                            navController.navigate("artist/${yt.id}")
                                                                        }

                                                                        is PlaylistItem -> {
                                                                            navController.navigate("online_playlist/${yt.id}")
                                                                        }

                                                                        else -> Unit
                                                                    }
                                                                }

                                                                is HomeSpeedDialItem.SpotifyPlaylistTile -> {
                                                                    navController.navigate("spotify_playlist/${tile.playlist.id}")
                                                                }

                                                                is HomeSpeedDialItem.SpotifyTrackTile -> {
                                                                    if (isActive) {
                                                                        playerConnection.player.togglePlayPause()
                                                                    } else {
                                                                        scope.launch(Dispatchers.IO) {
                                                                            val preload = SpotifyPlaybackResolver.resolveToMetadata(tile.track)
                                                                            val jamTracks =
                                                                                runCatching {
                                                                                    Spotify.recommendations(
                                                                                        seedTrackIds = listOf(tile.track.id),
                                                                                        limit = 15,
                                                                                    ).getOrNull()?.tracks.orEmpty()
                                                                                }.getOrDefault(emptyList())
                                                                            val queueTracks = (listOf(tile.track) + jamTracks).distinctBy { it.id }
                                                                            withContext(Dispatchers.Main) {
                                                                                playerConnection.playQueue(
                                                                                    SpotifyPlaylistQueue(
                                                                                        title = speedDialTitle,
                                                                                        initialTracks = queueTracks,
                                                                                        startIndex = 0,
                                                                                        preloadItem = preload,
                                                                                    ),
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        },
                                                        onLongClick =
                                                            if (tile is HomeSpeedDialItem.SpotifyPlaylistTile) {
                                                                null
                                                            } else {
                                                                {
                                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                    menuState.show {
                                                                        when (tile) {
                                                                            is HomeSpeedDialItem.Local -> {
                                                                                when (val local = tile.item) {
                                                                                    is Song -> {
                                                                                        SongMenu(
                                                                                            originalSong = local,
                                                                                            navController = navController,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    is Album -> {
                                                                                        AlbumMenu(
                                                                                            originalAlbum = local,
                                                                                            navController = navController,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    is Artist -> {
                                                                                        ArtistMenu(
                                                                                            originalArtist = local,
                                                                                            coroutineScope = scope,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    is Playlist -> {
                                                                                        PlaylistMenu(
                                                                                            playlist = local,
                                                                                            coroutineScope = scope,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }
                                                                                }
                                                                            }

                                                                            is HomeSpeedDialItem.YouTube -> {
                                                                                when (val yt = tile.item) {
                                                                                    is SongItem -> {
                                                                                        YouTubeSongMenu(
                                                                                            song = yt,
                                                                                            navController = navController,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    is AlbumItem -> {
                                                                                        YouTubeAlbumMenu(
                                                                                            albumItem = yt,
                                                                                            navController = navController,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    is ArtistItem -> {
                                                                                        YouTubeArtistMenu(
                                                                                            artist = yt,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    is PlaylistItem -> {
                                                                                        YouTubePlaylistMenu(
                                                                                            playlist = yt,
                                                                                            coroutineScope = scope,
                                                                                            onDismiss = menuState::dismiss,
                                                                                        )
                                                                                    }

                                                                                    else -> Unit
                                                                                }
                                                                            }

                                                                            is HomeSpeedDialItem.SpotifyTrackTile -> {
                                                                                SpotifyTrackMenu(
                                                                                    track = tile.track,
                                                                                    onDismiss = menuState::dismiss,
                                                                                )
                                                                            }

                                                                            is HomeSpeedDialItem.SpotifyPlaylistTile -> Unit
                                                                        }
                                                                    }
                                                                }
                                                            },
                                                    ),
                                        ) {
                                            SpeedDialGridItem(
                                                item = ytItem,
                                                isPinned = tile.isPinned,
                                                isActive = isActive,
                                                isPlaying = isPlaying,
                                            )
                                        }
                                    }
                                    repeat(SpeedDialGridColumns - rowTiles.size) {
                                        Spacer(modifier = Modifier.size(tileSize))
                                    }
                                }
                            }
                    }
                }
            }

            if (nonEmptyPages.size > 1) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    repeat(nonEmptyPages.size) { index ->
                        val isSelected = index == selectedDotIndex
                        val dotColor by animateColorAsState(
                            targetValue =
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                            animationSpec = motionScheme.defaultEffectsSpec(),
                            label = "speedDialDotColor",
                        )
                        val dotWidth by animateDpAsState(
                            targetValue = if (isSelected) 22.dp else 8.dp,
                            animationSpec = motionScheme.defaultSpatialSpec(),
                            label = "speedDialDotWidth",
                        )
                        Surface(
                            color = dotColor,
                            shape = MaterialTheme.shapes.extraLarge,
                            modifier =
                                Modifier
                                    .width(dotWidth)
                                    .height(8.dp),
                        ) {}
                    }
                }
            }
        }
    }
}

private fun HomeSpeedDialItem.toSpeedDialYtItem(): YTItem =
    when (this) {
        is HomeSpeedDialItem.YouTube -> item

        is HomeSpeedDialItem.Local ->
            when (val localItem = item) {
                is Song ->
                    SongItem(
                        id = localItem.id,
                        title = localItem.title,
                        artists =
                            localItem.artists.map {
                                moe.rukamori.archivetune.innertube.models
                                    .Artist(name = it.name, id = it.id)
                            },
                        thumbnail = localItem.song.thumbnailUrl.orEmpty(),
                        explicit = localItem.song.explicit,
                    )

                is Album ->
                    AlbumItem(
                        browseId = localItem.id,
                        playlistId = localItem.album.playlistId.orEmpty(),
                        title = localItem.title,
                        artists =
                            localItem.artists.map {
                                moe.rukamori.archivetune.innertube.models
                                    .Artist(name = it.name, id = it.id)
                            },
                        year = localItem.album.year,
                        thumbnail = localItem.album.thumbnailUrl.orEmpty(),
                    )

                is Artist ->
                    ArtistItem(
                        id = localItem.id,
                        title = localItem.title,
                        thumbnail = localItem.artist.thumbnailUrl,
                        channelId = localItem.artist.channelId,
                        playEndpoint = null,
                        shuffleEndpoint = null,
                        radioEndpoint = null,
                    )

                is Playlist ->
                    PlaylistItem(
                        id = localItem.id,
                        title = localItem.title,
                        author = null,
                        songCountText = localItem.songCount.toString(),
                        thumbnail = localItem.thumbnails.firstOrNull(),
                        playEndpoint = null,
                        shuffleEndpoint = null,
                        radioEndpoint = null,
                        isEditable = localItem.playlist.isEditable,
                    )
            }

        is HomeSpeedDialItem.SpotifyPlaylistTile ->
            PlaylistItem(
                id = playlist.id,
                title = playlist.name,
                author = playlist.owner?.displayName?.let { moe.rukamori.archivetune.innertube.models.Artist(name = it, id = null) },
                songCountText = playlist.tracks?.total?.toString(),
                thumbnail = playlist.images.firstOrNull()?.url,
                playEndpoint = null,
                shuffleEndpoint = null,
                radioEndpoint = null,
                isEditable = false,
            )

        is HomeSpeedDialItem.SpotifyTrackTile ->
            SongItem(
                id = "spotify:track:${track.id}",
                title = track.name,
                artists = track.artists.map { moe.rukamori.archivetune.innertube.models.Artist(name = it.name, id = it.id) },
                thumbnail = track.album?.images?.firstOrNull()?.url.orEmpty(),
                explicit = track.explicit,
            )
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DailyDiscoverSection(
    items: List<LocalItem>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()
    val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
    val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp

    val distinctItems = remember(items) { items.distinctBy(LocalItem::stableHomeKey) }
    if (distinctItems.isEmpty()) return

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = startPadding, end = endPadding),
        modifier = modifier.fillMaxWidth(),
    ) {
        // Special "Discover Mix" card as the first item
        item(key = "daily_discover_mix_card") {
            DiscoverMixCard(
                songs = distinctItems.filterIsInstance<Song>(),
                mediaMetadata = mediaMetadata,
                isPlaying = isPlaying,
                playerConnection = playerConnection,
            )
        }

        items(
            items = distinctItems,
            key = { "discover_${it.stableHomeKey()}" },
            contentType = { "daily_discover_card" },
        ) { item ->
            DailyDiscoverCard(
                item = item,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrendingSongsSection(
    items: List<LocalItem>,
    remoteSongs: List<SongItem>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()
    val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
    val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp

    if (remoteSongs.isNotEmpty()) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = startPadding, end = endPadding),
            modifier = modifier.fillMaxWidth(),
        ) {
            items(
                items = remoteSongs,
                key = { "trending_remote_${it.id}" },
                contentType = { "trending_song_card" },
            ) { songItem ->
                TrendingRemoteSongCard(
                    songItem = songItem,
                    mediaMetadata = mediaMetadata,
                    isPlaying = isPlaying,
                    playerConnection = playerConnection,
                )
            }
        }
    } else {
        val distinctItems = remember(items) { items.filterIsInstance<Song>().distinctBy { it.id } }
        if (distinctItems.isEmpty()) return

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = startPadding, end = endPadding),
            modifier = modifier.fillMaxWidth(),
        ) {
            items(
                items = distinctItems,
                key = { "trending_local_${it.id}" },
                contentType = { "trending_song_card" },
            ) { song ->
                DailyDiscoverCard(
                    item = song,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpotifyDailyDiscoverSection(
    playlists: List<SpotifyPlaylist>,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()
    val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
    val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp

    if (playlists.isEmpty()) return

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = startPadding, end = endPadding),
        modifier = modifier.fillMaxWidth(),
    ) {
        items(
            items = playlists,
            key = { "spotify_playlist_${it.id}" },
            contentType = { "spotify_discover_card" },
        ) { playlist ->
            SpotifyPlaylistCard(
                playlist = playlist,
                navController = navController,
            )
        }
    }
}

@Composable
fun SpotifyPlaylistCard(
    playlist: SpotifyPlaylist,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    val cover = playlist.images.firstOrNull()?.url
    Column(
        modifier =
            modifier
                .width(140.dp)
                .clickable {
                    navController.navigate("spotify_playlist/${playlist.id}")
                },
    ) {
        Box(
            modifier =
                Modifier
                    .size(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = playlist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .background(Color(0xFF1DB954), CircleShape),
            ) {
                Icon(
                    painter = painterResource(R.drawable.spotify_icon),
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = playlist.description ?: playlist.owner?.displayName ?: "Spotify",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpotifyTrendingSection(
    tracks: List<SpotifyTrack>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    playerConnection: PlayerConnection,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()
    val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
    val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp

    if (tracks.isEmpty()) return

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(start = startPadding, end = endPadding),
        modifier = modifier.fillMaxWidth(),
    ) {
        itemsIndexed(
            items = tracks,
            key = { _, it -> "spotify_track_${it.id}" },
            contentType = { _, _ -> "spotify_track_card" },
        ) { index, track ->
            SpotifyTrackCard(
                track = track,
                allTracks = tracks,
                index = index,
                mediaMetadata = mediaMetadata,
                isPlaying = isPlaying,
                playerConnection = playerConnection,
                scope = scope,
            )
        }
    }
}

@Composable
fun SpotifyTrackCard(
    track: SpotifyTrack,
    allTracks: List<SpotifyTrack> = listOf(track),
    index: Int = 0,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    playerConnection: PlayerConnection,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val cover = track.album?.images?.firstOrNull()?.url
    val isCurrentTrack =
        mediaMetadata?.spotifyTrackId == track.id ||
            mediaMetadata?.id == "spotify:track:${track.id}" ||
            (mediaMetadata?.title.equals(track.name, ignoreCase = true) &&
                mediaMetadata?.artists?.any { it.name.equals(track.artists.firstOrNull()?.name, ignoreCase = true) } == true)
    val isCurrentPlaying = isCurrentTrack && isPlaying

    val onClick: () -> Unit = {
        if (isCurrentTrack) {
            playerConnection.player.togglePlayPause()
        } else {
            scope.launch {
                val metadata = SpotifyPlaybackResolver.resolveToMetadata(track)
                if (metadata != null) {
                    playerConnection.playQueue(
                        SpotifyPlaylistQueue(
                            title = "Trending",
                            initialTracks = allTracks,
                            startIndex = index,
                            preloadItem = metadata,
                        ),
                    )
                }
            }
        }
    }

    Column(
        modifier =
            modifier
                .width(140.dp)
                .clickable(onClick = onClick),
    ) {
        Box(
            modifier =
                Modifier
                    .size(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = track.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    painter = painterResource(if (isCurrentPlaying) R.drawable.pause else R.drawable.play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .background(Color(0xFF1DB954), CircleShape),
            ) {
                Icon(
                    painter = painterResource(R.drawable.spotify_icon),
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = track.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isCurrentTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = track.artists.joinToString { it.name },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
    }
}


@Composable
private fun DiscoverMixCard(
    songs: List<Song>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    playerConnection: PlayerConnection,
    modifier: Modifier = Modifier,
) {
    val firstArt = songs.firstOrNull()?.thumbnailUrl
    val isMixPlaying = isPlaying && songs.any { it.id == mediaMetadata?.id }

    Column(
        modifier =
            modifier
                .width(140.dp)
                .clickable {
                    if (songs.isNotEmpty()) {
                        val firstSong = songs.first()
                        playerConnection.playQueue(
                            if (firstSong.song.isLocal) {
                                ListQueue(title = "Discover Mix", items = songs.map { it.toMediaItem() })
                            } else {
                                YouTubeQueue.radio(firstSong.toMediaMetadata())
                            },
                        )
                    }
                },
    ) {
        Box(
            modifier =
                Modifier
                    .size(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF1E1B4B),
                                Color(0xFF2563EB),
                            ),
                        ),
                    ),
        ) {
            if (firstArt != null) {
                AsyncImage(
                    model = firstArt,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.6f),
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.3f to Color.Transparent,
                                1.0f to Color(0xFF0F172A).copy(alpha = 0.95f),
                            ),
                        )
                        .padding(10.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(
                    text = "Discover\nMix",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black,
                        lineHeight = 18.sp,
                    ),
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    painter = painterResource(if (isMixPlaying) R.drawable.pause else R.drawable.play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Discover Mix",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = songs.firstOrNull()?.artists?.joinToString { it.name } ?: "ArchiveTune",
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DailyDiscoverCard(
    item: LocalItem,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val isActive =
        when (item) {
            is Song -> item.id == mediaMetadata?.id
            is Album -> item.id == mediaMetadata?.album?.id
            is Artist, is Playlist -> false
        }
    val onClick =
        remember(item, mediaMetadata?.id, playerConnection, navController) {
            {
                when (item) {
                    is Song -> {
                        if (item.id == mediaMetadata?.id) {
                            playerConnection.player.togglePlayPause()
                        } else {
                            playerConnection.playQueue(
                                if (item.song.isLocal) {
                                    ListQueue(items = listOf(item.toMediaItem()))
                                } else {
                                    YouTubeQueue.radio(item.toMediaMetadata())
                                },
                            )
                        }
                    }

                    is Album -> navController.navigate("album/${item.id}")
                    is Artist -> navController.navigate("artist/${item.id}")
                    is Playlist -> navController.navigate("local_playlist/${item.id}")
                }
            }
        }
    val subtitle =
        when (item) {
            is Song -> item.artists.joinToString { it.name }
            is Album -> item.artists.joinToString { it.name }
            is Artist -> pluralStringResource(R.plurals.n_song, item.songCount, item.songCount)
            is Playlist -> pluralStringResource(R.plurals.n_song, item.songCount, item.songCount)
        }

    Column(
        modifier =
            modifier
                .width(140.dp)
                .clickable(onClick = onClick),
    ) {
        Box(
            modifier =
                Modifier
                    .size(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    painter = painterResource(if (isActive && isPlaying) R.drawable.pause else R.drawable.play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun TrendingRemoteSongCard(
    songItem: SongItem,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    playerConnection: PlayerConnection,
    modifier: Modifier = Modifier,
) {
    val isActive = songItem.id == mediaMetadata?.id
    val onClick = {
        if (isActive) {
            playerConnection.player.togglePlayPause()
        } else {
            playerConnection.playQueue(YouTubeQueue.radio(songItem.toMediaMetadata()))
        }
    }

    Column(
        modifier =
            modifier
                .width(140.dp)
                .clickable(onClick = onClick),
    ) {
        Box(
            modifier =
                Modifier
                    .size(140.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            AsyncImage(
                model = songItem.thumbnail,
                contentDescription = songItem.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(34.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    painter = painterResource(if (isActive && isPlaying) R.drawable.pause else R.drawable.play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = songItem.title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = songItem.artists.joinToString { it.name },
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KeepListeningSection(
    keepListening: List<LocalItem>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val distinctItems = remember(keepListening) { keepListening.distinctBy(LocalItem::stableHomeKey) }
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
        val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp
        val cardWidth = (maxWidth - startPadding - 40.dp).coerceIn(280.dp, 360.dp)

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = startPadding, end = endPadding),
        ) {
            items(
                items = distinctItems,
                key = LocalItem::stableHomeKey,
                contentType = LocalItem::homeContentType,
            ) { item ->
                KeepListeningResumeCard(
                    item = item,
                    mediaMetadata = mediaMetadata,
                    isPlaying = isPlaying,
                    navController = navController,
                    playerConnection = playerConnection,
                    menuState = menuState,
                    haptic = haptic,
                    scope = scope,
                    modifier = Modifier.width(cardWidth),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeepListeningResumeCard(
    item: LocalItem,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val isActive =
        when (item) {
            is Song -> item.id == mediaMetadata?.id
            is Album -> item.id == mediaMetadata?.album?.id
            is Artist, is Playlist -> false
        }
    val onClick =
        remember(item, mediaMetadata?.id, playerConnection, navController) {
            {
                when (item) {
                    is Song -> {
                        if (item.id == mediaMetadata?.id) {
                            playerConnection.player.togglePlayPause()
                        } else {
                            playerConnection.playQueue(
                                if (item.song.isLocal) {
                                    ListQueue(items = listOf(item.toMediaItem()))
                                } else {
                                    YouTubeQueue.radio(item.toMediaMetadata())
                                },
                            )
                        }
                    }

                    is Album -> navController.navigate("album/${item.id}")
                    is Artist -> navController.navigate("artist/${item.id}")
                    is Playlist -> navController.navigate("local_playlist/${item.id}")
                }
            }
        }
    val onLongClick =
        remember(item, navController, menuState, haptic, scope) {
            {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                menuState.show {
                    when (item) {
                        is Song -> {
                            SongMenu(
                                originalSong = item,
                                navController = navController,
                                onDismiss = menuState::dismiss,
                            )
                        }

                        is Album -> {
                            AlbumMenu(
                                originalAlbum = item,
                                navController = navController,
                                onDismiss = menuState::dismiss,
                            )
                        }

                        is Artist -> {
                            ArtistMenu(
                                originalArtist = item,
                                coroutineScope = scope,
                                onDismiss = menuState::dismiss,
                            )
                        }

                        is Playlist -> {
                            PlaylistMenu(
                                playlist = item,
                                coroutineScope = scope,
                                onDismiss = menuState::dismiss,
                            )
                        }
                    }
                }
            }
        }
    val subtitle =
        when (item) {
            is Song ->
                joinByBullet(
                    item.artists.joinToString { it.name },
                    makeTimeString(item.song.duration.toLong() * 1000L),
                )

            is Album ->
                joinByBullet(
                    item.artists.joinToString { it.name },
                    pluralStringResource(R.plurals.n_song, item.album.songCount, item.album.songCount),
                )

            is Artist -> pluralStringResource(R.plurals.n_song, item.songCount, item.songCount)
            is Playlist -> pluralStringResource(R.plurals.n_song, item.songCount, item.songCount)
        }
    val thumbnailShape = if (item is Artist) CircleShape else MaterialTheme.shapes.large
    val placeholderIcon =
        when (item) {
            is Song -> R.drawable.music_note
            is Album -> R.drawable.album
            is Artist -> R.drawable.artist
            is Playlist -> R.drawable.queue_music
        }

    Surface(
        color =
            if (isActive) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        contentColor =
            if (isActive) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
            modifier
                .heightIn(min = 120.dp)
                .focusable()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            ItemThumbnail(
                thumbnailUrl = item.homeThumbnailUrl(),
                isActive = isActive,
                isPlaying = isPlaying,
                shape = thumbnailShape,
                placeholderIconRes = placeholderIcon,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(96.dp),
            )
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (isActive) {
                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item is Song) {
                FilledIconButton(
                    onClick = onClick,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter =
                            painterResource(
                                if (isActive && isPlaying) R.drawable.pause else R.drawable.play,
                            ),
                        contentDescription =
                            stringResource(if (isActive && isPlaying) R.string.widget_pause else R.string.play),
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_forward),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

internal fun LocalItem.stableHomeKey(): String =
    when (this) {
        is Song -> "song_$id"
        is Album -> "album_$id"
        is Artist -> "artist_$id"
        is Playlist -> "playlist_$id"
    }

private fun LocalItem.homeContentType(): String =
    when (this) {
        is Song -> "keep_listening_song"
        is Album -> "keep_listening_album"
        is Artist -> "keep_listening_artist"
        is Playlist -> "keep_listening_playlist"
    }

private fun LocalItem.homeThumbnailUrl(): String? =
    when (this) {
        is Playlist -> thumbnails.firstOrNull()
        else -> thumbnailUrl
    }

private fun YTItem.stableHomeKey(): String =
    when (this) {
        is SongItem -> "song_$id"
        is AlbumItem -> "album_$id"
        is ArtistItem -> "artist_$id"
        is PlaylistItem -> "playlist_$id"
        is PodcastItem -> "podcast_$id"
        is EpisodeItem -> "episode_$id"
    }

/**
 * Forgotten Favorites section - horizontal grid of songs
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ForgottenFavoritesSection(
    forgottenFavorites: List<Song>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    horizontalLazyGridItemWidth: Dp,
    lazyGridState: LazyGridState,
    snapLayoutInfoProvider: SnapLayoutInfoProvider,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    modifier: Modifier = Modifier,
) {
    val rows = min(4, forgottenFavorites.size)
    val distinctForgottenFavorites = remember(forgottenFavorites) { forgottenFavorites.distinctBy { it.id } }

    LazyHorizontalGrid(
        state = lazyGridState,
        rows = GridCells.Fixed(rows),
        flingBehavior = rememberSnapFlingBehavior(snapLayoutInfoProvider),
        contentPadding =
            WindowInsets.systemBars
                .only(WindowInsetsSides.Horizontal)
                .asPaddingValues(),
        modifier =
            modifier
                .fillMaxWidth()
                .height(ListItemHeight * rows),
    ) {
        items(
            items = distinctForgottenFavorites,
            key = { it.id },
            contentType = { "forgotten_favorite_song" },
        ) { song ->
            SongListItem(
                song = song,
                showInLibraryIcon = true,
                isActive = song.id == mediaMetadata?.id,
                isPlaying = isPlaying,
                isSwipeable = false,
                trailingContent = {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuState.show {
                                SongMenu(
                                    originalSong = song,
                                    navController = navController,
                                    onDismiss = menuState::dismiss,
                                )
                            }
                        },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.more_vert),
                            contentDescription = null,
                        )
                    }
                },
                modifier =
                    Modifier
                        .width(horizontalLazyGridItemWidth)
                        .focusable()
                        .combinedClickable(
                            onClick = {
                                if (song.id == mediaMetadata?.id) {
                                    playerConnection.player.togglePlayPause()
                                } else {
                                    playerConnection.playQueue(
                                        if (song.song.isLocal) {
                                            ListQueue(items = listOf(song.toMediaItem()))
                                        } else {
                                            YouTubeQueue.radio(song.toMediaMetadata())
                                        },
                                    )
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuState.show {
                                    SongMenu(
                                        originalSong = song,
                                        navController = navController,
                                        onDismiss = menuState::dismiss,
                                    )
                                }
                            },
                        ),
            )
        }
    }
}

/**
 * Account Playlists section - horizontal row of YouTube playlists
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccountPlaylistsSection(
    accountPlaylists: List<PlaylistItem>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val distinctPlaylists = remember(accountPlaylists) { accountPlaylists.distinctBy { it.id } }

    LazyRow(
        contentPadding =
            WindowInsets.systemBars
                .only(WindowInsetsSides.Horizontal)
                .asPaddingValues(),
        modifier = modifier,
    ) {
        items(
            items = distinctPlaylists,
            key = { it.id },
            contentType = { "account_playlist" },
        ) { item ->
            YouTubeGridItemWrapper(
                item = item,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SimilarRecommendationsSection(
    recommendations: List<SimilarRecommendation>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val distinctRecommendations =
        remember(recommendations) {
            recommendations.distinctBy { it.title.stableHomeKey() }
        }
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
        val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp
        val deckWidth = (maxWidth - startPadding - 24.dp).coerceIn(312.dp, 480.dp)

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = startPadding, end = endPadding),
        ) {
            items(
                items = distinctRecommendations,
                key = { recommendation -> recommendation.title.stableHomeKey() },
                contentType = { "similar_discovery_deck" },
            ) { recommendation ->
                SimilarDiscoveryDeck(
                    recommendation = recommendation,
                    mediaMetadata = mediaMetadata,
                    isPlaying = isPlaying,
                    navController = navController,
                    playerConnection = playerConnection,
                    menuState = menuState,
                    haptic = haptic,
                    scope = scope,
                    modifier = Modifier.width(deckWidth),
                )
            }
        }
    }
}

@Composable
private fun SimilarDiscoveryDeck(
    recommendation: SimilarRecommendation,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val source = recommendation.title
    val itemRows =
        remember(recommendation.items) {
            recommendation.items
                .distinctBy(YTItem::stableHomeKey)
                .take(4)
                .chunked(2)
        }
    val onHeaderClick: (() -> Unit)? =
        remember(source, navController) {
            when (source) {
                is Song -> source.album?.id?.let { albumId -> ({ navController.navigate("album/$albumId") }) }
                is Album -> ({ navController.navigate("album/${source.id}") })
                is Artist -> ({ navController.navigate("artist/${source.id}") })
                is Playlist -> ({ navController.navigate("local_playlist/${source.id}") })
            }
        }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            HomeSectionHeader(
                label = stringResource(R.string.similar_to),
                title = source.title,
                thumbnail =
                    source.homeThumbnailUrl()?.let { thumbnailUrl ->
                        {
                            ItemThumbnail(
                                thumbnailUrl = thumbnailUrl,
                                isActive = false,
                                isPlaying = false,
                                shape = if (source is Artist) CircleShape else MaterialTheme.shapes.medium,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp),
                            )
                        }
                    },
                onClick = onHeaderClick,
            )
            itemRows.forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowItems.forEach { item ->
                        YouTubeGridItemWrapper(
                            item = item,
                            mediaMetadata = mediaMetadata,
                            isPlaying = isPlaying,
                            navController = navController,
                            playerConnection = playerConnection,
                            menuState = menuState,
                            haptic = haptic,
                            scope = scope,
                            fillMaxWidth = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * HomePage Section - a single section from YouTube home page
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomePageSectionContent(
    section: HomePage.Section,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    onOpenRemoteItem: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (section.featuredCards.isNotEmpty()) {
        FeaturedPlaylistCardsSection(
            section = section,
            mediaMetadata = mediaMetadata,
            isPlaying = isPlaying,
            navController = navController,
            playerConnection = playerConnection,
            menuState = menuState,
            scope = scope,
            modifier = modifier,
        )
        return
    }

    LazyRow(
        contentPadding =
            WindowInsets.systemBars
                .only(WindowInsetsSides.Horizontal)
                .asPaddingValues(),
        modifier = modifier,
    ) {
        items(
            items = section.items,
            key = { it.id },
            contentType = { item -> item::class },
        ) { item ->
            YouTubeGridItemWrapper(
                item = item,
                mediaMetadata = mediaMetadata,
                isPlaying = isPlaying,
                navController = navController,
                playerConnection = playerConnection,
                menuState = menuState,
                haptic = haptic,
                scope = scope,
                onOpenRemoteItem = onOpenRemoteItem,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedPlaylistCardsSection(
    section: HomePage.Section,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val songsById = remember(section.items) { section.items.filterIsInstance<SongItem>().associateBy(SongItem::id) }
    val horizontalInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val startPadding = horizontalInsets.calculateStartPadding(layoutDirection) + 16.dp
    val endPadding = horizontalInsets.calculateEndPadding(layoutDirection) + 16.dp

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - 40.dp).coerceAtLeast(264.dp).coerceAtMost(520.dp)
        LazyRow(
            contentPadding = PaddingValues(start = startPadding, end = endPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                items = section.featuredCards,
                key = HomePage.Section.FeaturedCard::id,
                contentType = { "featured_playlist_card" },
            ) { card ->
                val songs = remember(card.itemIds, songsById) { card.itemIds.mapNotNull(songsById::get).take(3) }
                FeaturedPlaylistCard(
                    card = card,
                    songs = songs,
                    mediaMetadata = mediaMetadata,
                    isPlaying = isPlaying,
                    navController = navController,
                    playerConnection = playerConnection,
                    menuState = menuState,
                    scope = scope,
                    modifier = Modifier.width(cardWidth),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedPlaylistCard(
    card: HomePage.Section.FeaturedCard,
    songs: List<SongItem>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val playlist = remember(card) { card.toPlaylistItem() }
    val openPlaylist =
        remember(playlist.id, navController) {
            { navController.navigate("online_playlist/${playlist.id}") }
        }
    val sequentialEndpoint = remember(card.playEndpoint, card.id) { card.playEndpoint ?: WatchEndpoint(playlistId = card.id) }
    val playPlaylist =
        remember(sequentialEndpoint, playerConnection) {
            { playerConnection.playQueue(YouTubeQueue.playlist(sequentialEndpoint)) }
        }
    val secondaryEndpoint = card.radioEndpoint ?: card.shuffleEndpoint
    val playSecondary =
        remember(secondaryEndpoint, playerConnection) {
            secondaryEndpoint?.let { endpoint -> { playerConnection.playQueue(YouTubeQueue.playlist(endpoint)) } }
        }
    val showPlaylistMenu =
        remember(playlist, menuState, scope) {
            {
                menuState.show {
                    YouTubePlaylistMenu(
                        playlist = playlist,
                        coroutineScope = scope,
                        onDismiss = menuState::dismiss,
                    )
                }
            }
        }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f)),
        modifier = modifier,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp)
                        .then(
                            Modifier.combinedClickable(
                                onClick = openPlaylist,
                                onLongClick = showPlaylistMenu,
                            ),
                        ),
            ) {
                card.thumbnail?.let { thumbnail ->
                    AsyncImage(
                        model =
                            thumbnail.resize(
                                width = FeaturedPlaylistArtworkSizePx,
                                height = FeaturedPlaylistArtworkSizePx,
                                ytimgResizePolicy = YtimgResizePolicy.PreserveOriginal,
                            ),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier
                                .size(96.dp)
                                .clip(MaterialTheme.shapes.medium),
                    )
                } ?: run {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .size(96.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.queue_music),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    card.subtitle?.let { subtitle ->
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            songs.forEachIndexed { index, song ->
                val songEndpoint =
                    remember(song.endpoint, song.id, card.id, index) {
                        song.endpoint?.let { endpoint ->
                            endpoint.copy(
                                playlistId = endpoint.playlistId ?: card.id,
                                index = endpoint.index ?: index,
                            )
                        } ?: WatchEndpoint(
                            videoId = song.id,
                            playlistId = card.id,
                            index = index,
                        )
                    }
                val playSong =
                    remember(song.id, songEndpoint, mediaMetadata?.id, playerConnection) {
                        {
                            if (song.id == mediaMetadata?.id) {
                                playerConnection.player.togglePlayPause()
                            } else {
                                playerConnection.playQueue(YouTubeQueue.playlist(songEndpoint))
                            }
                        }
                    }
                YouTubeListItem(
                    item = song,
                    isActive = song.id == mediaMetadata?.id,
                    isPlaying = isPlaying,
                    isSwipeable = false,
                    showActiveContainer = false,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = playSong,
                                onLongClick = {
                                    menuState.show {
                                        YouTubeSongMenu(
                                            song = song,
                                            navController = navController,
                                            onDismiss = menuState::dismiss,
                                        )
                                    }
                                },
                            ),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                FilledIconButton(
                    onClick = playPlaylist,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.play),
                        contentDescription = stringResource(R.string.play),
                    )
                }
                if (playSecondary != null) {
                    FilledTonalIconButton(
                        onClick = playSecondary,
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(
                            painter = painterResource(if (card.radioEndpoint != null) R.drawable.radio else R.drawable.shuffle),
                            contentDescription =
                                stringResource(
                                    if (card.radioEndpoint != null) {
                                        R.string.start_radio
                                    } else {
                                        R.string.shuffle
                                    },
                                ),
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = showPlaylistMenu,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.more_horiz),
                        contentDescription = stringResource(R.string.more_options),
                    )
                }
            }
        }
    }
}

private fun HomePage.Section.FeaturedCard.toPlaylistItem(): PlaylistItem {
    return PlaylistItem(
        id = id,
        title = title,
        author = subtitle?.let { moe.rukamori.archivetune.innertube.models.Artist(name = it, id = null) },
        songCountText = null,
        thumbnail = thumbnail,
        playEndpoint = playEndpoint,
        shuffleEndpoint = shuffleEndpoint,
        radioEndpoint = radioEndpoint,
    )
}

// ============== Helper Composables ==============

/**
 * Wrapper for YouTube grid items with click handling
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YouTubeGridItemWrapper(
    item: YTItem,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    onOpenRemoteItem: ((String) -> Unit)? = null,
    fillMaxWidth: Boolean = false,
    modifier: Modifier = Modifier,
) {
    YouTubeGridItem(
        item = item,
        isActive = item.id in listOf(mediaMetadata?.album?.id, mediaMetadata?.id),
        isPlaying = isPlaying,
        coroutineScope = scope,
        fillMaxWidth = fillMaxWidth,
        modifier =
            modifier
                .focusable()
                .combinedClickable(
                    onClick = {
                        when (item) {
                            is SongItem -> {
                                playerConnection.playQueue(
                                    YouTubeQueue(
                                        item.endpoint ?: WatchEndpoint(videoId = item.id),
                                        item.toMediaMetadata(),
                                    ),
                                )
                            }

                            is AlbumItem -> {
                                navController.navigate("album/${item.id}")
                            }

                            is ArtistItem -> {
                                navController.navigate("artist/${item.id}")
                            }

                            is PlaylistItem -> {
                                navController.navigate("online_playlist/${item.id}")
                            }

                            is PodcastItem, is EpisodeItem -> onOpenRemoteItem?.invoke(item.id)
                        }
                    },
                    onLongClick =
                        if (item is PodcastItem || item is EpisodeItem) {
                            null
                        } else {
                            {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuState.show {
                                    when (item) {
                                        is SongItem -> {
                                            YouTubeSongMenu(
                                                song = item,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }

                                        is AlbumItem -> {
                                            YouTubeAlbumMenu(
                                                albumItem = item,
                                                navController = navController,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }

                                        is ArtistItem -> {
                                            YouTubeArtistMenu(
                                                artist = item,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }

                                        is PlaylistItem -> {
                                            YouTubePlaylistMenu(
                                                playlist = item,
                                                coroutineScope = scope,
                                                onDismiss = menuState::dismiss,
                                            )
                                        }

                                        is PodcastItem, is EpisodeItem -> Unit
                                    }
                                }
                            }
                        },
                ),
    )
}

/**
 * Account playlist navigation title with image
 */
@Composable
fun AccountPlaylistsTitle(
    accountName: String,
    accountImageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HomeSectionHeader(
        label = stringResource(R.string.your_youtube_playlists),
        title = accountName.ifBlank { stringResource(R.string.account) },
        thumbnail = {
            if (accountImageUrl != null) {
                val context = LocalContext.current
                val avatarSizePx =
                    with(LocalDensity.current) {
                        ListThumbnailSize.roundToPx().coerceAtLeast(1)
                    }
                val imageRequest =
                    remember(accountImageUrl, avatarSizePx) {
                        ImageRequest
                            .Builder(context)
                            .data(accountImageUrl)
                            .size(Size(avatarSizePx, avatarSizePx))
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .diskCacheKey(accountImageUrl)
                            .crossfade(true)
                            .build()
                    }
                AsyncImage(
                    model = imageRequest,
                    placeholder = painterResource(id = R.drawable.person),
                    error = painterResource(id = R.drawable.person),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .size(ListThumbnailSize)
                            .clip(CircleShape),
                )
            } else {
                Icon(
                    painter = painterResource(id = R.drawable.person),
                    contentDescription = null,
                    modifier = Modifier.size(ListThumbnailSize),
                )
            }
        },
        onClick = onClick,
        modifier = modifier,
    )
}

/**
 * HomePage section navigation title
 */
@Composable
fun HomePageSectionTitle(
    section: HomePage.Section,
    navController: NavController,
    modifier: Modifier = Modifier,
    onPlayAll: (() -> Unit)? = null,
) {
    HomeSectionHeader(
        title = section.title,
        label = section.label,
        thumbnail =
            section.thumbnail?.let { thumbnailUrl ->
                {
                    val shape =
                        if (section.endpoint?.isArtistEndpoint == true) {
                            CircleShape
                        } else {
                            RoundedCornerShape(ThumbnailCornerRadius)
                        }
                    AsyncImage(
                        model = thumbnailUrl,
                        contentDescription = null,
                        modifier =
                            Modifier
                                .size(ListThumbnailSize)
                                .clip(shape),
                    )
                }
            },
        onClick =
            section.endpoint?.browseId?.let { browseId ->
                {
                    if (browseId == "FEmusic_moods_and_genres") {
                        navController.navigate(Screens.MoodAndGenres.route)
                    } else {
                        navController.navigate("browse/$browseId")
                    }
                }
            },
        actionContent =
            onPlayAll?.let { playAll ->
                {
                    OutlinedButton(
                        onClick = playAll,
                        modifier = Modifier.heightIn(min = 40.dp).widthIn(min = 88.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.play_all),
                            maxLines = 1,
                        )
                    }
                }
            },
        modifier = modifier,
    )
}

private const val FeaturedPlaylistArtworkSizePx = 320

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeMixPagesSection(
    pages: List<HomeMixPage>,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val systemBarPadding =
        WindowInsets.systemBars
            .only(WindowInsetsSides.Horizontal)
            .asPaddingValues()
    val startPadding = systemBarPadding.calculateStartPadding(layoutDirection) + 16.dp
    val endPadding = systemBarPadding.calculateEndPadding(layoutDirection) + 16.dp

    if (pages.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { pages.size })
    LaunchedEffect(pages.size) {
        if (pagerState.currentPage > pages.lastIndex) {
            pagerState.scrollToPage(pages.lastIndex.coerceAtLeast(0))
        }
    }

    val selectedDotIndex by
        remember(pagerState, pages) {
            derivedStateOf {
                (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                    .roundToInt()
                    .coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            }
        }
    val motionScheme = MaterialTheme.motionScheme

    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(start = startPadding, end = endPadding),
            pageSpacing = 12.dp,
            key = { pageIndex -> pages.getOrNull(pageIndex)?.id ?: "mix_page_$pageIndex" },
            modifier = Modifier.fillMaxWidth(),
        ) { pageIndex ->
            val page = pages[pageIndex]
            HomeMixPageCard(
                page = page,
                mediaMetadata = mediaMetadata,
                isPlaying = isPlaying,
                navController = navController,
                playerConnection = playerConnection,
                menuState = menuState,
                haptic = haptic,
                scope = scope,
            )
        }

        if (pages.size > 1) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                repeat(pages.size) { index ->
                    val isSelected = index == selectedDotIndex
                    val dotColor by animateColorAsState(
                        targetValue =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                        animationSpec = motionScheme.defaultEffectsSpec(),
                        label = "mixPageDotColor",
                    )
                    val dotWidth by animateDpAsState(
                        targetValue = if (isSelected) 22.dp else 8.dp,
                        animationSpec = motionScheme.defaultSpatialSpec(),
                        label = "mixPageDotWidth",
                    )
                    Surface(
                        color = dotColor,
                        shape = MaterialTheme.shapes.extraLarge,
                        modifier =
                            Modifier
                                .width(dotWidth)
                                .height(8.dp),
                    ) {}
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeMixPageCard(
    page: HomeMixPage,
    mediaMetadata: MediaMetadata?,
    isPlaying: Boolean,
    navController: NavController,
    playerConnection: PlayerConnection,
    menuState: MenuState,
    haptic: HapticFeedback,
    scope: CoroutineScope,
) {
    val tracks = page.tracks
    val (showMixSongTitles) = rememberPreference(ShowMixSongTitlesKey, defaultValue = false)
    val jamTitle = stringResource(R.string.home_mix_spotify_label)
    val soundCloudTitle = stringResource(R.string.home_mix_soundcloud_label)
    val pageLabel = stringResource(R.string.home_mix_history_window, page.windowSize)
    val anyActive = tracks.any { it.song.id == mediaMetadata?.id }

    val seedMix: (Song) -> Unit = { seed ->
        if (seed.song.id == mediaMetadata?.id) {
            playerConnection.player.togglePlayPause()
        } else {
            val id = seed.song.id
            when {
                id.startsWith("spotify:track:") || id.startsWith("spotify://") -> {
                    scope.launch(Dispatchers.IO) {
                        val seedTrack = seed.toSpotifyTrack()
                        val preload = SpotifyPlaybackResolver.resolveToMetadata(seedTrack)
                        val jamTracks =
                            runCatching {
                                Spotify.recommendations(
                                    seedTrackIds = listOf(seedTrack.id),
                                    limit = 15,
                                ).getOrNull()?.tracks.orEmpty()
                            }.getOrDefault(emptyList())
                        val queueTracks = (listOf(seedTrack) + jamTracks).distinctBy { it.id }
                        if (queueTracks.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                playerConnection.playQueue(
                                    SpotifyPlaylistQueue(
                                        title = jamTitle,
                                        initialTracks = queueTracks,
                                        startIndex = 0,
                                        preloadItem = preload,
                                    ),
                                )
                            }
                        }
                    }
                }

                id.startsWith("soundcloud:") -> {
                    scope.launch(Dispatchers.IO) {
                        val term =
                            listOfNotNull(seed.song.title, seed.artists.firstOrNull()?.name)
                                .joinToString(" ")
                                .trim()
                        val related =
                            if (term.isBlank()) {
                                emptyList()
                            } else {
                                runCatching { SoundCloudAudioProvider.searchMetadata(term, limit = 16) }
                                    .getOrDefault(emptyList())
                            }
                        val seedNumericId = id.substringAfter("soundcloud:tracks:").substringBefore("?")
                        val items =
                            buildList {
                                add(seed.toMediaMetadata().toMediaItem())
                                related
                                    .filter { it.trackId != seedNumericId }
                                    .take(15)
                                    .forEach { scTrack ->
                                        add(
                                            MediaMetadata(
                                                id = "soundcloud:tracks:${scTrack.trackId}",
                                                title = scTrack.title,
                                                artists = listOf(MediaMetadata.Artist(id = null, name = scTrack.artist)),
                                                duration = scTrack.durationMs?.takeIf { it > 0 }?.let { (it / 1000).toInt() } ?: -1,
                                                thumbnailUrl = scTrack.artworkUrl,
                                            ).toMediaItem(),
                                        )
                                    }
                            }
                        if (items.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                playerConnection.playQueue(
                                    ListQueue(
                                        title = soundCloudTitle,
                                        items = items,
                                        startIndex = 0,
                                    ),
                                )
                            }
                        }
                    }
                }

                seed.song.isLocal -> {
                    val startIndex = tracks.indexOfFirst { it.song.id == seed.song.id }.coerceAtLeast(0)
                    playerConnection.playQueue(
                        ListQueue(
                            title = pageLabel,
                            items = tracks.map { it.toMediaItem() },
                            startIndex = startIndex,
                        ),
                    )
                }

                else -> {
                    playerConnection.playQueue(YouTubeQueue.radio(seed.toMediaMetadata()))
                }
            }
        }
    }

    val artistPreview =
        remember(tracks) {
            tracks
                .mapNotNull { it.artists.firstOrNull()?.name?.takeIf(String::isNotBlank) }
                .distinct()
                .take(3)
                .joinToString(", ")
        }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                tracks.take(9).chunked(3).forEach { rowTracks ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        rowTracks.forEach { track ->
                            val isActive = track.song.id == mediaMetadata?.id
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(6.dp))
                                        .then(
                                            if (isActive) {
                                                Modifier.border(
                                                    width = 2.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = RoundedCornerShape(6.dp),
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .combinedClickable(
                                            onClick = { seedMix(track) },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                menuState.show {
                                                    SongMenu(
                                                        originalSong = track,
                                                        navController = navController,
                                                        onDismiss = menuState::dismiss,
                                                    )
                                                }
                                            },
                                        ),
                            ) {
                                AsyncImage(
                                    model = track.song.thumbnailUrl,
                                    contentDescription = track.song.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (showMixSongTitles) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .align(Alignment.BottomCenter)
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            Color.Transparent,
                                                            Color.Black.copy(alpha = 0.85f),
                                                        ),
                                                    ),
                                                )
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = track.song.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
                                        )
                                    }
                                }
                                if (isActive) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier =
                                            Modifier
                                                .align(Alignment.Center)
                                                .size(28.dp)
                                                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                                    ) {
                                        Icon(
                                            painter = painterResource(if (isPlaying) R.drawable.pause else R.drawable.play),
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                        repeat(3 - rowTracks.size) {
                            Box(modifier = Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = pageLabel,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (anyActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        if (artistPreview.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = artistPreview,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

private fun Song.toSpotifyTrack(): SpotifyTrack =
    SpotifyTrack(
        id = song.id
            .removePrefix("spotify:track:")
            .removePrefix("spotify://track/")
            .removePrefix("spotify://")
            .substringBefore("?"),
        name = song.title,
        artists = artists.map { SpotifySimpleArtist(id = it.id, name = it.name) },
        album =
            SpotifySimpleAlbum(
                id = song.albumId.orEmpty(),
                name = song.albumName.orEmpty(),
                images = song.thumbnailUrl?.let { url -> listOf(SpotifyImage(url = url)) }.orEmpty(),
            ),
        durationMs = song.duration.coerceAtLeast(0) * 1000,
        explicit = song.explicit,
    )
