/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.player

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.lerp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.remember
import androidx.annotation.DrawableRes
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import moe.rukamori.archivetune.ui.player.PlayerFadeConfig
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.EnableHapticFeedbackKey
import moe.rukamori.archivetune.constants.MINI_PLAYER_BAR_HEIGHT_DP
import moe.rukamori.archivetune.constants.ShowConnectInPlayerKey
import moe.rukamori.archivetune.ui.components.ConnectMirrorState
import moe.rukamori.archivetune.ui.components.rememberConnectMirrorState
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.constants.MiniPlayerHeight
import moe.rukamori.archivetune.constants.MiniPlayerStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.constants.NavigationBarHorizontalPadding
import moe.rukamori.archivetune.extensions.togglePlayPause
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.ui.components.ConnectStatusIconButton
import moe.rukamori.archivetune.ui.components.LocalOpenConnectSheet
import moe.rukamori.archivetune.ui.motion.ArchiveTuneHapticKind
import moe.rukamori.archivetune.ui.motion.LocalMotionConfig
import moe.rukamori.archivetune.ui.motion.rememberArchiveTuneHapticTrigger
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import moe.rukamori.archivetune.ui.utils.getNextFallbackUrl
import moe.rukamori.archivetune.utils.rememberLowDataModeActive
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.utils.rememberEnumPreference
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private val MiniPlayerTransportButtonSpacing = 4.dp

@Immutable
data class MiniPlayerContentColors(
    val title: Color,
    val secondary: Color,
    val progress: Color,
    val progressTrack: Color,
    val artworkContainer: Color,
    val artworkBorder: Color,
    val primaryButtonContainer: Color,
    val primaryButtonIcon: Color,
    val secondaryButtonContainer: Color,
    val buttonIcon: Color,
    val disabledButtonIcon: Color,
)

@Composable
fun SwipeableMiniPlayerBox(
    modifier: Modifier = Modifier,
    contentMaxWidth: Dp? = null,
    swipeSensitivity: Float,
    swipeThumbnail: Boolean,
    playerConnection: PlayerConnection,
    layoutDirection: LayoutDirection,
    coroutineScope: CoroutineScope,
    pureBlack: Boolean = false,
    useLegacyBackground: Boolean = false,
    miniPlayerStyle: MiniPlayerStyle = MiniPlayerStyle.STANDARD,
    compactFraction: Float = 0f,
    content: @Composable (Float) -> Unit,
) {
    val offsetXAnimatable = remember { Animatable(0f) }
    var dragStartTime by remember { mutableLongStateOf(0L) }
    var totalDragDistance by remember { mutableFloatStateOf(0f) }

    val (enableHapticFeedback) = rememberPreference(EnableHapticFeedbackKey, true)
    val triggerHaptic = rememberArchiveTuneHapticTrigger()

    val animationSpec =
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        )

    fun calculateAutoSwipeThreshold(swipeSensitivity: Float): Int =
        (600 / (1f + kotlin.math.exp(-(-11.44748 * swipeSensitivity + 9.04945)))).roundToInt()
    val autoSwipeThreshold = calculateAutoSwipeThreshold(swipeSensitivity)
    val boxHeight = if (miniPlayerStyle == MiniPlayerStyle.BAR) MINI_PLAYER_BAR_HEIGHT_DP.dp else MiniPlayerHeight
    val containerMaxWidth =
        if (useLegacyBackground || miniPlayerStyle == MiniPlayerStyle.BAR) {
            null
        } else {
            contentMaxWidth?.let {
                it + NavigationBarHorizontalPadding + NavigationBarHorizontalPadding
            }
        }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(boxHeight)
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .let { baseModifier ->
                        if (containerMaxWidth == null) {
                            baseModifier.fillMaxWidth()
                        } else {
                            baseModifier
                                .widthIn(max = containerMaxWidth)
                                .fillMaxWidth()
                        }
                    }.height(boxHeight)
                    .let { baseModifier ->
                        if (useLegacyBackground) {
                            baseModifier.background(
                                if (pureBlack) {
                                    Color.Black
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            )
                        } else if (miniPlayerStyle == MiniPlayerStyle.BAR) {
                            baseModifier
                        } else {
                            val safeCompactFraction = compactFraction.coerceIn(0f, 1f)
                            baseModifier.padding(
                                horizontal =
                                    lerp(NavigationBarHorizontalPadding, 0.dp, safeCompactFraction)
                                        .coerceAtLeast(0.dp),
                            )
                        }
                    }.let { baseModifier ->
                        if (swipeThumbnail) {
                            baseModifier.pointerInput(
                                swipeSensitivity,
                                layoutDirection,
                                enableHapticFeedback,
                                playerConnection,
                            ) {
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        dragStartTime = System.currentTimeMillis()
                                        totalDragDistance = 0f
                                    },
                                    onDragCancel = {
                                        coroutineScope.launch {
                                            offsetXAnimatable.animateTo(
                                                targetValue = 0f,
                                                animationSpec = animationSpec,
                                            )
                                        }
                                    },
                                    onHorizontalDrag = { _, dragAmount ->
                                        val adjustedDragAmount =
                                            if (layoutDirection == LayoutDirection.Rtl) -dragAmount else dragAmount
                                        val canSkipPrevious = playerConnection.player.previousMediaItemIndex != -1
                                        val canSkipNext = playerConnection.player.nextMediaItemIndex != -1
                                        val allowLeft = adjustedDragAmount < 0 && canSkipNext
                                        val allowRight = adjustedDragAmount > 0 && canSkipPrevious
                                        if (allowLeft || allowRight) {
                                            totalDragDistance += kotlin.math.abs(adjustedDragAmount)
                                            coroutineScope.launch {
                                                offsetXAnimatable.snapTo(offsetXAnimatable.value + adjustedDragAmount)
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        val dragDuration = System.currentTimeMillis() - dragStartTime
                                        val velocity = if (dragDuration > 0) totalDragDistance / dragDuration else 0f
                                        val currentOffset = offsetXAnimatable.value

                                        val minDistanceThreshold = 50f
                                        val velocityThreshold = (swipeSensitivity * -8.25f) + 8.5f

                                        val shouldChangeSong =
                                            (
                                                kotlin.math.abs(currentOffset) > minDistanceThreshold &&
                                                    velocity > velocityThreshold
                                            ) || (kotlin.math.abs(currentOffset) > autoSwipeThreshold)

                                        if (shouldChangeSong) {
                                            val isRightSwipe = currentOffset > 0
                                            val canSkipPrevious = playerConnection.player.previousMediaItemIndex != -1
                                            val canSkipNext = playerConnection.player.nextMediaItemIndex != -1

                                            if (isRightSwipe && canSkipPrevious) {
                                                if (enableHapticFeedback) {
                                                    triggerHaptic(ArchiveTuneHapticKind.SKIP)
                                                }
                                                playerConnection.player.seekToPreviousMediaItem()
                                            } else if (!isRightSwipe && canSkipNext) {
                                                if (enableHapticFeedback) {
                                                    triggerHaptic(ArchiveTuneHapticKind.SKIP)
                                                }
                                                playerConnection.player.seekToNext()
                                            }
                                        }

                                        coroutineScope.launch {
                                            offsetXAnimatable.animateTo(
                                                targetValue = 0f,
                                                animationSpec = animationSpec,
                                            )
                                        }
                                    },
                                )
                            }
                        } else {
                            baseModifier
                        }
                    },

            contentAlignment = Alignment.Center,
        ) {
            content(offsetXAnimatable.value)

            if (offsetXAnimatable.value.absoluteValue > 50f) {
                Box(
                    modifier =
                        Modifier
                            .align(if (offsetXAnimatable.value > 0) Alignment.CenterStart else Alignment.CenterEnd)
                            .padding(horizontal = 16.dp),
                ) {
                    Icon(
                        painter =
                            painterResource(
                                if (offsetXAnimatable.value > 0) R.drawable.player_skip_previous else R.drawable.player_skip_next,
                            ),
                        contentDescription = null,
                        tint =
                            MaterialTheme.colorScheme.primary.copy(
                                alpha = (offsetXAnimatable.value.absoluteValue / autoSwipeThreshold).coerceIn(0f, 1f),
                            ),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun RowScope.MiniPlayerInfo(
    mediaMetadata: MediaMetadata,
    colors: MiniPlayerContentColors,
    isPlaying: Boolean = false,
    startPadding: Dp = 10.dp,
    endPadding: Dp = 10.dp,
) {
    val shouldMarquee = isPlaying && LocalMotionConfig.current.animationsEnabled
    PlayerTextBackdrop(
        textColor = colors.title,
        modifier =
            Modifier
                .weight(1f)
                .padding(start = startPadding, end = endPadding),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedContent(
                targetState = mediaMetadata.title,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "title",
            ) { title ->
                val titleLayout = remember { mutableStateOf<TextLayoutResult?>(null) }
                val titleViewport = remember { mutableStateOf(0) }
                val titleShouldFade =
                    titleViewport.value > 0 &&
                        (titleLayout.value?.size?.width ?: 0) > titleViewport.value
                Box(
                    modifier =
                        (if (titleShouldFade) Modifier.fillMaxWidth().viewportEdgeFade(PlayerFadeConfig.miniPlayer.fadeWidth) else Modifier.fillMaxWidth())
                            .clipToBounds()
                            .onSizeChanged { titleViewport.value = it.width },
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = colors.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { titleLayout.value = it },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (shouldMarquee) {
                                        Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }

            AnimatedContent(
                targetState = mediaMetadata.artists,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "artist",
            ) { artists ->
                val artistText = artists.joinToString { it.name }
                val artistLayout = remember { mutableStateOf<TextLayoutResult?>(null) }
                val artistViewport = remember { mutableStateOf(0) }
                val artistShouldFade =
                    artistViewport.value > 0 &&
                        (artistLayout.value?.size?.width ?: 0) > artistViewport.value
                Box(
                    modifier =
                        (if (artistShouldFade) Modifier.fillMaxWidth().viewportEdgeFade(PlayerFadeConfig.miniPlayer.fadeWidth) else Modifier.fillMaxWidth())
                            .clipToBounds()
                            .onSizeChanged { artistViewport.value = it.width },
                ) {
                    Text(
                        text = artistText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { artistLayout.value = it },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(
                                    if (shouldMarquee) {
                                        Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerArtwork(
    mediaMetadata: MediaMetadata?,
    colors: MiniPlayerContentColors,
    onArtworkSlotPositioned: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    artworkSize: Dp = 48.dp,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .size(artworkSize + 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(artworkSize)
                    .onGloballyPositioned { coordinates ->
                        if (onArtworkSlotPositioned != null) {
                            onArtworkSlotPositioned(
                                androidx.compose.ui.geometry.Rect(
                                    offset = coordinates.positionInRoot(),
                                    size =
                                        androidx.compose.ui.geometry.Size(
                                            width = coordinates.size.width.toFloat(),
                                            height = coordinates.size.height.toFloat(),
                                        ),
                                ),
                            )
                        }
                    }
                    .clip(shape)
                    .background(colors.artworkContainer)
                    .border(
                        width = 1.dp,
                        color = colors.artworkBorder,
                        shape = shape,
                    ),
        ) {
            val baseThumbnailUrl = mediaMetadata?.thumbnailUrl
            if (!baseThumbnailUrl.isNullOrBlank()) {
                val thumbnailSwapState =
                    rememberThumbnailSwapState(
                        videoId = mediaMetadata.id,
                        ytmUrl = baseThumbnailUrl,
                        lowDataMode = rememberLowDataModeActive(),
                        isMusicVideo = mediaMetadata.isMusicVideo,
                    )

                var displayUrl by remember(thumbnailSwapState.displayUrl) {
                    mutableStateOf(thumbnailSwapState.displayUrl)
                }
                var loadFailed by remember(thumbnailSwapState.displayUrl) {
                    mutableStateOf(false)
                }
                val artworkRequest =
                    remember(displayUrl) {
                        ImageRequest
                            .Builder(context)
                            .data(displayUrl)
                            .memoryCacheKey(displayUrl)
                            .diskCacheKey(displayUrl)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .networkCachePolicy(CachePolicy.ENABLED)
                            .build()
                    }
                if (loadFailed) {
                    LocalArtworkFallback(
                        iconTint = colors.buttonIcon,
                        minIconSize = 18.dp,
                        maxIconSize = 26.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AsyncImage(
                        model = artworkRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        onState = { state ->
                            if (state is AsyncImagePainter.State.Error) {
                                val nextFallback = getNextFallbackUrl(displayUrl)
                                if (nextFallback != null) {
                                    displayUrl = nextFallback
                                } else {
                                    loadFailed = true
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                LocalArtworkFallback(
                    iconTint = colors.buttonIcon,
                    minIconSize = 18.dp,
                    maxIconSize = 26.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Immutable
internal sealed interface TransportIconSource {
    @Immutable
    data class Resource(@DrawableRes val resId: Int) : TransportIconSource

    @Immutable
    data class Vector(val imageVector: ImageVector) : TransportIconSource

    @Composable
    fun rememberPainter(): Painter =
        when (this) {
            is Resource -> painterResource(resId)
            is Vector -> rememberVectorPainter(imageVector)
        }
}

@Immutable
internal data class PlayerTransportIconSpecs(
    val previous: TransportIconSource,
    val play: TransportIconSource,
    val pause: TransportIconSource,
    val next: TransportIconSource,
    val morphPlayPause: Boolean = false,
)

@Immutable
internal data class PlayerTransportIcons(
    val previous: Painter,
    val play: Painter,
    val pause: Painter,
    val next: Painter,
    val morphPlayPause: Boolean = false,
)

private val ReplayIconSource: TransportIconSource = TransportIconSource.Resource(R.drawable.solar_replay_linear)

internal fun playerTransportIconSpecs(style: PlayerDesignStyle): PlayerTransportIconSpecs =
    when (style) {
        PlayerDesignStyle.APPLE_MUSIC -> PlayerTransportIconSpecs(
            TransportIconSource.Resource(R.drawable.flamingo_np_rewind),
            TransportIconSource.Resource(R.drawable.flamingo_np_play),
            TransportIconSource.Resource(R.drawable.flamingo_np_pause),
            TransportIconSource.Resource(R.drawable.flamingo_np_fforward),
        )
        PlayerDesignStyle.BITCHORD -> PlayerTransportIconSpecs(
            TransportIconSource.Vector(Icons.Rounded.FastRewind),
            TransportIconSource.Vector(Icons.Rounded.PlayArrow),
            TransportIconSource.Vector(Icons.Rounded.Pause),
            TransportIconSource.Vector(Icons.Rounded.FastForward),
        )
        PlayerDesignStyle.SIMPMUSIC -> PlayerTransportIconSpecs(
            TransportIconSource.Resource(R.drawable.simpmusic_skip_previous),
            TransportIconSource.Resource(R.drawable.simpmusic_play_circle),
            TransportIconSource.Resource(R.drawable.simpmusic_pause_circle),
            TransportIconSource.Resource(R.drawable.simpmusic_skip_next),
        )
        PlayerDesignStyle.SPATIALFLOW -> PlayerTransportIconSpecs(
            TransportIconSource.Resource(R.drawable.spatialflow_ic_skip_previous),
            TransportIconSource.Resource(R.drawable.spatialflow_ic_play),
            TransportIconSource.Resource(R.drawable.spatialflow_ic_pause),
            TransportIconSource.Resource(R.drawable.spatialflow_ic_skip_next),
        )
        PlayerDesignStyle.V9, PlayerDesignStyle.V10 -> PlayerTransportIconSpecs(
            TransportIconSource.Resource(R.drawable.skip_previous),
            TransportIconSource.Resource(R.drawable.player_play),
            TransportIconSource.Resource(R.drawable.player_pause),
            TransportIconSource.Resource(R.drawable.skip_next),
            morphPlayPause = true,
        )
        PlayerDesignStyle.LOOPER -> PlayerTransportIconSpecs(
            TransportIconSource.Vector(Icons.Rounded.FastRewind),
            TransportIconSource.Resource(R.drawable.player_play),
            TransportIconSource.Resource(R.drawable.player_pause),
            TransportIconSource.Resource(R.drawable.player_fast_forward),
        )
        PlayerDesignStyle.TIKTOK -> PlayerTransportIconSpecs(
            TransportIconSource.Resource(R.drawable.apple_skip_previous),
            TransportIconSource.Resource(R.drawable.play_applemusic),
            TransportIconSource.Resource(R.drawable.pause_applemusic),
            TransportIconSource.Resource(R.drawable.apple_skip_next),
            morphPlayPause = true,
        )
        else -> PlayerTransportIconSpecs(
            TransportIconSource.Resource(R.drawable.player_skip_previous),
            TransportIconSource.Resource(R.drawable.player_play),
            TransportIconSource.Resource(R.drawable.player_pause),
            TransportIconSource.Resource(R.drawable.player_skip_next),
        )
    }

@Composable
internal fun playerTransportIcons(style: PlayerDesignStyle): PlayerTransportIcons {
    val specs = playerTransportIconSpecs(style)
    return PlayerTransportIcons(
        previous = specs.previous.rememberPainter(),
        play = specs.play.rememberPainter(),
        pause = specs.pause.rememberPainter(),
        next = specs.next.rememberPainter(),
        morphPlayPause = specs.morphPlayPause,
    )
}

@Composable
private fun MiniPlayerTransportButton(
    iconSource: TransportIconSource,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    compact: Boolean = false,
    hapticKind: ArchiveTuneHapticKind = if (isPrimary) ArchiveTuneHapticKind.PLAY_PAUSE else ArchiveTuneHapticKind.SKIP,
    morphingPlayState: Boolean? = null,
    colors: MiniPlayerContentColors,
) {
    val (enableHapticFeedback) = rememberPreference(EnableHapticFeedbackKey, true)
    val triggerHaptic = rememberArchiveTuneHapticTrigger()

    val handleClick =
        remember(enableHapticFeedback, onClick, triggerHaptic, hapticKind) {
            {
                if (enableHapticFeedback) {
                    triggerHaptic(hapticKind)
                }
                onClick()
            }
        }

    val iconSize =
        when {
            compact -> if (isPrimary) 24.dp else 21.dp
            isPrimary -> 38.dp
            else -> 31.dp
        }
    // [FIX-ZCODE] Wave 7 (owner report): the play/pause icon must not take the accent tint
    // in the mini player — it renders in the same color as the neighboring controls.
    // isPrimary now only controls the larger icon size.
    val tint = colors.buttonIcon

    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .size(if (compact) 32.dp else 44.dp)
                .clip(CircleShape)
                .then(
                    if (!contentDescription.isNullOrBlank()) {
                        Modifier.semantics {
                            this.contentDescription = contentDescription
                        }
                    } else {
                        Modifier
                    },
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = handleClick,
                ),
    ) {
        if (morphingPlayState != null) {
            MorphingPlayPauseIcon(
                isPlaying = morphingPlayState,
                tint = if (enabled) tint else colors.disabledButtonIcon,
                size = iconSize,
                contentDescription = contentDescription,
            )
        } else {
            Icon(
                painter = iconSource.rememberPainter(),
                contentDescription = contentDescription,
                tint = if (enabled) tint else colors.disabledButtonIcon,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

private val MiniPlayerArtworkShape = RoundedCornerShape(10.dp)

@Composable
private fun MiniPlayerTransportControls(
    isPlaying: Boolean,
    playbackState: Int,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean,
    playerConnection: PlayerConnection,
    colors: MiniPlayerContentColors,
    transportIcons: PlayerTransportIconSpecs,
    isMirroringRemote: Boolean = false,
) {
    val onPrevious =
        remember(playerConnection, isMirroringRemote) {
            {
                if (isMirroringRemote) {
                    playerConnection.connectManager.sendCommand("previous")
                } else {
                    playerConnection.seekToPrevious()
                }
            }
        }
    val onNext =
        remember(playerConnection, isMirroringRemote) {
            {
                if (isMirroringRemote) {
                    playerConnection.connectManager.sendCommand("next")
                } else {
                    playerConnection.seekToNext()
                }
            }
        }
    val onPlayPause =
        remember(playbackState, playerConnection, isMirroringRemote) {
            {
                if (isMirroringRemote) {
                    playerConnection.connectManager.sendCommand("toggle_play")
                } else if (playbackState == Player.STATE_ENDED) {
                    playerConnection.player.seekTo(0, 0)
                    playerConnection.player.playWhenReady = true
                } else {
                    playerConnection.player.togglePlayPause()
                }
            }
        }

    Row(
        horizontalArrangement = Arrangement.spacedBy(MiniPlayerTransportButtonSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniPlayerTransportButton(
            iconSource = transportIcons.previous,
            contentDescription = stringResource(R.string.widget_previous),
            onClick = onPrevious,
            enabled = canSkipPrevious,
            colors = colors,
        )

        MiniPlayerTransportButton(
            iconSource =
                when {
                    playbackState == Player.STATE_ENDED -> ReplayIconSource
                    isPlaying -> transportIcons.pause
                    else -> transportIcons.play
                },
            contentDescription =
                stringResource(
                    if (playbackState == Player.STATE_ENDED || !isPlaying) R.string.play else R.string.widget_pause,
                ),
            onClick = onPlayPause,
            isPrimary = true,
            morphingPlayState = isPlaying.takeIf { transportIcons.morphPlayPause && playbackState != Player.STATE_ENDED },
            colors = colors,
        )

        MiniPlayerTransportButton(
            iconSource = transportIcons.next,
            contentDescription = stringResource(R.string.next),
            onClick = onNext,
            enabled = canSkipNext,
            colors = colors,
        )
    }
}

@Composable
fun NewMiniPlayerContent(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    playerConnection: PlayerConnection,
    colors: MiniPlayerContentColors,
    miniPlayerStyle: MiniPlayerStyle = MiniPlayerStyle.STANDARD,
    compactFraction: Float = 0f,
    compactShowTransportControls: Boolean = false,
    onArtworkSlotPositioned: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
) {
    val playerStyle by rememberEnumPreference(PlayerDesignStyleKey, PlayerDesignStyle.APPLE_MUSIC)
    val showConnectInPlayer by rememberPreference(ShowConnectInPlayerKey, true)
    val transportIcons = remember(playerStyle) { playerTransportIconSpecs(playerStyle) }
    val localIsPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val mirrorState =
        rememberConnectMirrorState(
            connectManager = playerConnection.connectManager,
            localIsPlaying = localIsPlaying,
            enabled = showConnectInPlayer,
        )
    val safeCompactFraction = compactFraction.coerceIn(0f, 1f)
    if (miniPlayerStyle == MiniPlayerStyle.BAR) {
        MiniPlayerBarContent(
            positionProvider = positionProvider,
            durationProvider = durationProvider,
            playerConnection = playerConnection,
            colors = colors,
            transportIcons = transportIcons,
            mirrorState = mirrorState,
            compactFraction = safeCompactFraction,
            compactShowTransportControls = compactShowTransportControls,
            onArtworkSlotPositioned = onArtworkSlotPositioned,
        )
        return
    }
    val playbackState by playerConnection.playbackState.collectAsStateWithLifecycle()
    val localMediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val localCanSkipPrevious by playerConnection.canSkipPrevious.collectAsStateWithLifecycle()
    val localCanSkipNext by playerConnection.canSkipNext.collectAsStateWithLifecycle()

    val isPlaying = if (mirrorState.isMirroring) mirrorState.isRemotePlaying else localIsPlaying
    val effectivePlaybackState = if (mirrorState.isMirroring) Player.STATE_READY else playbackState
    val mediaMetadata = mirrorState.remoteMetadata ?: localMediaMetadata
    val canSkipPrevious = if (mirrorState.isMirroring) true else localCanSkipPrevious
    val canSkipNext = if (mirrorState.isMirroring) true else localCanSkipNext

    Box(modifier = Modifier.fillMaxSize()) {
        if (safeCompactFraction < 0.5f) {
            val expandedProgress = (safeCompactFraction * 2f).coerceIn(0f, 1f)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                        .graphicsLayer {
                            alpha = 1f - expandedProgress
                            val scale = 1f - 0.08f * expandedProgress
                            scaleX = scale
                            scaleY = scale
                        },
            ) {
                MiniPlayerArtwork(
                    mediaMetadata = mediaMetadata,
                    colors = colors,
                    onArtworkSlotPositioned = onArtworkSlotPositioned,
                )

                mediaMetadata?.let {
                    MiniPlayerInfo(
                        mediaMetadata = it,
                        colors = colors,
                        isPlaying = isPlaying,
                    )
                } ?: Spacer(Modifier.weight(1f))

                if (showConnectInPlayer) {
                    MiniPlayerConnectActionButton(
                        playerConnection = playerConnection,
                        inactiveTint = colors.secondary,
                        buttonSize = 36.dp,
                        iconSize = 19.dp,
                    )
                }

                MiniPlayerTransportControls(
                    isPlaying = isPlaying,
                    playbackState = effectivePlaybackState,
                    canSkipPrevious = canSkipPrevious,
                    canSkipNext = canSkipNext,
                    playerConnection = playerConnection,
                    colors = colors,
                    transportIcons = transportIcons,
                    isMirroringRemote = mirrorState.isMirroring,
                )
            }
        } else {
            val compactProgress = ((safeCompactFraction - 0.5f) * 2f).coerceIn(0f, 1f)
            CompactMiniPlayerContent(
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                playerConnection = playerConnection,
                colors = colors,
                transportIcons = transportIcons,
                mirrorState = mirrorState,
                showConnectInPlayer = showConnectInPlayer,
                showTransportControls = compactShowTransportControls,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = compactProgress
                            val scale = 0.94f + 0.06f * compactProgress
                            scaleX = scale
                            scaleY = scale
                        },
            )
        }
    }
}

@Composable
private fun CompactMiniPlayerContent(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    playerConnection: PlayerConnection,
    colors: MiniPlayerContentColors,
    transportIcons: PlayerTransportIconSpecs,
    mirrorState: ConnectMirrorState,
    showConnectInPlayer: Boolean,
    modifier: Modifier = Modifier,
    showTransportControls: Boolean = false,
    onArtworkSlotPositioned: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
) {
    val localIsPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val playbackState by playerConnection.playbackState.collectAsStateWithLifecycle()
    val localMediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val localCanSkipPrevious by playerConnection.canSkipPrevious.collectAsStateWithLifecycle()
    val localCanSkipNext by playerConnection.canSkipNext.collectAsStateWithLifecycle()

    val isPlaying = if (mirrorState.isMirroring) mirrorState.isRemotePlaying else localIsPlaying
    val effectivePlaybackState = if (mirrorState.isMirroring) Player.STATE_READY else playbackState
    val mediaMetadata = mirrorState.remoteMetadata ?: localMediaMetadata
    val canSkipPrevious = if (mirrorState.isMirroring) true else localCanSkipPrevious
    val canSkipNext = if (mirrorState.isMirroring) true else localCanSkipNext

    val onPlayPause =
        remember(effectivePlaybackState, playerConnection, mirrorState.isMirroring) {
            {
                if (mirrorState.isMirroring) {
                    playerConnection.connectManager.sendCommand("toggle_play")
                } else if (effectivePlaybackState == Player.STATE_ENDED) {
                    playerConnection.player.seekTo(0, 0)
                    playerConnection.player.playWhenReady = true
                } else {
                    playerConnection.player.togglePlayPause()
                }
            }
        }
    val onPrevious =
        remember(playerConnection, mirrorState.isMirroring) {
            {
                if (mirrorState.isMirroring) {
                    playerConnection.connectManager.sendCommand("previous")
                } else {
                    playerConnection.seekToPrevious()
                }
            }
        }
    val onNext =
        remember(playerConnection, mirrorState.isMirroring) {
            {
                if (mirrorState.isMirroring) {
                    playerConnection.connectManager.sendCommand("next")
                } else {
                    playerConnection.seekToNext()
                }
            }
        }

    BoxWithConstraints(modifier) {
        val showSkips = showTransportControls && maxWidth >= 280.dp
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                MiniPlayerArtwork(
                    mediaMetadata = mediaMetadata,
                    colors = colors,
                    onArtworkSlotPositioned = onArtworkSlotPositioned,
                    artworkSize = 36.dp,
                    cornerRadius = 16.dp,
                )
                if (showConnectInPlayer && !showSkips) {
                    Box(Modifier.background(MaterialTheme.colorScheme.surface, CircleShape)) {
                        MiniPlayerConnectActionButton(
                            playerConnection = playerConnection,
                            inactiveTint = MaterialTheme.colorScheme.onSurface,
                            buttonSize = 20.dp,
                            iconSize = 14.dp,
                        )
                    }
                }
            }

            mediaMetadata?.let {
                MiniPlayerInfo(
                    mediaMetadata = it,
                    colors = colors,
                    isPlaying = isPlaying,
                    startPadding = 2.dp,
                    endPadding = 2.dp,
                )
            } ?: Spacer(Modifier.weight(1f))

            if (showSkips) {
                MiniPlayerTransportButton(
                    iconSource = transportIcons.previous,
                    contentDescription = stringResource(R.string.widget_previous),
                    onClick = onPrevious,
                    enabled = canSkipPrevious,
                    compact = true,
                    colors = colors,
                )
            }

            MiniPlayerTransportButton(
                iconSource =
                    when {
                        effectivePlaybackState == Player.STATE_ENDED -> ReplayIconSource
                        isPlaying -> transportIcons.pause
                        else -> transportIcons.play
                    },
                contentDescription =
                    stringResource(
                        if (effectivePlaybackState == Player.STATE_ENDED || !isPlaying) R.string.play else R.string.widget_pause,
                    ),
                onClick = onPlayPause,
                isPrimary = true,
                compact = true,
                morphingPlayState = isPlaying.takeIf { transportIcons.morphPlayPause && effectivePlaybackState != Player.STATE_ENDED },
                colors = colors,
            )

            if (showSkips) {
                MiniPlayerTransportButton(
                    iconSource = transportIcons.next,
                    contentDescription = stringResource(R.string.next),
                    onClick = onNext,
                    enabled = canSkipNext,
                    compact = true,
                    colors = colors,
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerConnectActionButton(
    playerConnection: PlayerConnection,
    inactiveTint: Color,
    buttonSize: Dp,
    iconSize: Dp,
) {
    val openConnectSheet = LocalOpenConnectSheet.current ?: return
    ConnectStatusIconButton(
        connectManager = playerConnection.connectManager,
        onClick = openConnectSheet,
        modifier = Modifier.size(buttonSize),
        iconSize = iconSize,
        inactiveTint = inactiveTint,
    )
}

@Composable
private fun MiniPlayerBarContent(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    playerConnection: PlayerConnection,
    colors: MiniPlayerContentColors,
    transportIcons: PlayerTransportIconSpecs,
    mirrorState: ConnectMirrorState,
    compactFraction: Float = 0f,
    compactShowTransportControls: Boolean = false,
    onArtworkSlotPositioned: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
) {
    val localIsPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val playbackState by playerConnection.playbackState.collectAsStateWithLifecycle()
    val localMediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val localCanSkipNext by playerConnection.canSkipNext.collectAsStateWithLifecycle()

    val isPlaying = if (mirrorState.isMirroring) mirrorState.isRemotePlaying else localIsPlaying
    val effectivePlaybackState = if (mirrorState.isMirroring) Player.STATE_READY else playbackState
    val mediaMetadata = mirrorState.remoteMetadata ?: localMediaMetadata
    val canSkipNext = if (mirrorState.isMirroring) true else localCanSkipNext

    val onPlayPause =
        remember(effectivePlaybackState, playerConnection, mirrorState.isMirroring) {
            {
                if (mirrorState.isMirroring) {
                    playerConnection.connectManager.sendCommand("toggle_play")
                } else if (effectivePlaybackState == Player.STATE_ENDED) {
                    playerConnection.player.seekTo(0, 0)
                    playerConnection.player.playWhenReady = true
                } else {
                    playerConnection.player.togglePlayPause()
                }
            }
        }
    val onNext =
        remember(playerConnection, mirrorState.isMirroring) {
            {
                if (mirrorState.isMirroring) {
                    playerConnection.connectManager.sendCommand("next")
                } else {
                    playerConnection.seekToNext()
                }
            }
        }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
        ) {
            MiniPlayerArtwork(
                mediaMetadata = mediaMetadata,
                colors = colors,
                artworkSize = 36.dp,
                cornerRadius = 8.dp,
                onArtworkSlotPositioned = onArtworkSlotPositioned,
            )

            mediaMetadata?.let {
                MiniPlayerInfo(
                    mediaMetadata = it,
                    colors = colors,
                    isPlaying = isPlaying,
                )
            } ?: Spacer(Modifier.weight(1f))

            MiniPlayerTransportButton(
                iconSource =
                    when {
                        effectivePlaybackState == Player.STATE_ENDED -> ReplayIconSource
                        isPlaying -> transportIcons.pause
                        else -> transportIcons.play
                    },
                contentDescription =
                    stringResource(
                        if (effectivePlaybackState == Player.STATE_ENDED || !isPlaying) R.string.play else R.string.widget_pause,
                    ),
                onClick = onPlayPause,
                isPrimary = true,
                compact = true,
                morphingPlayState = isPlaying.takeIf { transportIcons.morphPlayPause && effectivePlaybackState != Player.STATE_ENDED },
                colors = colors,
            )

            if (compactFraction < 0.5f || compactShowTransportControls) {
                MiniPlayerTransportButton(
                    iconSource = transportIcons.next,
                    contentDescription = stringResource(R.string.next),
                    onClick = onNext,
                    enabled = canSkipNext,
                    compact = true,
                    colors = colors,
                )
            }
        }

        // Isolated progress bar: reads position/duration only in draw phase so parent Row never recomposes per tick.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .drawBehind {
                        drawRect(color = colors.progressTrack)
                        val durationMs = (if (mirrorState.isMirroring) mirrorState.remoteDurationMs else durationProvider()).coerceAtLeast(1L)
                        val positionMs = (if (mirrorState.isMirroring) mirrorState.remotePositionMs else positionProvider()).coerceIn(0L, durationMs)
                        val fraction = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        if (fraction > 0f) {
                            drawRect(
                                color = colors.progress,
                                topLeft = Offset.Zero,
                                size = Size(width = size.width * fraction, height = size.height),
                            )
                        }
                    },
        )
    }
}
