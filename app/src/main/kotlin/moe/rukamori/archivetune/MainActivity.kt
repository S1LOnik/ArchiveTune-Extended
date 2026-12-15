/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.view.KeyEvent
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.SideEffect
import moe.rukamori.archivetune.connect.ConnectRemoteVolumeController
import moe.rukamori.archivetune.ui.components.ConnectMirrorState
import moe.rukamori.archivetune.ui.components.ConnectRemoteVolumeHud
import moe.rukamori.archivetune.ui.components.rememberConnectMirrorState
import moe.rukamori.archivetune.ui.component.sukisu.SukisuLiquidNavBar
import moe.rukamori.archivetune.ui.component.rememberThrottledBackdrop
import moe.rukamori.archivetune.ui.component.glassSource
import moe.rukamori.archivetune.ui.component.SukiSUBarHeight
import moe.rukamori.archivetune.ui.component.NavigationBarGlassGlowKey
import moe.rukamori.archivetune.ui.component.NavigationBarGlassGlowIntensityKey
import moe.rukamori.archivetune.ui.component.NavigationBarBackdrop
import moe.rukamori.archivetune.ui.component.NAVIGATION_BAR_GLASS_GLOW_INTENSITY_DEFAULT
import moe.rukamori.archivetune.ui.component.BitChordNavBar
import moe.rukamori.archivetune.constants.SukisuLiquidGlassNavBarKey
import moe.rukamori.archivetune.constants.NavigationBarTintFrostedBlurKey
import moe.rukamori.archivetune.constants.NavigationBarHeightKey
import moe.rukamori.archivetune.constants.NavigationBarFrostedBlurKey
import moe.rukamori.archivetune.constants.NavigationBarArtworkStyleKey
import moe.rukamori.archivetune.constants.MiniPlayerBackgroundStyle
import moe.rukamori.archivetune.constants.MiniPlayerBackgroundStyleKey
import moe.rukamori.archivetune.constants.NavigationBarBitchordKey
import moe.rukamori.archivetune.constants.NAVIGATION_BAR_HEIGHT_DEFAULT
import moe.rukamori.archivetune.constants.LiquidGlassNavBarEnabledKey
import moe.rukamori.archivetune.constants.LiquidGlassEnabledKey
import moe.rukamori.archivetune.constants.BackgroundMotionPolicy
import moe.rukamori.archivetune.constants.HapticIntensity
import moe.rukamori.archivetune.constants.HapticIntensityKey
import moe.rukamori.archivetune.constants.MINI_PLAYER_BAR_HEIGHT_DP
import moe.rukamori.archivetune.constants.MiniPlayerStyle
import moe.rukamori.archivetune.constants.MiniPlayerStyleKey
import moe.rukamori.archivetune.constants.MotionArtworkTransitionsKey
import moe.rukamori.archivetune.constants.MotionDecorativeBackgroundKey
import moe.rukamori.archivetune.constants.MotionPressFeedbackKey
import moe.rukamori.archivetune.constants.MotionProfile
import moe.rukamori.archivetune.constants.MotionProfileKey
import moe.rukamori.archivetune.constants.MotionBlurEnabledKey
import moe.rukamori.archivetune.constants.MotionDurationPercentKey
import moe.rukamori.archivetune.constants.MotionMenuStyleKey
import moe.rukamori.archivetune.constants.MotionScreenStyleKey
import moe.rukamori.archivetune.constants.MotionTransitionStyle
import moe.rukamori.archivetune.constants.MotionScreenTransitionsKey
import moe.rukamori.archivetune.constants.PlayerBackgroundMotionPolicyKey
import moe.rukamori.archivetune.ui.component.LocalBottomUiCompactFraction
import moe.rukamori.archivetune.ui.component.LocalLiquidGlassBackdrop
import moe.rukamori.archivetune.ui.component.LocalMenuGlassBackdrop
import moe.rukamori.archivetune.ui.component.LocalNavigationBarBackdrop
import moe.rukamori.archivetune.ui.component.PlayerBackController
import moe.rukamori.archivetune.ui.motion.ArchiveTuneHapticKind
import moe.rukamori.archivetune.ui.motion.LocalHapticIntensity
import moe.rukamori.archivetune.ui.motion.LocalMotionConfig
import moe.rukamori.archivetune.ui.motion.LocalPlayerBackgroundMotionPolicy
import moe.rukamori.archivetune.ui.motion.MotionConfig
import moe.rukamori.archivetune.ui.motion.performArchiveTuneHaptic
import moe.rukamori.archivetune.ui.motion.rememberSystemAnimatorScale
import moe.rukamori.archivetune.ui.motion.screenEnter
import moe.rukamori.archivetune.ui.motion.screenExit
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.vector.ImageVector
import android.os.Bundle
import android.os.IBinder
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.core.view.doOnPreDraw
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.datastore.preferences.core.edit
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.window.core.layout.WindowSizeClass
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.valentinilk.shimmer.LocalShimmerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.aod.ACTION_AOD_MODE
import moe.rukamori.archivetune.constants.AodAutoStartScreenOffKey
import moe.rukamori.archivetune.constants.AppBarHeight
import moe.rukamori.archivetune.constants.AppFontPreference
import moe.rukamori.archivetune.constants.HideStatusBarKey
import moe.rukamori.archivetune.constants.TabletModeEnabledKey
import moe.rukamori.archivetune.constants.BackAnimationStyle
import moe.rukamori.archivetune.constants.BackAnimationStyleKey
import moe.rukamori.archivetune.constants.UseSystemLanguageKey
import moe.rukamori.archivetune.constants.CustomFontUriKey
import moe.rukamori.archivetune.constants.CustomThemeColorKey
import moe.rukamori.archivetune.constants.WallpaperExtractionFailedKey
import moe.rukamori.archivetune.constants.DarkModeKey
import moe.rukamori.archivetune.constants.DefaultOpenTabKey
import moe.rukamori.archivetune.constants.DisableAnimationsKey
import moe.rukamori.archivetune.constants.DisableScreenshotKey
import moe.rukamori.archivetune.constants.EnableHapticFeedbackKey
import moe.rukamori.archivetune.constants.FontPreferenceKey
import moe.rukamori.archivetune.constants.HasPressedStarKey
import moe.rukamori.archivetune.constants.AodModeEnabledKey
import moe.rukamori.archivetune.constants.LaunchCountKey
import moe.rukamori.archivetune.constants.MiniPlayerBottomSpacing
import moe.rukamori.archivetune.constants.MiniPlayerCompactHeight
import moe.rukamori.archivetune.constants.MiniPlayerHeight
import moe.rukamori.archivetune.constants.MiniPlayerLastAnchorKey
import moe.rukamori.archivetune.constants.NavigationBarAnimationSpec
import moe.rukamori.archivetune.constants.NavigationBarBottomPadding
import moe.rukamori.archivetune.constants.NavigationBarCompactBehavior
import moe.rukamori.archivetune.constants.NavigationBarCompactBehaviorKey
import moe.rukamori.archivetune.constants.NavigationBarHeight
import moe.rukamori.archivetune.constants.NavigationBarHorizontalPadding
import moe.rukamori.archivetune.constants.PauseSearchHistoryKey
import moe.rukamori.archivetune.constants.PlayerBackgroundStyle
import moe.rukamori.archivetune.constants.PlayerBackgroundStyleKey
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.constants.PureBlackKey
import moe.rukamori.archivetune.constants.RemindAfterKey
import moe.rukamori.archivetune.constants.SYSTEM_DEFAULT
import moe.rukamori.archivetune.constants.SearchSource
import moe.rukamori.archivetune.constants.SearchProvider
import moe.rukamori.archivetune.constants.DefaultSearchSourceKey
import moe.rukamori.archivetune.ui.component.SearchSourcePicker
import moe.rukamori.archivetune.constants.SearchSourceKey
import moe.rukamori.archivetune.constants.StopMusicOnTaskClearKey
import moe.rukamori.archivetune.constants.ThemeColorSource
import moe.rukamori.archivetune.constants.UpdateChannel
import moe.rukamori.archivetune.constants.UpdateChannelKey
import moe.rukamori.archivetune.constants.UseSystemFontKey
import moe.rukamori.archivetune.constants.UiScaleFactorKey
import moe.rukamori.archivetune.constants.resolveThemeColorDecision
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.SearchHistory
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.musicrecognition.ACTION_MUSIC_RECOGNITION
import moe.rukamori.archivetune.musicrecognition.MusicRecognitionRoute
import moe.rukamori.archivetune.musicrecognition.openMusicRecognition
import moe.rukamori.archivetune.onboarding.OnboardingScreenState
import moe.rukamori.archivetune.onboarding.OnboardingViewModel
import moe.rukamori.archivetune.playback.DownloadUtil
import moe.rukamori.archivetune.playback.MusicService
import moe.rukamori.archivetune.playback.MusicService.MusicBinder
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.playback.queues.Queue
import moe.rukamori.archivetune.playback.queues.YouTubeQueue
import moe.rukamori.archivetune.ui.component.BottomSheetMenu
import moe.rukamori.archivetune.ui.component.BottomSheetPage
import moe.rukamori.archivetune.ui.component.COLLAPSED_ANCHOR
import moe.rukamori.archivetune.ui.component.CompactControlCircle
import moe.rukamori.archivetune.ui.component.CompactControlSize
import moe.rukamori.archivetune.ui.component.CompactEdgePadding
import moe.rukamori.archivetune.ui.component.compactLeftCircleTarget
import moe.rukamori.archivetune.ui.component.compactRouteHasInPageSearch
import moe.rukamori.archivetune.ui.component.compactSearchCircleVisible
import moe.rukamori.archivetune.ui.component.navigateFromCompactCircle
import moe.rukamori.archivetune.ui.component.DISMISSED_ANCHOR
import moe.rukamori.archivetune.ui.component.EXPANDED_ANCHOR
import moe.rukamori.archivetune.ui.component.FloatingNavigationToolbar
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.LocalBottomSheetPageState
import moe.rukamori.archivetune.ui.component.LocalMenuState
import moe.rukamori.archivetune.ui.component.MarkdownText
import moe.rukamori.archivetune.ui.component.NetworkStatusBanner
import moe.rukamori.archivetune.constants.OnboardingCompletedKey
import moe.rukamori.archivetune.ui.component.OnboardingSetupSheet
import moe.rukamori.archivetune.connect.ConnectConnectionStatus
import moe.rukamori.archivetune.connect.ConnectManager
import moe.rukamori.archivetune.connect.ConnectPairingUriData
import moe.rukamori.archivetune.connect.parseConnectPairingInput
import moe.rukamori.archivetune.ui.component.StarDialog
import moe.rukamori.archivetune.ui.component.TopSearch
import moe.rukamori.archivetune.ui.component.TvNavigationRail
import moe.rukamori.archivetune.ui.component.rememberBottomSheetState
import moe.rukamori.archivetune.ui.component.shimmer.ShimmerTheme
import moe.rukamori.archivetune.ui.components.ConnectDeviceSheet
import moe.rukamori.archivetune.ui.components.ConnectRemoteControlBanner
import moe.rukamori.archivetune.ui.components.ConnectStatusIconButton
import moe.rukamori.archivetune.ui.components.LocalOpenConnectSheet
import moe.rukamori.archivetune.ui.menu.YouTubeSongMenu
import moe.rukamori.archivetune.ui.player.BottomSheetPlayer
import moe.rukamori.archivetune.ui.player.LocalBottomBarArtworkPalette
import moe.rukamori.archivetune.ui.player.needsBackdrop
import moe.rukamori.archivetune.ui.player.rememberBottomBarArtworkPalette
import moe.rukamori.archivetune.ui.player.resolveCompactBottomBarGeometry
import moe.rukamori.archivetune.ui.player.supportsGlassGlow
import moe.rukamori.archivetune.ui.player.usesArtworkPalette
import moe.rukamori.archivetune.ui.screens.library.LibraryHeaderContentPadding
import moe.rukamori.archivetune.ui.screens.LOGIN_URL_ARGUMENT
import moe.rukamori.archivetune.ui.screens.LoginScreen
import moe.rukamori.archivetune.ui.screens.Screens
import moe.rukamori.archivetune.ui.screens.buildLoginRoute
import moe.rukamori.archivetune.ui.screens.navigationBuilder
import moe.rukamori.archivetune.ui.screens.onboarding.OnboardingRoute
import moe.rukamori.archivetune.ui.screens.search.LocalSearchScreen
import moe.rukamori.archivetune.ui.screens.search.OnlineSearchResultArgument
import moe.rukamori.archivetune.ui.screens.search.OnlineSearchResultRoutePrefix
import moe.rukamori.archivetune.ui.screens.search.OnlineSearchScreen
import moe.rukamori.archivetune.ui.screens.search.decodeOnlineSearchQuery
import moe.rukamori.archivetune.ui.screens.search.onlineSearchResultRoute
import moe.rukamori.archivetune.ui.screens.settings.DarkMode
import moe.rukamori.archivetune.ui.screens.settings.NavigationTab
import moe.rukamori.archivetune.ui.theme.ArchiveTuneTheme
import moe.rukamori.archivetune.ui.theme.ColorSaver
import moe.rukamori.archivetune.ui.theme.DefaultThemeColor
import moe.rukamori.archivetune.ui.theme.extractThemeColor
import moe.rukamori.archivetune.ui.theme.extractWallpaperThemeColor
import moe.rukamori.archivetune.ui.utils.appBarScrollBehavior
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.resetHeightOffset
import moe.rukamori.archivetune.updates.ObserveUpdateSettingsUseCase
import moe.rukamori.archivetune.utils.PreferenceStore
import moe.rukamori.archivetune.utils.SyncUtils
import moe.rukamori.archivetune.utils.Updater
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.isLowRamDevice
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.utils.rememberThemeColorSource
import moe.rukamori.archivetune.utils.reportException
import moe.rukamori.archivetune.utils.setAppLocale
import moe.rukamori.archivetune.viewmodels.BackupCategory
import moe.rukamori.archivetune.viewmodels.BackupRestoreViewModel
import moe.rukamori.archivetune.viewmodels.GatekeeperViewModel
import moe.rukamori.archivetune.viewmodels.HomeViewModel
import moe.rukamori.archivetune.viewmodels.NetworkBannerViewModel
import moe.rukamori.archivetune.viewmodels.NewsViewModel
import moe.rukamori.archivetune.viewmodels.OnlineSearchSort
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days

@Suppress("DEPRECATION", "ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE")
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var database: MusicDatabase

    @Inject
    lateinit var downloadUtil: DownloadUtil

    @Inject
    lateinit var syncUtils: SyncUtils

    @Inject
    lateinit var observeUpdateSettings: ObserveUpdateSettingsUseCase

    @Inject
    lateinit var connectManager: ConnectManager

    private lateinit var navController: NavHostController
    private var pendingIntent: Intent? = null
    private var pendingDeepLinkQueue: Queue? = null
    private var pendingVoiceSearchQuery: String? = null
    private var pendingAodModeRequest = false
    private var aodPreferenceReadJob: Job? = null
    private var pendingAodModeJob: Job? = null
    private var aodModeLaunchRequestCount by mutableIntStateOf(0)
    private var isAodScreenOffReceiverRegistered = false
    private var pendingTogetherJoinLink: String? = null
    private var pendingBackupRestoreUri by mutableStateOf<Uri?>(null)
    private var showMainConnectSheet by mutableStateOf(false)
    private var connectPairingRequest by mutableStateOf<ConnectPairingRequest?>(null)
    private var activeConnectMirrorState: ConnectMirrorState = ConnectMirrorState()
    private var latestVersionName by mutableStateOf(BuildConfig.VERSION_NAME)
    private var latestUpdateChannel by mutableStateOf(defaultUpdateChannel)

    private class ConnectPairingRequest(
        val uri: Uri,
        val pairing: ConnectPairingUriData,
    )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val delta =
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> ConnectRemoteVolumeController.VOLUME_STEP
                KeyEvent.KEYCODE_VOLUME_DOWN -> -ConnectRemoteVolumeController.VOLUME_STEP
                else -> null
            }
        if (delta != null) {
            val mirrorState = activeConnectMirrorState
            val localPlaying = playerConnection?.player?.isPlaying == true
            val handled =
                connectManager.remoteVolumeController.handleHardwareVolumeKey(
                    delta = delta,
                    isActionDown = event.action == KeyEvent.ACTION_DOWN,
                    isActionUp = event.action == KeyEvent.ACTION_UP,
                    isMirroring = mirrorState.isMirroring,
                    localIsPlaying = localPlaying,
                    targetDeviceName = mirrorState.remoteDeviceName.ifBlank { "PC" },
                    remoteVolume = mirrorState.remoteState?.volume ?: 1f,
                    onSendVolume = { clamped -> connectManager.sendDebouncedVolume(clamped) },
                )
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private var playerConnection by mutableStateOf<PlayerConnection?>(null)
    private var isMusicServiceBound = false
    private var immersiveStatusBarsHidden = false

    private val aodScreenOffReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF) return
                if (playerConnection?.player?.isPlaying != true) return
                requestAodMode(requireAutoStart = true)
            }
        }

    private val serviceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) {
                isMusicServiceBound = true
                if (service is MusicBinder) {
                    val existing = playerConnection
                    if (existing == null || existing.service !== service.service) {
                        existing?.dispose()
                        playerConnection =
                            PlayerConnection(this@MainActivity, service, database, lifecycleScope)
                        moe.rukamori.archivetune.debug.DebugBridge.updatePlayerConnection(playerConnection)
                    }
                    playPendingDeepLinkQueueIfReady()
                    playPendingVoiceSearchIfReady()
                    openPendingAodModeIfReady()
                    joinPendingTogetherIfReady()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                isMusicServiceBound = false
                pendingAodModeJob?.cancel()
                pendingAodModeJob = null
                playerConnection?.dispose()
                playerConnection = null
                moe.rukamori.archivetune.debug.DebugBridge.updatePlayerConnection(null)
            }
        }

    private fun playPendingDeepLinkQueueIfReady() {
        val pending = pendingDeepLinkQueue ?: return
        val connection = playerConnection ?: return
        pendingDeepLinkQueue = null
        connection.playQueue(pending)
    }

    private fun playPendingVoiceSearchIfReady() {
        val query = pendingVoiceSearchQuery ?: return
        val connection = playerConnection ?: return
        pendingVoiceSearchQuery = null
        connection.playFromVoiceSearch(query)
    }

    private fun requestAodMode(requireAutoStart: Boolean = false) {
        aodPreferenceReadJob?.cancel()
        aodPreferenceReadJob =
            lifecycleScope.launch {
                try {
                    val preferences = dataStore.data.first()
                    val isAodEnabled = preferences[AodModeEnabledKey] ?: false
                    val shouldAutoStart = preferences[AodAutoStartScreenOffKey] ?: true
                    if (!isAodEnabled || (requireAutoStart && !shouldAutoStart)) return@launch

                    pendingAodModeRequest = true
                    startMusicServiceSafely()
                    openPendingAodModeIfReady()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    pendingAodModeRequest = false
                    reportException(throwable)
                }
            }
    }

    private fun registerAodScreenOffReceiver() {
        if (isAodScreenOffReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(aodScreenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(aodScreenOffReceiver, filter)
        }
        isAodScreenOffReceiverRegistered = true
    }

    private fun unregisterAodScreenOffReceiver() {
        if (!isAodScreenOffReceiverRegistered) return
        unregisterReceiver(aodScreenOffReceiver)
        isAodScreenOffReceiverRegistered = false
    }

    private fun openPendingAodModeIfReady() {
        if (!pendingAodModeRequest) return
        val connection = playerConnection ?: return
        pendingAodModeRequest = false
        pendingAodModeJob?.cancel()
        pendingAodModeJob =
            lifecycleScope.launch {
                connection.queueRestoreCompleted.first { it }
                if (hasRestorablePlayback(connection)) {
                    aodModeLaunchRequestCount++
                }
            }
    }

    private fun joinPendingTogetherIfReady() {
        val pending = pendingTogetherJoinLink ?: return
        val connection = playerConnection ?: return
        pendingTogetherJoinLink = null
        lifecycleScope.launch(Dispatchers.IO) {
            val displayName =
                runCatching { dataStore.data.first()[moe.rukamori.archivetune.constants.TogetherDisplayNameKey] }
                    .getOrNull()
                    ?.trim()
                    .orEmpty()
                    .ifBlank { Build.MODEL ?: getString(R.string.app_name) }
            withContext(Dispatchers.Main) {
                connection.service.joinTogether(pending, displayName)
            }
        }
    }

    private fun hasRestorablePlayback(connection: PlayerConnection): Boolean =
        (
            connection.player.currentMediaItem != null ||
                connection.player.mediaItemCount > 0 ||
                connection.mediaMetadata.value != null
        )

    private suspend fun awaitRestorablePlayback(connection: PlayerConnection): Boolean {
        repeat(15) {
            if (hasRestorablePlayback(connection)) return true
            delay(100)
        }

        return hasRestorablePlayback(connection)
    }

    override fun onStart() {
        super.onStart()
        registerAodScreenOffReceiver()
        if (!isMusicServiceBound) {
            isMusicServiceBound =
                bindService(
                    Intent(this, MusicService::class.java),
                    serviceConnection,
                    Context.BIND_AUTO_CREATE,
                )
        }
        playPendingDeepLinkQueueIfReady()
        openPendingAodModeIfReady()
    }

    private fun safeUnbindMusicService() {
        if (!isMusicServiceBound) return
        try {
            unbindService(serviceConnection)
        } catch (e: IllegalArgumentException) {
        } catch (e: Exception) {
            reportException(e)
        } finally {
            isMusicServiceBound = false
        }
    }

    override fun onStop() {
        unregisterAodScreenOffReceiver()
        super.onStop()
    }

    override fun onDestroy() {
        moe.rukamori.archivetune.debug.DebugBridge.stop()
        aodPreferenceReadJob?.cancel()
        aodPreferenceReadJob = null

        val shouldStopOnTaskClear =
            if (!isFinishing) {
                false
            } else {
                dataStore.get(StopMusicOnTaskClearKey, false)
            }

        if (shouldStopOnTaskClear) {
            playerConnection?.service?.stopAndClearPlayback(clearPersistentState = true)
        }
        safeUnbindMusicService()
        playerConnection?.dispose()
        playerConnection = null
        if (shouldStopOnTaskClear) {
            stopService(Intent(this, MusicService::class.java))
        }
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && immersiveStatusBarsHidden) {
            setStatusBarsHidden(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.connectPairingUri()?.let {
            openConnectPairing(it)
            return
        }
        if (::navController.isInitialized) {
            handleIntent(intent, navController)
        } else {
            pendingIntent = intent
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CONNECT_PAIRING_URI, connectPairingRequest?.uri?.toString())
    }

    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pairingUri = intent.connectPairingUri()
        pendingIntent = intent.takeIf { pairingUri == null }
        val pairingUriToOpen =
            if (savedInstanceState == null) {
                pairingUri
            } else {
                savedInstanceState.getString(STATE_CONNECT_PAIRING_URI)?.toUri()
            }
        pairingUriToOpen?.let(::openConnectPairing)

        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_LTR
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val initialLocale =
            if (PreferenceStore.get(UseSystemLanguageKey) ?: false) {
                android.content.res.Resources.getSystem().configuration.locales[0]
            } else {
                Locale.ENGLISH
            }
        setAppLocale(this, initialLocale)

        window.decorView.doOnPreDraw { view ->
            view.post {
                (application as App).startBackgroundWork()
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching {
                        dataStore.data.first().let { prefs ->
                            if (prefs[UseSystemLanguageKey] ?: false) {
                                android.content.res.Resources.getSystem().configuration.locales[0]
                            } else {
                                Locale.ENGLISH
                            }
                        }
                    }.onSuccess { targetLocale ->
                        if (targetLocale != initialLocale) {
                            withContext(Dispatchers.Main) {
                                setAppLocale(this@MainActivity, targetLocale)
                                recreate()
                            }
                        }
                    }
                }
            }
        }

        lifecycleScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[DisableScreenshotKey] ?: false }
                .distinctUntilChanged()
                .collectLatest {
                    withContext(Dispatchers.Main) {
                        if (it) {
                            window.setFlags(
                                WindowManager.LayoutParams.FLAG_SECURE,
                                WindowManager.LayoutParams.FLAG_SECURE,
                            )
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    }
                }
        }

        setContent {
            val gatekeeperViewModel: GatekeeperViewModel = hiltViewModel()
            LaunchedEffect(Unit) {
                gatekeeperViewModel.blockedMessages.collect { message ->
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
            }

            val updateChannel by rememberEnumPreference(UpdateChannelKey, defaultValue = defaultUpdateChannel)
            val updateSettingsFlow = remember(observeUpdateSettings) { observeUpdateSettings() }
            val updateSettings by
                updateSettingsFlow.collectAsStateWithLifecycle(
                    initialValue = null,
                )

            LaunchedEffect(Unit) {
                while (playerConnection == null) {
                    delay(100)
                }
                delay(500)

                try {
                    val redownload = withContext(Dispatchers.IO) {
                        dataStore.data.first()[moe.rukamori.archivetune.constants.RedownloadOnRestoreKey] ?: false
                    }
                    if (redownload) {
                        val downloaded = withContext(Dispatchers.IO) {
                            database.downloadedSongsList()
                        }
                        if (downloaded.isNotEmpty()) {
                            downloaded.forEach { song ->
                                val downloadRequest = androidx.media3.exoplayer.offline.DownloadRequest
                                    .Builder(song.id, song.id.toUri())
                                    .setCustomCacheKey(song.id)
                                    .setData(song.title.toByteArray())
                                    .build()
                                androidx.media3.exoplayer.offline.DownloadService.sendAddDownload(
                                    this@MainActivity,
                                    moe.rukamori.archivetune.playback.ExoDownloadService::class.java,
                                    downloadRequest,
                                    false,
                                )
                            }
                            withContext(Dispatchers.Main) {
                                Toast.makeText(this@MainActivity, "Re-downloading ${downloaded.size} offline songs...", Toast.LENGTH_LONG).show()
                            }
                        }
                        withContext(Dispatchers.IO) {
                            dataStore.edit { prefs ->
                                prefs[moe.rukamori.archivetune.constants.RedownloadOnRestoreKey] = false
                            }
                        }
                    }
                } catch (e: Exception) {
                    moe.rukamori.archivetune.utils.reportException(e)
                }

            }

            LaunchedEffect(
                updateSettings?.automaticChecksEnabled,
                updateSettings?.notificationsEnabled,
                updateChannel,
            ) {
                // [FIX-ZCODE] Fork builds must not offer upstream donor releases (e.g. v15.1.0
                // is older than the fork's v16.0); the automatic update check and its
                // bottom-sheet/notification popup are disabled entirely.
                return@LaunchedEffect
            }

            // Use remembered instances so the same state object is used everywhere
            // (previously retrieving the composition local directly created different
            // instances in different composition scopes which caused the update
            // bottom sheet to not appear and overlay interactions to be blocked).
            val bottomSheetPageState =
                remember {
                    moe.rukamori.archivetune.ui.component
                        .BottomSheetPageState()
                }
            val menuState =
                remember {
                    moe.rukamori.archivetune.ui.component
                        .MenuState()
                }
            val releaseNotesState = remember { mutableStateOf<String?>(null) }
            val updateSheetContent: @Composable ColumnScope.() -> Unit = {
                // receiver: ColumnScope
                Text(
                    text = stringResource(R.string.new_update_available),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(top = 16.dp),
                )

                Spacer(Modifier.height(8.dp))

                androidx.compose.material3.OutlinedButton(
                    onClick = {},
                    contentPadding =
                        androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 5.dp,
                            vertical = 5.dp,
                        ),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = latestVersionName, style = MaterialTheme.typography.labelLarge)
                }

                Spacer(Modifier.height(12.dp))

                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                ) {
                    val notes = releaseNotesState.value
                    if (notes != null && notes.isNotBlank()) {
                        MarkdownText(
                            markdown = notes,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(end = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.release_notes_unavailable),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                androidx.compose.material3.Button(
                    onClick = {
                        bottomSheetPageState.dismiss()
                        this@MainActivity.navController.navigate("settings/update") {
                            launchSingleTop = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(R.string.update_text))
                }
            }

            // fetch release notes and show sheet when a new version is detected
            LaunchedEffect(latestVersionName, latestUpdateChannel, updateChannel) {
                if (
                    BuildConfig.UPDATER_AVAILABLE &&
                    latestUpdateChannel == updateChannel &&
                    latestUpdateChannel != UpdateChannel.CANARY &&
                    Updater.isUpdateAvailable(latestVersionName, BuildConfig.VERSION_NAME)
                ) {
                    val releaseNotesResult =
                        when (latestUpdateChannel) {
                            UpdateChannel.STABLE -> Updater.getLatestReleaseNotes()
                            else -> return@LaunchedEffect
                        }
                    releaseNotesResult
                        .onSuccess {
                            releaseNotesState.value = it
                        }.onFailure {
                            releaseNotesState.value = null
                        }

                    bottomSheetPageState.show(updateSheetContent)
                }
            }

            val themeColorSource by rememberThemeColorSource()
            val customThemeColorValue by rememberPreference(CustomThemeColorKey, defaultValue = "default")
            val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
            val defaultDisableAnimations = remember(this@MainActivity) { applicationContext.isLowRamDevice() }
            val disableAnimationsPref by rememberPreference(
                DisableAnimationsKey,
                defaultValue = defaultDisableAnimations,
            )
            val motionProfile by rememberEnumPreference(MotionProfileKey, MotionProfile.SYSTEM)
            val motionDurationPercent by rememberPreference(MotionDurationPercentKey, 100)
            val motionScreenStyle by rememberEnumPreference(MotionScreenStyleKey, MotionTransitionStyle.DEFAULT)
            val motionMenuStyle by rememberEnumPreference(MotionMenuStyleKey, MotionTransitionStyle.DEFAULT)
            val motionBlur by rememberPreference(MotionBlurEnabledKey, false)
            val motionScreenTransitions by rememberPreference(MotionScreenTransitionsKey, true)
            val motionArtworkTransitions by rememberPreference(MotionArtworkTransitionsKey, true)
            val motionPressFeedback by rememberPreference(MotionPressFeedbackKey, true)
            val motionDecorativeBackground by rememberPreference(MotionDecorativeBackgroundKey, true)
            val systemAnimatorScale = rememberSystemAnimatorScale()
            val motionConfig =
                remember(
                    motionProfile,
                    motionDurationPercent,
                    motionScreenStyle,
                    motionMenuStyle,
                    motionBlur,
                    disableAnimationsPref,
                    systemAnimatorScale,
                    motionScreenTransitions,
                    motionArtworkTransitions,
                    motionPressFeedback,
                    motionDecorativeBackground,
                ) {
                    MotionConfig(
                        profile = motionProfile,
                        durationPercent = motionDurationPercent,
                        screenTransitionStyle = motionScreenStyle,
                        menuTransitionStyle = motionMenuStyle,
                        motionBlurChannel = motionBlur,
                        legacyDisableAnimations = disableAnimationsPref,
                        systemAnimatorScale = systemAnimatorScale,
                        screenTransitionsChannel = motionScreenTransitions,
                        artworkMotionChannel = motionArtworkTransitions,
                        pressFeedbackChannel = motionPressFeedback,
                        decorativeBackgroundChannel = motionDecorativeBackground,
                    )
                }
            val currentMotionConfig = rememberUpdatedState(motionConfig)
            val disableAnimations = !motionConfig.animationsEnabled
            val hapticIntensity by rememberEnumPreference(HapticIntensityKey, HapticIntensity.STANDARD)
            val playerBackgroundMotionPolicy by rememberEnumPreference(
                PlayerBackgroundMotionPolicyKey,
                BackgroundMotionPolicy.RESPECT_POWER_SAVER,
            )
            val fontPreference by rememberEnumPreference(FontPreferenceKey, defaultValue = AppFontPreference.DEFAULT)
            val backAnimationStyle by rememberEnumPreference(
                BackAnimationStyleKey,
                defaultValue = BackAnimationStyle.DEFAULT,
            )
            val customFontUri by rememberPreference(CustomFontUriKey, defaultValue = "")
            val legacyUseSystemFont by rememberPreference(UseSystemFontKey, defaultValue = false)
            val isSystemInDarkTheme = isSystemInDarkTheme()
            val useDarkTheme =
                remember(darkTheme, isSystemInDarkTheme) {
                    if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
                }
            val pureBlackEnabled by rememberPreference(PureBlackKey, defaultValue = false)
            val showConnectInPlayer by rememberPreference(moe.rukamori.archivetune.constants.ShowConnectInPlayerKey, defaultValue = true)
            val pureBlack = pureBlackEnabled && useDarkTheme

            val (customThemeColor, customThemeSeedPalette) =
                remember(customThemeColorValue) {
                    moe.rukamori.archivetune.ui.theme.resolveCustomThemeSelection(customThemeColorValue)
                }

            var themeColor by rememberSaveable(stateSaver = ColorSaver) {
                mutableStateOf(DefaultThemeColor)
            }

            LaunchedEffect(legacyUseSystemFont) {
                if (!legacyUseSystemFont) return@LaunchedEffect
                val preferences = dataStore.data.first()
                if (preferences[FontPreferenceKey] == null) {
                    dataStore.edit { it[FontPreferenceKey] = AppFontPreference.SYSTEM.name }
                }
            }

            suspend fun resolveIdleOrWallpaperColor(source: ThemeColorSource): Color {
                val wallpaperColor =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        null
                    } else {
                        extractWallpaperThemeColor(this@MainActivity).also { extracted ->
                            dataStore.edit { prefs ->
                                prefs[WallpaperExtractionFailedKey] = extracted == null
                            }
                        }
                    }
                val decision =
                    resolveThemeColorDecision(
                        source = source,
                        isAndroidSOrNewer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                        hasPlayingSong = false,
                        extractedSongColorArgb = null,
                        wallpaperColorArgb = wallpaperColor?.toArgb(),
                        customColorArgb = customThemeColor.toArgb(),
                        defaultColorArgb = DefaultThemeColor.toArgb(),
                    )
                return Color(decision.resolvedColorArgb)
            }

            LaunchedEffect(playerConnection, themeColorSource, isSystemInDarkTheme, customThemeColor) {
                when (themeColorSource) {
                    ThemeColorSource.MANUAL -> {
                        val decision =
                            resolveThemeColorDecision(
                                source = ThemeColorSource.MANUAL,
                                isAndroidSOrNewer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                                hasPlayingSong = false,
                                extractedSongColorArgb = null,
                                wallpaperColorArgb = null,
                                customColorArgb = customThemeColor.toArgb(),
                                defaultColorArgb = DefaultThemeColor.toArgb(),
                            )
                        themeColor = Color(decision.resolvedColorArgb)
                        return@LaunchedEffect
                    }

                    ThemeColorSource.WALLPAPER -> {
                        themeColor = resolveIdleOrWallpaperColor(ThemeColorSource.WALLPAPER)
                        return@LaunchedEffect
                    }

                    ThemeColorSource.SONG -> {
                        val connection = playerConnection
                        if (connection == null) {
                            themeColor = resolveIdleOrWallpaperColor(ThemeColorSource.SONG)
                            return@LaunchedEffect
                        }
                        connection.service.currentMediaMetadata.collectLatest { song ->
                            if (song != null) {
                                withContext(Dispatchers.Default) {
                                    val extractedColor =
                                        try {
                                            val result =
                                                imageLoader.execute(
                                                    ImageRequest
                                                        .Builder(this@MainActivity)
                                                        .data(song.thumbnailUrl)
                                                        .allowHardware(false)
                                                        .build(),
                                                )
                                            result.image?.toBitmap()?.extractThemeColor()
                                        } catch (e: Exception) {
                                            null
                                        }
                                    val decision =
                                        resolveThemeColorDecision(
                                            source = ThemeColorSource.SONG,
                                            isAndroidSOrNewer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                                            hasPlayingSong = true,
                                            extractedSongColorArgb = extractedColor?.toArgb(),
                                            wallpaperColorArgb = null,
                                            customColorArgb = customThemeColor.toArgb(),
                                            defaultColorArgb = DefaultThemeColor.toArgb(),
                                        )
                                    withContext(Dispatchers.Main) {
                                        themeColor = Color(decision.resolvedColorArgb)
                                    }
                                }
                            } else {
                                themeColor = resolveIdleOrWallpaperColor(ThemeColorSource.SONG)
                            }
                        }
                    }
                }
            }

            ArchiveTuneTheme(
                darkTheme = useDarkTheme,
                pureBlack = pureBlack,
                themeColor = themeColor,
                seedPalette = if (themeColorSource == ThemeColorSource.MANUAL) customThemeSeedPalette else null,
                disableAnimations = disableAnimations,
                fontPreference = fontPreference,
                customFontUri = customFontUri,
            ) {
                // UI Scale System v16.0-alpha1 - Source: ArchiveTune v18.0 MainActivity.kt:1206-1213
                val (uiScaleRaw) = rememberPreference(UiScaleFactorKey, defaultValue = 1.0f)
                val uiScale = uiScaleRaw.coerceIn(0.85f, 1.30f)
                val baseDensity = androidx.compose.ui.platform.LocalDensity.current
                val scaledDensity = remember(baseDensity, uiScale) {
                    androidx.compose.ui.unit.Density(
                        density = baseDensity.density * uiScale,
                        fontScale = baseDensity.fontScale,
                    )
                }
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides scaledDensity,
                    LocalMotionConfig provides motionConfig,
                    LocalAnimationsDisabled provides disableAnimations,
                    moe.rukamori.archivetune.ui.component.LocalBackAnimationStyle provides backAnimationStyle,
                    LocalHapticIntensity provides hapticIntensity,
                    LocalPlayerBackgroundMotionPolicy provides playerBackgroundMotionPolicy,
                ) {
                val navController = rememberNavController()
                val onboardingViewModel: OnboardingViewModel = hiltViewModel()
                val onboardingState by onboardingViewModel.screenState.collectAsStateWithLifecycle()
                var showOnboardingLogin by rememberSaveable { mutableStateOf(false) }
                val shouldShowOnboarding =
                    when (val state = onboardingState) {
                        OnboardingScreenState.Loading -> true
                        OnboardingScreenState.Empty -> true
                        is OnboardingScreenState.Error -> false
                        is OnboardingScreenState.Success -> state.uiState.shouldShowOnboarding
                    }

                if (showMainConnectSheet) {
                    key(connectPairingRequest) {
                        ConnectDeviceSheet(
                            connectManager = connectManager,
                            initialPairingUri = connectPairingRequest?.pairing,
                            onDismiss = {
                                showMainConnectSheet = false
                                connectPairingRequest = null
                            },
                            onOpenSettings =
                                if (shouldShowOnboarding) {
                                    null
                                } else {
                                    { navController.navigate("settings/connect") }
                                },
                        )
                    }
                }

                if (shouldShowOnboarding) {
                    if (showOnboardingLogin) {
                        CompositionLocalProvider(
                            LocalPlayerAwareWindowInsets provides WindowInsets.systemBars,
                        ) {
                            LoginScreen(
                                navController = navController,
                                onLoginComplete = {
                                    onboardingViewModel.onLoginCompleted()
                                    showOnboardingLogin = false
                                },
                                onNavigateBack = { showOnboardingLogin = false },
                            )
                        }
                    } else {
                        OnboardingRoute(
                            viewModel = onboardingViewModel,
                            onLoginRequested = { showOnboardingLogin = true },
                        )
                    }
                    return@CompositionLocalProvider
                }

                // [FIX-ZCODE] Wave 9: splash constellation (ported from YumaPlayer). The
                // logo vector is sampled in the background; the splash overlay plays on top
                // of the content and reveals it on burst.
                if (savedInstanceState == null) LaunchedEffect(Unit) {
                    val path =
                        withContext(Dispatchers.Default) {
                            moe.rukamori.archivetune.ui.component.splash.SplashVectorLoader
                                .loadPath(this@MainActivity, moe.rukamori.archivetune.R.drawable.about_splash)
                        }
                    moe.rukamori.archivetune.ui.component.splash.SplashSlots.customVectorPath = path
                    moe.rukamori.archivetune.ui.component.splash.SplashSlots.vectorVersion++
                }
                val splashState = rememberAppSplashState(
                    allowSplash = savedInstanceState == null,
                    isReady = true,
                    disableAnimations = disableAnimations,
                    onReadyChange = {},
                )

                val localIsPlaying by (
                    playerConnection?.isPlaying?.collectAsStateWithLifecycle(initialValue = false)
                        ?: remember { mutableStateOf(false) }
                )
                val rootConnectMirrorState =
                    rememberConnectMirrorState(
                        connectManager = connectManager,
                        localIsPlaying = localIsPlaying,
                        enabled = showConnectInPlayer,
                    )
                SideEffect {
                    activeConnectMirrorState = rootConnectMirrorState
                }
                val remoteVolumeHudState by connectManager.remoteVolumeHudState.collectAsStateWithLifecycle()

                Box(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(
                                if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface,
                            )
                            .graphicsLayer { alpha = splashState.contentAlpha },
                ) {
                    val focusManager = LocalFocusManager.current
                    val density = LocalDensity.current
                    val windowsInsets = WindowInsets.systemBars
                    val topInset = with(density) { windowsInsets.getTop(density).toDp() }
                    val bottomInset = with(density) { windowsInsets.getBottom(density).toDp() }
                    val bottomInsetDp = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

                    val isTvDevice = remember { applicationContext.isTvDevice() }
                    val (tabletMode) = rememberPreference(TabletModeEnabledKey, false)
                    val useRail =
                        isTvDevice || tabletMode ||
                            currentWindowAdaptiveInfo()
                                .windowSizeClass
                                .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

                    DisposableEffect(navController) {
                        this@MainActivity.navController = navController
                        moe.rukamori.archivetune.debug.DebugBridge.attach(this@MainActivity, navController, playerConnection)
                        onDispose {}
                    }
                    val coroutineScope = rememberCoroutineScope()
                    val homeViewModel: HomeViewModel = hiltViewModel()
                    val networkBannerViewModel: NetworkBannerViewModel = hiltViewModel()
                    val newsViewModel: NewsViewModel = hiltViewModel()
                    val networkBannerState by networkBannerViewModel.bannerState.collectAsStateWithLifecycle()
                    val latestUnreadNewsTimestamp by newsViewModel.latestUnreadNewsTimestamp.collectAsStateWithLifecycle()
                    val hasUnreadNews = latestUnreadNewsTimestamp != null
                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val (previousTab) = rememberSaveable { mutableStateOf("home") }
                    val currentRoute = navBackStackEntry?.destination?.route
                    val onlineSearchEncodedQuery =
                        navBackStackEntry
                            ?.takeIf {
                                it.destination.route?.startsWith(OnlineSearchResultRoutePrefix) == true
                            }?.arguments
                            ?.getString(OnlineSearchResultArgument)
                    var onlineSearchSort by rememberSaveable { mutableStateOf(OnlineSearchSort.DEFAULT) }
                    val isYearInMusicScreen = currentRoute?.startsWith("year_in_music") == true

                    LaunchedEffect(currentRoute) {
                        when (currentRoute) {
                            "home" -> moe.rukamori.archivetune.ui.mascot.MascotEventBus.emit(moe.rukamori.archivetune.ui.mascot.MascotEvent.NavigatedHome)
                            "search" -> moe.rukamori.archivetune.ui.mascot.MascotEventBus.emit(moe.rukamori.archivetune.ui.mascot.MascotEvent.NavigatedSearch)
                            "library" -> moe.rukamori.archivetune.ui.mascot.MascotEventBus.emit(moe.rukamori.archivetune.ui.mascot.MascotEvent.NavigatedLibrary)
                            "settings" -> moe.rukamori.archivetune.ui.mascot.MascotEventBus.emit(moe.rukamori.archivetune.ui.mascot.MascotEvent.NavigatedSettings)
                            "history" -> moe.rukamori.archivetune.ui.mascot.MascotEventBus.emit(moe.rukamori.archivetune.ui.mascot.MascotEvent.NavigatedHistory)
                        }
                    }

                    val navigationItems =
                        remember(isTvDevice) {
                            if (isTvDevice) Screens.TvMainScreens else Screens.MainScreens
                        }
                    val (savedMiniPlayerAnchor, setSavedMiniPlayerAnchor) =
                        rememberPreference(
                            MiniPlayerLastAnchorKey,
                            defaultValue = COLLAPSED_ANCHOR,
                        )
                    val defaultOpenTab by rememberEnumPreference(DefaultOpenTabKey, NavigationTab.HOME)
                    val pauseSearchHistory by rememberPreference(PauseSearchHistoryKey, defaultValue = false)
                    val tabOpenedFromShortcut =
                        remember {
                            when (intent?.action) {
                                ACTION_LIBRARY -> NavigationTab.LIBRARY
                                ACTION_SEARCH -> NavigationTab.SEARCH
                                else -> null
                            }
                        }
                    val launchMusicRecognitionFromShortcut =
                        remember {
                            intent?.action == ACTION_MUSIC_RECOGNITION
                        }

                    val topLevelScreens =
                        remember(navigationItems) {
                            navigationItems.map(Screens::route) + "settings"
                        }

                    val (query, onQueryChange) =
                        rememberSaveable(stateSaver = TextFieldValue.Saver) {
                            mutableStateOf(TextFieldValue())
                        }

                    var active by rememberSaveable {
                        mutableStateOf(false)
                    }

                    val onActiveChange: (Boolean) -> Unit = { newActive ->
                        active = newActive
                        if (!newActive) {
                            focusManager.clearFocus()
                            if (navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route }) {
                                onQueryChange(TextFieldValue())
                            }
                        }
                    }

                    var searchSource by rememberEnumPreference(SearchSourceKey, SearchSource.ONLINE)
                    // [FIX-ZCODE] Wave 6 (owner request): donor-style search source picker.
                    // searchProvider drives which provider the online search results show;
                    // OnlineSearchResult reads the same preference.
                    var searchProvider by rememberEnumPreference(DefaultSearchSourceKey, SearchProvider.YOUTUBE)

                    val selectSearchSource: (SearchSource, SearchProvider) -> Unit = { scope, provider ->
                        searchSource = scope
                        if (scope == SearchSource.ONLINE) {
                            searchProvider = provider
                        }
                    }

                    val searchBarFocusRequester = remember { FocusRequester() }
                    val tvRailFocusRequester = remember { FocusRequester() }
                    val contentAreaFocusRequester = remember { FocusRequester() }

                    LaunchedEffect(onlineSearchEncodedQuery) {
                        onlineSearchSort = OnlineSearchSort.DEFAULT
                    }

                    val openSearch: () -> Unit = {
                        onActiveChange(true)
                        searchBarFocusRequester.requestFocus()
                    }

                    val onSearch: (String) -> Unit = {
                        if (it.isNotEmpty()) {
                            onActiveChange(false)
                            navController.navigate(onlineSearchResultRoute(it))
                            if (!pauseSearchHistory) {
                                database.query {
                                    insert(SearchHistory(query = it))
                                }
                            }
                        }
                    }

                    var openSearchImmediately: Boolean by remember {
                        mutableStateOf(intent?.action == ACTION_SEARCH)
                    }

                    val shouldShowSearchBar =
                        remember(active, navBackStackEntry) {
                            active ||
                                navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route } ||
                                navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == true
                        }

                    val shouldShowNavigationBar =
                        remember(navBackStackEntry, active) {
                            navBackStackEntry?.destination?.route == null ||
                                navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route } &&
                                !active
                        }

                    val (navHeightMultiplier) = rememberPreference(NavigationBarHeightKey, NAVIGATION_BAR_HEIGHT_DEFAULT)
                    val (frostedNavBar) = rememberPreference(NavigationBarFrostedBlurKey, false)
                    val (tintedNavBar) = rememberPreference(NavigationBarTintFrostedBlurKey, false)
                    val (bitChordNavBar) = rememberPreference(NavigationBarBitchordKey, false)
                    val (glassEnabled) = rememberPreference(LiquidGlassEnabledKey, true)
                    val (glassNavBarEnabled) = rememberPreference(LiquidGlassNavBarEnabledKey, false)
                    val (sukisuNavBarEnabled) = rememberPreference(SukisuLiquidGlassNavBarKey, false)
                    val (glowEnabled) = rememberPreference(NavigationBarGlassGlowKey, true)
                    val (glowIntensity) = rememberPreference(
                        NavigationBarGlassGlowIntensityKey,
                        NAVIGATION_BAR_GLASS_GLOW_INTENSITY_DEFAULT,
                    )
                    val supportsGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    val sukisuNavBar = supportsGlass && glassEnabled && sukisuNavBarEnabled
                    val glassNavBar = supportsGlass && glassEnabled && glassNavBarEnabled
                    val miniPlayerBackground by rememberEnumPreference(MiniPlayerBackgroundStyleKey, MiniPlayerBackgroundStyle.THEME)
                    val navArtworkPreference by rememberEnumPreference(NavigationBarArtworkStyleKey, MiniPlayerBackgroundStyle.THEME)
                    val navArtworkStyle = navArtworkPreference.takeIf {
                        it.usesArtworkPalette && !frostedNavBar && !tintedNavBar && !bitChordNavBar &&
                            !glassNavBarEnabled && !sukisuNavBarEnabled
                    }
                    val compactBackgroundStyle = when {
                        bitChordNavBar -> MiniPlayerBackgroundStyle.BITCHORD
                        sukisuNavBar -> MiniPlayerBackgroundStyle.SUKISU_GLASS
                        glassNavBar -> MiniPlayerBackgroundStyle.LIQUID_GLASS
                        tintedNavBar -> MiniPlayerBackgroundStyle.TINTED
                        frostedNavBar -> MiniPlayerBackgroundStyle.FROSTED
                        else -> navArtworkStyle ?: MiniPlayerBackgroundStyle.THEME
                    }
                    val usesArtworkPalette = miniPlayerBackground.usesArtworkPalette || navArtworkStyle != null
                    val miniPlayerUsesBackdrop = supportsGlass && miniPlayerBackground.needsBackdrop &&
                        (!miniPlayerBackground.supportsGlassGlow || glassEnabled)
                    val palettePlayer = playerConnection
                    val bottomBarMedia = if (palettePlayer != null && (usesArtworkPalette || miniPlayerUsesBackdrop)) {
                        palettePlayer.mediaMetadata.collectAsStateWithLifecycle().value
                    } else {
                        null
                    }
                    val artworkPalette = if (usesArtworkPalette) rememberBottomBarArtworkPalette(bottomBarMedia) else null
                    val floatingBarsBottomPadding = NavigationBarBottomPadding
                    val navVisibleHeight = if (glassNavBar || sukisuNavBar) {
                        SukiSUBarHeight
                    } else {
                        NavigationBarHeight * navHeightMultiplier.coerceIn(0.8f, 1.4f)
                    }
                    val navNeedsBackdrop =
                        !useRail && shouldShowNavigationBar && (glassNavBar || sukisuNavBar || frostedNavBar || bitChordNavBar)
                    val miniPlayerNeedsBackdrop = miniPlayerUsesBackdrop && bottomBarMedia != null
                    val navBackdrop = if (supportsGlass && (navNeedsBackdrop || miniPlayerNeedsBackdrop)) {
                        rememberThrottledBackdrop(if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface)
                    } else {
                        null
                    }
                    val frostedBackdrop = remember(navBackdrop) {
                        navBackdrop?.let { NavigationBarBackdrop(it.graphicsLayer) }
                    }
                    val navGlow = if (glowEnabled) glowIntensity else 0f

                    fun getBottomNavPadding(): Dp =
                        if (shouldShowNavigationBar && !useRail) navVisibleHeight else 0.dp

                    // [FIX-ZCODE] Wave 7 (owner report): Navigation bar settings did nothing — the
                    // compact-behavior preference was never consumed by the UI. Ported from donor 18.0:
                    // ALWAYS_COMPACT collapses immediately, ADAPTIVE collapses on scroll down and
                    // expands on scroll up, ALWAYS_EXPANDED keeps the bar expanded.
                    val navigationBarCompactBehavior by rememberEnumPreference(
                        key = NavigationBarCompactBehaviorKey,
                        defaultValue = NavigationBarCompactBehavior.ADAPTIVE,
                    )

                    var isBottomUiCompact by remember { mutableStateOf(false) }
                    LaunchedEffect(navBackStackEntry?.destination?.route, navigationBarCompactBehavior) {
                        isBottomUiCompact =
                            navigationBarCompactBehavior == NavigationBarCompactBehavior.ALWAYS_COMPACT
                    }
                    val navBarScrollDensity = LocalDensity.current
                    val navBarHideScrollThresholdPx = with(navBarScrollDensity) { 14.dp.toPx() }
                    val navBarScrollHideConnection =
                        remember(navBarHideScrollThresholdPx, navigationBarCompactBehavior, currentRoute) {
                            object : NestedScrollConnection {
                                private var dragDistance = 0f

                                override fun onPostScroll(
                                    consumed: Offset,
                                    available: Offset,
                                    source: NestedScrollSource,
                                ): Offset {
                                    if (source == NestedScrollSource.UserInput &&
                                        navigationBarCompactBehavior == NavigationBarCompactBehavior.ADAPTIVE &&
                                        consumed.y != 0f
                                    ) {
                                        if ((dragDistance < 0f) != (consumed.y < 0f)) dragDistance = 0f
                                        dragDistance += consumed.y
                                        if (kotlin.math.abs(dragDistance) >= navBarHideScrollThresholdPx) {
                                            isBottomUiCompact = dragDistance < 0f
                                            dragDistance = 0f
                                        }
                                    }
                                    return Offset.Zero
                                }

                                override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                                    dragDistance = 0f
                                    return androidx.compose.ui.unit.Velocity.Zero
                                }
                            }
                        }

                    val rawBottomUiCompactFractionState =
                        animateFloatAsState(
                            targetValue = if (isBottomUiCompact) 1f else 0f,
                            animationSpec =
                                if (disableAnimations) {
                                    snap()
                                } else {
                                    motionConfig.navSpring()
                                },
                            label = "bottomUiCompactFraction",
                        )
                    val bottomUiCompactFractionState =
                        remember(rawBottomUiCompactFractionState) {
                            derivedStateOf { rawBottomUiCompactFractionState.value.coerceIn(0f, 1f) }
                        }

                    val compactRouteHasInPageSearch =
                        remember(currentRoute) {
                            compactRouteHasInPageSearch(currentRoute)
                        }

                    val compactSearchCircleVisible =
                        remember(currentRoute) {
                            compactSearchCircleVisible(currentRoute)
                        }

                    val bottomNavigationBarHeightState = animateDpAsState(
                        targetValue = if (shouldShowNavigationBar && !useRail && !isBottomUiCompact) navVisibleHeight else 0.dp,
                        animationSpec = if (disableAnimations) snap() else motionConfig.navSpring(),
                        label = "",
                    )
                    val rawBottomNavigationBarHeight by bottomNavigationBarHeightState
                    val bottomNavigationBarHeight = rawBottomNavigationBarHeight.coerceIn(0.dp, navVisibleHeight)
                    val miniPlayerStyle by rememberEnumPreference(MiniPlayerStyleKey, MiniPlayerStyle.STANDARD)
                    val miniPlayerCollapsedHeight =
                        if (miniPlayerStyle == MiniPlayerStyle.BAR) {
                            MINI_PLAYER_BAR_HEIGHT_DP.dp
                        } else {
                            MiniPlayerHeight
                        }
                    val compactBarGeometry =
                        resolveCompactBottomBarGeometry(
                            bottomInset = bottomInset,
                            shouldShowNavigationBar = shouldShowNavigationBar,
                            useRail = useRail,
                            floatingBarsBottomPadding = floatingBarsBottomPadding,
                            navVisibleHeight = navVisibleHeight,
                            miniPlayerStyle = miniPlayerStyle,
                            miniPlayerCollapsedHeight = miniPlayerCollapsedHeight,
                        )

                    val playerBottomSheetState =
                        rememberBottomSheetState(
                            dismissedBound = 0.dp,
                            collapsedBound =
                                bottomInset +
                                    (if (shouldShowNavigationBar && !useRail) floatingBarsBottomPadding else 0.dp) +
                                    getBottomNavPadding() +
                                    MiniPlayerBottomSpacing +
                                    miniPlayerCollapsedHeight,
                            expandedBound = maxHeight,
                        )
                    val playerBackground by rememberEnumPreference(
                        key = PlayerBackgroundStyleKey,
                        defaultValue = PlayerBackgroundStyle.DEFAULT,
                    )
                    val playerDesignStyle by rememberEnumPreference(
                        key = PlayerDesignStyleKey,
                        defaultValue = PlayerDesignStyle.APPLE_MUSIC,
                    )

                    val aodModeEnabled by remember(playerConnection) {
                        playerConnection?.aodModeEnabled ?: MutableStateFlow(false)
                    }.collectAsStateWithLifecycle()

                    LaunchedEffect(aodModeLaunchRequestCount, playerConnection) {
                        val launchRequestCount = aodModeLaunchRequestCount
                        if (launchRequestCount == 0) return@LaunchedEffect
                        val connection = playerConnection ?: return@LaunchedEffect
                        if (!hasRestorablePlayback(connection)) return@LaunchedEffect
                        if (!playerBottomSheetState.isExpandedOrExpanding) {
                            playerBottomSheetState.expandSoft()
                        }
                        connection.aodModeEnabled.value = true
                        if (aodModeLaunchRequestCount == launchRequestCount) {
                            aodModeLaunchRequestCount = 0
                        }
                    }

                    LaunchedEffect(aodModeEnabled) {
                        val controller = WindowCompat.getInsetsController(window, window.decorView)
                        if (aodModeEnabled) {
                            controller.systemBarsBehavior =
                                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            controller.hide(WindowInsetsCompat.Type.systemBars())
                            @Suppress("DEPRECATION")
                            window.addFlags(
                                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON or
                                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                setShowWhenLocked(true)
                                setTurnScreenOn(true)
                            }
                        } else {
                            controller.show(WindowInsetsCompat.Type.systemBars())
                            controller.systemBarsBehavior =
                                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                            @Suppress("DEPRECATION")
                            window.clearFlags(
                                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON or
                                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                setShowWhenLocked(false)
                                setTurnScreenOn(false)
                            }
                        }
                    }

                    LaunchedEffect(useDarkTheme, playerBottomSheetState.isExpanded, playerBackground, aodModeEnabled) {
                        if (aodModeEnabled) return@LaunchedEffect
                        val isDarkStatusBar =
                            if (playerBottomSheetState.isExpanded &&
                                playerBackground != PlayerBackgroundStyle.DEFAULT
                            ) {
                                true
                            } else {
                                useDarkTheme
                            }
                        setSystemBarAppearance(isDarkStatusBar)
                    }

                    val miniPlayerAnchor by remember(playerBottomSheetState) {
                        derivedStateOf {
                            when {
                                playerBottomSheetState.isExpanded -> EXPANDED_ANCHOR
                                playerBottomSheetState.isDismissed -> DISMISSED_ANCHOR
                                else -> COLLAPSED_ANCHOR
                            }
                        }
                    }

                    var miniPlayerAnchorPersistenceEnabled by remember(playerConnection) {
                        mutableStateOf(false)
                    }

                    LaunchedEffect(miniPlayerAnchor, isYearInMusicScreen, miniPlayerAnchorPersistenceEnabled) {
                        if (!isYearInMusicScreen && miniPlayerAnchorPersistenceEnabled) {
                            setSavedMiniPlayerAnchor(miniPlayerAnchor)
                        }
                    }

                    var yearInMusicSavedPlayerAnchor by rememberSaveable { mutableStateOf(-1) }

                    val (hideStatusBar) = rememberPreference(HideStatusBarKey, false)
                    val shouldHideStatusBars =
                        hideStatusBar || isYearInMusicScreen ||
                            (playerBottomSheetState.isExpandedOrExpanding &&
                                playerDesignStyle == PlayerDesignStyle.V7)

                    LaunchedEffect(shouldHideStatusBars, aodModeEnabled) {
                        if (aodModeEnabled) return@LaunchedEffect
                        setStatusBarsHidden(shouldHideStatusBars)
                    }

                    val currentYearInMusicSheetState = rememberUpdatedState(playerBottomSheetState)
                    LaunchedEffect(isYearInMusicScreen, playerConnection) {
                        val connection = playerConnection ?: return@LaunchedEffect

                        if (isYearInMusicScreen) {
                            val sheet = currentYearInMusicSheetState.value
                            if (yearInMusicSavedPlayerAnchor == -1) {
                                yearInMusicSavedPlayerAnchor =
                                    when {
                                        sheet.isExpanded -> EXPANDED_ANCHOR
                                        sheet.isCollapsed -> COLLAPSED_ANCHOR
                                        sheet.isDismissed -> DISMISSED_ANCHOR
                                        else -> COLLAPSED_ANCHOR
                                    }
                            }

                            if (!sheet.isDismissed) {
                                sheet.dismiss()
                            }
                        } else if (yearInMusicSavedPlayerAnchor != -1) {
                            val anchorToRestore = yearInMusicSavedPlayerAnchor
                            yearInMusicSavedPlayerAnchor = -1

                            val canRestore = awaitRestorablePlayback(connection)
                            val sheet = currentYearInMusicSheetState.value
                            if (!canRestore) {
                                sheet.dismiss()
                            } else {
                                when (anchorToRestore) {
                                    EXPANDED_ANCHOR -> sheet.expandSoft()
                                    COLLAPSED_ANCHOR -> sheet.collapseSoft()
                                    DISMISSED_ANCHOR -> sheet.collapseSoft()
                                    else -> sheet.collapseSoft()
                                }
                            }
                        }
                    }

                    val playerAwareWindowInsets =
                        remember(
                            useRail,
                            bottomInset,
                            navVisibleHeight,
                            miniPlayerCollapsedHeight,
                            shouldShowNavigationBar,
                            playerBottomSheetState.isDismissed,
                        ) {
                            var bottom = bottomInset
                            if (shouldShowNavigationBar && !useRail) {
                                bottom += getBottomNavPadding() + floatingBarsBottomPadding
                            }
                            if (!playerBottomSheetState.isDismissed) {
                                bottom += miniPlayerCollapsedHeight + MiniPlayerBottomSpacing
                            }
                            windowsInsets
                                .only(
                                    (
                                        if (useRail) {
                                            WindowInsetsSides.Right
                                        } else {
                                            WindowInsetsSides.Horizontal
                                        }
                                    ) + WindowInsetsSides.Top,
                                ).add(WindowInsets(top = AppBarHeight, bottom = bottom))
                        }

                    val homeScrollBehavior =
                        appBarScrollBehavior(
                            canScroll = {
                                navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == false &&
                                    navBackStackEntry?.destination?.route != Screens.Library.route &&
                                    !playerBottomSheetState.isExpandedOrExpanding
                            },
                        )
                    val searchScrollBehavior =
                        appBarScrollBehavior(
                            canScroll = {
                                navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == false &&
                                    navBackStackEntry?.destination?.route != Screens.Library.route &&
                                    !playerBottomSheetState.isExpandedOrExpanding
                            },
                        )
                    val libraryScrollBehavior =
                        appBarScrollBehavior(
                            canScroll = {
                                navBackStackEntry?.destination?.route == Screens.Library.route &&
                                    !playerBottomSheetState.isExpandedOrExpanding
                            },
                        )
                    val topAppBarScrollBehavior =
                        appBarScrollBehavior(
                            canScroll = {
                                navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == false &&
                                    navBackStackEntry?.destination?.route != Screens.Library.route &&
                                    !playerBottomSheetState.isExpandedOrExpanding
                            },
                        )

                    val handlePrimaryNavigationClick: (Screens, Boolean) -> Unit = { screen, isSelected ->
                        if (isSelected) {
                            if (screen == Screens.Search) {
                                openSearch()
                                coroutineScope.launch { searchScrollBehavior.state.resetHeightOffset() }
                            } else {
                                navController.currentBackStackEntry?.savedStateHandle?.set("scrollToTop", true)
                                when (screen) {
                                    Screens.Home -> {
                                        coroutineScope.launch { homeScrollBehavior.state.resetHeightOffset() }
                                    }

                                    Screens.Library -> {
                                        coroutineScope.launch { libraryScrollBehavior.state.resetHeightOffset() }
                                    }

                                    else -> {}
                                }
                            }
                        } else {
                            if (navController.currentDestination?.route != screen.route) {
                                navController.navigate(screen.route) {
                                    popUpTo(navController.graph.startDestinationId) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        }
                    }

                    LaunchedEffect(currentRoute, playerBottomSheetState.isExpanded) {
                        if (!playerBottomSheetState.isExpanded) {
                            when (currentRoute) {
                                Screens.Home.route -> {
                                    homeScrollBehavior.state.resetHeightOffset()
                                }

                                Screens.Search.route -> {
                                    searchScrollBehavior.state.resetHeightOffset()
                                }

                                Screens.Library.route -> {
                                    libraryScrollBehavior.state.resetHeightOffset()
                                }

                                else -> {}
                            }
                        }
                    }

                    var previousRoute by rememberSaveable { mutableStateOf<String?>(null) }

                    LaunchedEffect(navBackStackEntry) {
                        val currentRoute = navBackStackEntry?.destination?.route

                        val isEnteringSubScreen =
                            currentRoute != null &&
                                currentRoute !in topLevelScreens &&
                                currentRoute.startsWith(OnlineSearchResultRoutePrefix) != true
                        if (isEnteringSubScreen) {
                            topAppBarScrollBehavior.state.heightOffset = 0f
                            topAppBarScrollBehavior.state.contentOffset = 0f
                        }

                        if (previousRoute != null && previousRoute != currentRoute) {
                            if (menuState.isVisible) {
                                menuState.dismiss()
                            }
                            if (bottomSheetPageState.isVisible) {
                                bottomSheetPageState.dismiss()
                            }
                        }

                        previousRoute = currentRoute

                        if ((
                                currentRoute?.startsWith("artist/") == true ||
                                    currentRoute?.startsWith("album/") == true ||
                                    currentRoute?.startsWith("local_playlist/") == true
                            ) &&
                            playerBottomSheetState.isExpandedOrExpanding
                        ) {
                            playerBottomSheetState.collapseSoft()
                        }

                        if (navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == true) {
                            val searchQuery =
                                decodeOnlineSearchQuery(
                                    navBackStackEntry
                                        ?.arguments
                                        ?.getString(OnlineSearchResultArgument)
                                        .orEmpty(),
                                )
                            onQueryChange(
                                TextFieldValue(
                                    searchQuery,
                                    TextRange(searchQuery.length),
                                ),
                            )
                        } else if (navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route } ||
                            navBackStackEntry?.destination?.route in topLevelScreens
                        ) {
                            onQueryChange(TextFieldValue())
                        }
                    }
                    LaunchedEffect(active) {
                        if (active) {
                            when (currentRoute) {
                                Screens.Home.route -> {
                                    homeScrollBehavior.state.resetHeightOffset()
                                }

                                Screens.Search.route -> {
                                    searchScrollBehavior.state.resetHeightOffset()
                                }

                                Screens.Library.route -> {
                                    libraryScrollBehavior.state.resetHeightOffset()
                                }

                                else -> {}
                            }
                            searchBarFocusRequester.requestFocus()
                        }
                    }

                    LaunchedEffect(isTvDevice, useRail, active, currentRoute, shouldShowNavigationBar) {
                        if (
                            isTvDevice &&
                            useRail &&
                            shouldShowNavigationBar &&
                            !active &&
                            currentRoute in topLevelScreens
                        ) {
                            delay(100)
                            tvRailFocusRequester.requestFocus()
                        }
                    }

                    var restoredMiniPlayerAnchor by remember(playerConnection) { mutableStateOf(false) }

                    val currentPlayerBottomSheetState = rememberUpdatedState(playerBottomSheetState)
                    LaunchedEffect(playerConnection, savedMiniPlayerAnchor, isYearInMusicScreen) {
                        if (restoredMiniPlayerAnchor) return@LaunchedEffect
                        val connection = playerConnection ?: return@LaunchedEffect
                        connection.queueRestoreCompleted.first { it }
                        val canRestore = awaitRestorablePlayback(connection)
                        val sheet = currentPlayerBottomSheetState.value
                        if (!canRestore) {
                            if (!sheet.isDismissed) sheet.dismiss()
                        } else if (!isYearInMusicScreen) {
                            if (savedMiniPlayerAnchor == EXPANDED_ANCHOR) {
                                sheet.expandSoft()
                            } else {
                                sheet.collapseSoft()
                            }
                        }
                        restoredMiniPlayerAnchor = true
                        miniPlayerAnchorPersistenceEnabled = true
                    }

                    val currentIsYearInMusicScreen = rememberUpdatedState(isYearInMusicScreen)

                    DisposableEffect(playerConnection) {
                        val player =
                            playerConnection?.player ?: return@DisposableEffect onDispose { }
                        val listener =
                            object : Player.Listener {
                                private fun collapseDismissedMiniPlayerForActivePlayback() {
                                    if (
                                        player.mediaItemCount > 0 &&
                                        player.currentMediaItem != null &&
                                        player.playWhenReady &&
                                        player.playbackState != Player.STATE_IDLE &&
                                        player.playbackState != Player.STATE_ENDED &&
                                        currentPlayerBottomSheetState.value.isDismissed &&
                                        !currentIsYearInMusicScreen.value
                                    ) {
                                        currentPlayerBottomSheetState.value.collapseSoft()
                                    }
                                }

                                override fun onMediaItemTransition(
                                    mediaItem: MediaItem?,
                                    reason: Int,
                                ) {
                                    collapseDismissedMiniPlayerForActivePlayback()
                                }

                                override fun onTimelineChanged(
                                    timeline: Timeline,
                                    reason: Int,
                                ) {
                                    collapseDismissedMiniPlayerForActivePlayback()
                                }

                                override fun onPlaybackStateChanged(playbackState: Int) {
                                    collapseDismissedMiniPlayerForActivePlayback()
                                }

                                override fun onPlayWhenReadyChanged(
                                    playWhenReady: Boolean,
                                    reason: Int,
                                ) {
                                    collapseDismissedMiniPlayerForActivePlayback()
                                }
                            }
                        player.addListener(listener)
                        onDispose {
                            player.removeListener(listener)
                        }
                    }

                    var shouldShowTopBar by rememberSaveable { mutableStateOf(false) }

                    LaunchedEffect(navBackStackEntry) {
                        shouldShowTopBar =
                            !active && navBackStackEntry?.destination?.route in topLevelScreens &&
                            navBackStackEntry?.destination?.route != "settings"
                    }

                    var sharedSong: SongItem? by remember {
                        mutableStateOf(null)
                    }

                    LaunchedEffect(Unit) {
                        val incomingIntent = pendingIntent
                        pendingIntent = null
                        handleIntent(incomingIntent, navController)
                    }

                    // Developer attribution dialog disabled - kept in Settings -> About
                    var showStarDialog by remember { mutableStateOf(false) }

                    LaunchedEffect(Unit) {
                        // Disabled intrusive star dialog - developer attribution safely in Settings -> About
                        showStarDialog = false

                        kotlinx.coroutines.delay(3000)

                        withContext(Dispatchers.IO) {
                            val current = dataStore[LaunchCountKey] ?: 0
                            val newCount = current + 1
                            dataStore.edit { prefs ->
                                prefs[LaunchCountKey] = newCount
                            }
                        }

                        val shouldShow = false // Disabled

                        if (shouldShow) {
                            var waited = 0L
                            val waitStep = 500L
                            val maxWait = 30_000L
                            while (bottomSheetPageState.isVisible && waited < maxWait) {
                                delay(waitStep)
                                waited += waitStep
                            }
                            showStarDialog = true
                        }
                    }

                    val (onboardingCompleted, onOnboardingCompletedChange) =
                        rememberPreference(OnboardingCompletedKey, defaultValue = false)

                    if (!onboardingCompleted) {
                        OnboardingSetupSheet(
                            onDismissRequest = { onOnboardingCompletedChange(true) },
                        )
                    }

                    if (showStarDialog) {
                        StarDialog(
                            onDismissRequest = { showStarDialog = false },
                            onSupport = {
                                coroutineScope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            dataStore.edit { prefs ->
                                                prefs[HasPressedStarKey] = true
                                                prefs[RemindAfterKey] = Int.MAX_VALUE
                                            }
                                        }
                                    } catch (e: Exception) {
                                        reportException(e)
                                    } finally {
                                        showStarDialog = false
                                    }
                                }
                            },
                            onLater = {
                                coroutineScope.launch {
                                    try {
                                        val launch = withContext(Dispatchers.IO) { dataStore[LaunchCountKey] ?: 0 }
                                        withContext(Dispatchers.IO) {
                                            dataStore.edit { prefs ->
                                                prefs[RemindAfterKey] = launch + 20
                                            }
                                        }
                                    } catch (e: Exception) {
                                        reportException(e)
                                    } finally {
                                        showStarDialog = false
                                    }
                                }
                            },
                        )
                    }

                    val currentTitleRes =
                        remember(navBackStackEntry) {
                            when (navBackStackEntry?.destination?.route) {
                                Screens.Home.route -> R.string.home
                                Screens.Search.route -> R.string.search
                                Screens.Library.route -> R.string.filter_library
                                else -> null
                            }
                        }
                    val haptic = LocalHapticFeedback.current
                    val rootView = LocalView.current
                    val (enableHapticFeedback) = rememberPreference(EnableHapticFeedbackKey, true)
                    val customHaptic =
                        remember(rootView, haptic, enableHapticFeedback, hapticIntensity) {
                            object : HapticFeedback {
                                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                                    val kind =
                                        if (hapticFeedbackType == HapticFeedbackType.LongPress) {
                                            ArchiveTuneHapticKind.LONG_PRESS
                                        } else {
                                            ArchiveTuneHapticKind.SELECTION
                                        }
                                    performArchiveTuneHaptic(
                                        view = rootView,
                                        hapticFeedback = haptic,
                                        intensity = hapticIntensity,
                                        legacyEnabled = enableHapticFeedback,
                                        kind = kind,
                                    )
                                }
                            }
                        }
                    val imeBottomPx = WindowInsets.ime.getBottom(density)
                    val isImeVisible = imeBottomPx > 0

                    CompositionLocalProvider(
                        LocalHapticFeedback provides customHaptic,
                        LocalAnimationsDisabled provides disableAnimations,
                        LocalMotionConfig provides motionConfig,
                        LocalHapticIntensity provides hapticIntensity,
                        LocalPlayerBackgroundMotionPolicy provides playerBackgroundMotionPolicy,
                        LocalBottomBarArtworkPalette provides artworkPalette,
                        LocalNavigationBarBackdrop provides frostedBackdrop,
                        LocalLiquidGlassBackdrop provides navBackdrop,
                        LocalMenuGlassBackdrop provides navBackdrop,
                        LocalBottomUiCompactFraction provides bottomUiCompactFractionState,
                        LocalDatabase provides database,
                        LocalContentColor provides if (pureBlack) Color.White else contentColorFor(MaterialTheme.colorScheme.surface),
                        LocalPlayerConnection provides playerConnection,
                        LocalOpenConnectSheet provides if (showConnectInPlayer) ({ showMainConnectSheet = true }) else null,
                        LocalPlayerAwareWindowInsets provides playerAwareWindowInsets,
                        LocalStableSystemBarsTopPadding provides WindowInsets.systemBars.asPaddingValues().calculateTopPadding(),
                        LocalDownloadUtil provides downloadUtil,
                        LocalShimmerTheme provides ShimmerTheme,
                        LocalSyncUtils provides syncUtils,
                        moe.rukamori.archivetune.ui.component.LocalBottomSheetPageState provides bottomSheetPageState,
                        moe.rukamori.archivetune.ui.component.LocalMenuState provides menuState,
                        moe.rukamori.archivetune.ui.component.LocalBackAnimationStyle provides backAnimationStyle,
                        moe.rukamori.archivetune.ui.player.LocalRootOverlayActive provides (
                            menuState.isVisible ||
                                menuState.dialogContent != null ||
                                bottomSheetPageState.isVisible ||
                                bottomSheetPageState.contentOnScreen ||
                                sharedSong != null
                            ),
                    ) {
                        Row {
                            AnimatedVisibility(
                                visible =
                                    useRail &&
                                        shouldShowNavigationBar &&
                                        (isTvDevice || !playerBottomSheetState.isExpandedOrExpanding),
                                enter = fadeIn(animationSpec = tween(durationMillis = if (disableAnimations) 0 else 150)),
                                exit = fadeOut(animationSpec = tween(durationMillis = if (disableAnimations) 0 else 100)),
                            ) {
                                if (isTvDevice) {
                                    TvNavigationRail(
                                        items = navigationItems,
                                        selectedItemRoute =
                                            if (active) {
                                                Screens.Search.route
                                            } else {
                                                currentRoute
                                            },
                                        modifier = Modifier,
                                        firstItemFocusRequester = tvRailFocusRequester,
                                        contentFocusRequester =
                                            if (active ||
                                                navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == true
                                            ) {
                                                searchBarFocusRequester
                                            } else {
                                                contentAreaFocusRequester
                                            },
                                        onItemClick = { screen ->
                                            val wasPlayerActive = playerBottomSheetState.isExpandedOrExpanding
                                            if (wasPlayerActive) {
                                                playerBottomSheetState.collapse(if (disableAnimations) snap() else spring())
                                            }
                                            val isSelected =
                                                navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true
                                            if (wasPlayerActive && isSelected) {
                                                return@TvNavigationRail
                                            }
                                            handlePrimaryNavigationClick(screen, isSelected)
                                        },
                                    )
                                } else {
                                    NavigationRail(
                                        containerColor = if (pureBlack) Color.Black else MaterialTheme.colorScheme.surfaceContainer,
                                        contentColor = if (pureBlack) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        header = { Spacer(Modifier.height(24.dp)) },
                                    ) {
                                        navigationItems.fastForEach { screen ->
                                            val isSelected =
                                                navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true

                                            NavigationRailItem(
                                                selected = isSelected,
                                                icon = {
                                                    Icon(
                                                        painter =
                                                            painterResource(
                                                                id = if (isSelected) screen.iconIdActive else screen.iconIdInactive,
                                                            ),
                                                        contentDescription = null,
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = stringResource(screen.titleId),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                                onClick = {
                                                    val wasPlayerActive = playerBottomSheetState.isExpanded

                                                    if (wasPlayerActive) {
                                                        playerBottomSheetState.collapse(if (disableAnimations) snap() else spring())
                                                    }

                                                    if (wasPlayerActive && isSelected) return@NavigationRailItem
                                                    handlePrimaryNavigationClick(screen, isSelected)
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            Scaffold(
                                topBar = {
                                    if (shouldShowTopBar) {
                                        val shouldUseFloatingTopBar =
                                            remember(navBackStackEntry) {
                                                navBackStackEntry?.destination?.route == Screens.Home.route ||
                                                    navBackStackEntry?.destination?.route == Screens.Search.route ||
                                                    navBackStackEntry?.destination?.route == Screens.Library.route
                                            }
                                        val shouldShowBlurBackground =
                                            remember(navBackStackEntry) {
                                                shouldUseFloatingTopBar
                                            }

                                        val surfaceColor = MaterialTheme.colorScheme.surface
                                        val currentScrollBehavior =
                                            when (navBackStackEntry?.destination?.route) {
                                                Screens.Home.route -> homeScrollBehavior

                                                Screens.Search.route -> searchScrollBehavior

                                                Screens.Library.route -> libraryScrollBehavior

                                                else -> topAppBarScrollBehavior
                                            }
                                        val isLibraryRoute = navBackStackEntry?.destination?.route == Screens.Library.route

                                        // Rigid slide (Step 3): the header translates as a block via
                                        // Modifier.offset while the M3 TopAppBar itself gets
                                        // scrollBehavior = null (below), so it never collapses or
                                        // double-renders. The floating behavior only listens to
                                        // scroll (non-consuming) and updates heightOffset.
                                        //
                                        // heightOffsetLimit must be set from the measured header
                                        // height. The header Box is a single shared shell composable
                                        // whose size is identical for Home/Search, so onSizeChanged
                                        // fires only once (size doesn't change on tab switch).
                                        // Therefore: measure once here, then apply the limit to the
                                        // CURRENT route's state via LaunchedEffect so every route gets
                                        // its limit on entry (not just the first-measured one).
                                        var headerHeightPx by remember { mutableStateOf(0) }
                                        val libraryChipHeightPx = with(LocalDensity.current) { LibraryHeaderContentPadding.toPx() }
                                        LaunchedEffect(currentScrollBehavior, headerHeightPx, libraryChipHeightPx) {
                                            if (headerHeightPx > 0) {
                                                val limit = -(headerHeightPx + if (isLibraryRoute) libraryChipHeightPx else 0f)
                                                val state = currentScrollBehavior.state
                                                if (state.heightOffsetLimit != limit) {
                                                    state.heightOffsetLimit = limit
                                                    state.heightOffset = state.heightOffset.coerceIn(limit, 0f)
                                                }
                                            }
                                        }

                                        Box(
                                            modifier =
                                                Modifier
                                                    .onSizeChanged { size ->
                                                        if (size.height > 0) headerHeightPx = size.height
                                                    }.offset {
                                                        IntOffset(
                                                            x = 0,
                                                            y =
                                                                currentScrollBehavior.state.heightOffset.roundToInt(),
                                                        )
                                                    },
                                        ) {
                                            // Gradient shadow background. It lives inside the
                                            // translating Box (which moves by the full heightOffset,
                                            // so the TopAppBar fully hides), but a counter-offset
                                            // clamps the gradient's net translation to [-appBarHeight, 0]
                                            // so it parks with its top band over the status bar instead
                                            // of sliding fully off â€” a legibility scrim once the header
                                            // is hidden.
                                            if (shouldShowBlurBackground) {
                                                val appBarHeightPx = with(LocalDensity.current) { AppBarHeight.toPx() }
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .offset {
                                                                val raw = currentScrollBehavior.state.heightOffset
                                                                val clamped = raw.coerceAtLeast(-appBarHeightPx)
                                                                IntOffset(x = 0, y = (clamped - raw).roundToInt())
                                                            }.fillMaxWidth()
                                                            .height(
                                                                AppBarHeight +
                                                                    with(LocalDensity.current) {
                                                                        WindowInsets.systemBars.getTop(LocalDensity.current).toDp()
                                                                    },
                                                            ).background(
                                                                Brush.verticalGradient(
                                                                    colors =
                                                                        listOf(
                                                                            surfaceColor.copy(alpha = 0.95f),
                                                                            surfaceColor.copy(alpha = 0.85f),
                                                                            surfaceColor.copy(alpha = 0.6f),
                                                                            Color.Transparent,
                                                                        ),
                                                                ),
                                                            ),
                                                )
                                            }

                                            // Clip only the moving controls. The scrim still covers the system icons.
                                            val safeTop = WindowInsets.safeDrawing.getTop(LocalDensity.current)
                                            TopAppBar(
                                                modifier = if (shouldUseFloatingTopBar) {
                                                    Modifier.drawWithContent {
                                                        val top = safeTop - currentScrollBehavior.state.heightOffset.roundToInt()
                                                        if (top < size.height) {
                                                            clipRect(top = top.toFloat()) { this@drawWithContent.drawContent() }
                                                        }
                                                    }
                                                } else Modifier,
                                                windowInsets =
                                                    WindowInsets.safeDrawing.only(
                                                        (
                                                            if (useRail) {
                                                                WindowInsetsSides.Right
                                                            } else {
                                                                WindowInsetsSides.Horizontal
                                                            }
                                                        ) + WindowInsetsSides.Top,
                                                    ),
                                                title = {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        // app icon
                                                        Icon(
                                                            painter = painterResource(R.drawable.about_appbar),
                                                            contentDescription = null,
                                                            modifier =
                                                                Modifier
                                                                    .size(28.dp)
                                                                    .padding(end = 3.dp),
                                                        )
                                                        Text(
                                                            text = stringResource(R.string.app_brand_name),
                                                            style =
                                                                MaterialTheme.typography.titleLarge.copy(
                                                                    fontSize = 20.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                ),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                },
                                                actions = {
                                                    if (showConnectInPlayer) {
                                                        ConnectStatusIconButton(
                                                            connectManager = connectManager,
                                                            onClick = { showMainConnectSheet = true },
                                                            modifier = Modifier.width(44.dp),
                                                        )
                                                    }
                                                    TranslucentTopAppBarIconButton(
                                                        onClick = { navController.navigate("history") },
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(R.drawable.history),
                                                            contentDescription = stringResource(R.string.history),
                                                        )
                                                    }
                                                    TranslucentTopAppBarIconButton(
                                                        onClick = { navController.navigate("new_release") },
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(R.drawable.new_release),
                                                            contentDescription = stringResource(R.string.new_release_albums),
                                                        )
                                                    }
                                                    TranslucentTopAppBarIconButton(
                                                        onClick = { navController.navigate("settings") },
                                                    ) {
                                                        BadgedBox(badge = {
                                                            if (
                                                                BuildConfig.UPDATER_AVAILABLE &&
                                                                latestUpdateChannel == updateChannel &&
                                                                latestUpdateChannel != UpdateChannel.CANARY &&
                                                                Updater.isUpdateAvailable(latestVersionName, BuildConfig.VERSION_NAME)
                                                            ) {
                                                                Badge()
                                                            }
                                                        }) {
                                                            Icon(
                                                                painter = painterResource(R.drawable.settings),
                                                                contentDescription = stringResource(R.string.settings),
                                                                modifier = Modifier.size(24.dp),
                                                            )
                                                        }
                                                    }
                                                },
                                                scrollBehavior =
                                                    if (shouldUseFloatingTopBar) {
                                                        null
                                                    } else {
                                                        topAppBarScrollBehavior
                                                    },
                                                colors =
                                                    TopAppBarDefaults.topAppBarColors(
                                                        containerColor =
                                                            if (shouldUseFloatingTopBar) {
                                                                Color.Transparent
                                                            } else if (pureBlack) {
                                                                Color.Black
                                                            } else {
                                                                MaterialTheme.colorScheme.surface
                                                            },
                                                        scrolledContainerColor =
                                                            if (shouldUseFloatingTopBar) {
                                                                Color.Transparent
                                                            } else if (pureBlack) {
                                                                Color.Black
                                                            } else {
                                                                MaterialTheme.colorScheme.surface
                                                            },
                                                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                                                        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    ),
                                            )
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible =
                                            active ||
                                                navBackStackEntry?.destination?.route?.startsWith(OnlineSearchResultRoutePrefix) == true,
                                        enter = fadeIn(animationSpec = tween(durationMillis = if (disableAnimations) 0 else 300)),
                                        exit = fadeOut(animationSpec = tween(durationMillis = if (disableAnimations) 0 else 200)),
                                    ) {
                                        TopSearch(
                                            query = query,
                                            onQueryChange = onQueryChange,
                                            onSearch = onSearch,
                                            active = active,
                                            onActiveChange = onActiveChange,
                                            placeholder = {
                                                Text(
                                                    text =
                                                        stringResource(
                                                            when (searchSource) {
                                                                SearchSource.LOCAL -> R.string.search_library
                                                                SearchSource.ONLINE ->
                                                                    when (searchProvider) {
                                                                        SearchProvider.SPOTIFY -> R.string.search_source_spotify
                                                                        SearchProvider.APPLE_MUSIC -> R.string.search_source_apple_music
                                                                        SearchProvider.SOUNDCLOUD -> R.string.search_source_soundcloud
                                                                        else -> R.string.search_yt_music
                                                                    }
                                                            },
                                                        ),
                                                )
                                            },
                                            leadingIcon = {
                                                IconButton(
                                                    onClick = {
                                                        when {
                                                            active -> {
                                                                onActiveChange(false)
                                                            }

                                                            !navigationItems.fastAny {
                                                                it.route == navBackStackEntry?.destination?.route
                                                            } -> {
                                                                navController.navigateUp()
                                                            }

                                                            else -> {
                                                                onActiveChange(true)
                                                            }
                                                        }
                                                    },
                                                    onLongClick = {
                                                        when {
                                                            active -> {}

                                                            !navigationItems.fastAny {
                                                                it.route == navBackStackEntry?.destination?.route
                                                            } -> {
                                                                navController.backToMain()
                                                            }

                                                            else -> {}
                                                        }
                                                    },
                                                ) {
                                                    Icon(
                                                        painterResource(
                                                            if (active ||
                                                                !navigationItems.fastAny {
                                                                    it.route == navBackStackEntry?.destination?.route
                                                                }
                                                            ) {
                                                                R.drawable.arrow_back
                                                            } else {
                                                                R.drawable.search
                                                            },
                                                        ),
                                                        contentDescription = null,
                                                    )
                                                }
                                            },
                                            trailingIcon = {
                                                Row {
                                                    if (active) {
                                                        if (query.text.isNotEmpty()) {
                                                            IconButton(
                                                                onClick = {
                                                                    onQueryChange(
                                                                        TextFieldValue(
                                                                            "",
                                                                        ),
                                                                    )
                                                                },
                                                            ) {
                                                                Icon(
                                                                    painter = painterResource(R.drawable.close),
                                                                    contentDescription = null,
                                                                )
                                                            }
                                                        }
                                                        // [FIX-ZCODE] Wave 6: donor-style dropdown picker
                                                        // (YouTube Music / Spotify / Apple Music / SoundCloud / library)
                                                        // replaces the old LOCAL <-> ONLINE toggle icon.
                                                        SearchSourcePicker(
                                                            currentScope = searchSource,
                                                            currentProvider = searchProvider,
                                                            onSelection = selectSearchSource,
                                                        )
                                                    } else if (currentRoute?.startsWith(OnlineSearchResultRoutePrefix) == true) {
                                                        OnlineSearchSortMenu(
                                                            selectedSort = onlineSearchSort,
                                                            onSortSelected = { onlineSearchSort = it },
                                                        )
                                                    }
                                                }
                                            },
                                            modifier =
                                                Modifier
                                                    .focusRequester(searchBarFocusRequester)
                                                    .let { with(this@BoxWithConstraints) { it.align(Alignment.TopCenter) } },
                                            focusRequester = searchBarFocusRequester,
                                            leftFocusRequester = tvRailFocusRequester,
                                            colors =
                                                if (pureBlack && active) {
                                                    SearchBarDefaults.colors(
                                                        containerColor = Color.Black,
                                                        dividerColor = Color.DarkGray,
                                                        inputFieldColors =
                                                            TextFieldDefaults.colors(
                                                                focusedTextColor = Color.White,
                                                                unfocusedTextColor = Color.Gray,
                                                                focusedContainerColor = Color.Transparent,
                                                                unfocusedContainerColor = Color.Transparent,
                                                                cursorColor = Color.White,
                                                                focusedIndicatorColor = Color.Transparent,
                                                                unfocusedIndicatorColor = Color.Transparent,
                                                            ),
                                                    )
                                                } else {
                                                    SearchBarDefaults.colors(
                                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                                    )
                                                },
                                        ) {
                                            Crossfade(
                                                targetState = searchSource,
                                                animationSpec = tween(durationMillis = if (disableAnimations) 0 else 260),
                                                label = "",
                                                modifier =
                                                    Modifier
                                                        .fillMaxSize()
                                                        .imePadding()
                                                        .padding(
                                                            bottom =
                                                                if (!playerBottomSheetState.isDismissed && !isImeVisible) {
                                                                    miniPlayerCollapsedHeight
                                                                } else {
                                                                    0.dp
                                                                },
                                                        ).navigationBarsPadding(),
                                            ) { searchSource ->
                                                when (searchSource) {
                                                    SearchSource.LOCAL -> {
                                                        LocalSearchScreen(
                                                            query = query.text,
                                                            navController = navController,
                                                            onDismiss = { onActiveChange(false) },
                                                            pureBlack = pureBlack,
                                                        )
                                                    }

                                                    SearchSource.ONLINE -> {
                                                        OnlineSearchScreen(
                                                            query = query.text,
                                                            onQueryChange = onQueryChange,
                                                            navController = navController,
                                                            onSearch = {
                                                                navController.navigate(onlineSearchResultRoute(it))
                                                                if (!pauseSearchHistory) {
                                                                    database.query {
                                                                        insert(SearchHistory(query = it))
                                                                    }
                                                                }
                                                            },
                                                            onDismiss = { onActiveChange(false) },
                                                            pureBlack = pureBlack,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                bottomBar = {
                                    val hideCollapsedBottomChromeForIme =
                                        isImeVisible && !playerBottomSheetState.isExpandedOrExpanding
                                    val playerBackController = remember { PlayerBackController() }
                                    Box(
                                        modifier =
                                            Modifier.graphicsLayer {
                                                if (hideCollapsedBottomChromeForIme) {
                                                    alpha = 0f
                                                    translationY = 600f
                                                }
                                            },
                                    ) {
                                        val navigationProximityProvider: () -> Float =
                                            remember(playerBottomSheetState, bottomNavigationBarHeightState, navVisibleHeight, miniPlayerCollapsedHeight) {
                                                {
                                                    val safeNavHeight =
                                                        bottomNavigationBarHeightState.value.coerceIn(0.dp, navVisibleHeight)
                                                    val navRatio =
                                                        (safeNavHeight / navVisibleHeight).coerceIn(0f, 1f)
                                                    val isNavTransitioning =
                                                        safeNavHeight > 0.dp &&
                                                            safeNavHeight < navVisibleHeight
                                                    val morphThreshold = miniPlayerCollapsedHeight + MiniPlayerBottomSpacing
                                                    val swipeDeviation =
                                                        if (isNavTransitioning && playerBottomSheetState.targetAnchor == COLLAPSED_ANCHOR) {
                                                            0.dp
                                                        } else {
                                                            playerBottomSheetState.value.let { v ->
                                                                if (v < playerBottomSheetState.collapsedBound) {
                                                                    playerBottomSheetState.collapsedBound - v
                                                                } else {
                                                                    v - playerBottomSheetState.collapsedBound
                                                                }
                                                            }
                                                        }
                                                    val sheetPresence = (1f - (swipeDeviation / morphThreshold)).coerceIn(0f, 1f)
                                                    navRatio * sheetPresence
                                                }
                                            }

                                        BottomSheetPlayer(
                                            state = playerBottomSheetState,
                                            navController = navController,
                                            pureBlack = pureBlack,
                                            navigationProximityProvider = navigationProximityProvider,
                                            compactFractionState = bottomUiCompactFractionState,
                                            compactHorizontalPadding = CompactEdgePadding,
                                            compactReserveEndControl = compactSearchCircleVisible,
                                            backController = playerBackController,
                                            navbarHiddenOffset = {
                                                if (shouldShowNavigationBar && !useRail) {
                                                    val hideFraction =
                                                        (
                                                            1f -
                                                                (
                                                                    bottomNavigationBarHeight.coerceIn(0.dp, navVisibleHeight) /
                                                                        navVisibleHeight
                                                                    )
                                                            ).coerceIn(0f, 1f)

                                                    with(navBarScrollDensity) {
                                                        (
                                                            playerBottomSheetState.collapsedBound -
                                                                compactBarGeometry.compactSheetTopFromBottom
                                                        ).toPx() * hideFraction
                                                    }
                                                } else {
                                                    0f
                                                }
                                            },
                                        )

                                        if (useRail) return@Box

                                        val navSlideDistance =
                                            bottomInset + floatingBarsBottomPadding + navVisibleHeight

                                        Box(
                                            modifier =
                                                Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .height(navSlideDistance)
                                                    .graphicsLayer {
                                                        val safeCompactFraction =
                                                            bottomUiCompactFractionState.value.coerceIn(0f, 1f)
                                                        alpha = (1f - safeCompactFraction * 0.9f).coerceIn(0f, 1f)
                                                    }
                                                    .offset {
                                                        val clampedNavHeight =
                                                            bottomNavigationBarHeight.coerceIn(0.dp, navVisibleHeight)
                                                        if (clampedNavHeight <= 0.dp) {
                                                            IntOffset(
                                                                x = 0,
                                                                y = navSlideDistance.roundToPx(),
                                                            )
                                                        } else {
                                                            val slideOffset =
                                                                navSlideDistance *
                                                                    playerBottomSheetState.progress.coerceIn(
                                                                        0f,
                                                                        1f,
                                                                    )
                                                            val hideOffset =
                                                                navSlideDistance *
                                                                    (
                                                                        1f -
                                                                            (clampedNavHeight / navVisibleHeight).coerceIn(0f, 1f)
                                                                        )
                                                            IntOffset(
                                                                x = 0,
                                                                y = (slideOffset + hideOffset).roundToPx(),
                                                            )
                                                        }
                                                    },
                                        ) {
                                            val toolbarModifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(
                                                    start = NavigationBarHorizontalPadding,
                                                    end = NavigationBarHorizontalPadding,
                                                    bottom = bottomInset + floatingBarsBottomPadding,
                                                ).height(navVisibleHeight)
                                            val isSelected: (Screens) -> Boolean = { screen ->
                                                navBackStackEntry?.destination?.hierarchy?.any { it.route == screen.route } == true
                                            }
                                            val onToolbarClick: (Screens, Boolean) -> Unit = { screen, selected ->
                                                val wasPlayerActive = playerBottomSheetState.isExpandedOrExpanding
                                                if (wasPlayerActive) {
                                                    playerBottomSheetState.collapse(if (disableAnimations) snap() else spring())
                                                }
                                                if (!wasPlayerActive || !selected) handlePrimaryNavigationClick(screen, selected)
                                            }
                                            when {
                                                bitChordNavBar -> BitChordNavBar(
                                                    barHeight = navVisibleHeight,
                                                    selectedRoute = navigationItems.firstOrNull(isSelected)?.route,
                                                    onRouteSelected = { route ->
                                                        navigationItems.firstOrNull { it.route == route }?.let { screen ->
                                                            onToolbarClick(screen, isSelected(screen))
                                                        }
                                                    },
                                                    itemCount = navigationItems.size,
                                                    itemRoute = { navigationItems[it].route },
                                                    itemLabel = { stringResource(navigationItems[it].titleId) },
                                                    itemIcon = { ImageVector.vectorResource(navigationItems[it].iconIdInactive) },
                                                    modifier = toolbarModifier,
                                                    frostedBackdrop = frostedBackdrop,
                                                )
                                                sukisuNavBar -> SukisuLiquidNavBar(
                                                    items = navigationItems,
                                                    modifier = toolbarModifier,
                                                    backdrop = navBackdrop,
                                                    glowStrength = navGlow,
                                                    isSelected = isSelected,
                                                    onItemClick = onToolbarClick,
                                                )
                                                else -> FloatingNavigationToolbar(
                                                    items = navigationItems,
                                                    pureBlack = pureBlack,
                                                    modifier = toolbarModifier,
                                                    frostedBlur = frostedNavBar,
                                                    tintFrostedBlur = tintedNavBar,
                                                    artworkStyle = navArtworkStyle,
                                                    frostedBackdrop = frostedBackdrop,
                                                    liquidGlass = glassNavBar,
                                                    liquidGlassBackdrop = navBackdrop,
                                                    glowStrength = if (glassNavBar) navGlow else 0f,
                                                    isSelected = isSelected,
                                                    onItemClick = onToolbarClick,
                                                    onSearchItemDoubleClick = {
                                                        searchSource = SearchSource.ONLINE
                                                        openSearch()
                                                    },
                                                )
                                            }
                                        }

                                        // [FIX-ZCODE] Wave 7: compact circle row shown while the navbar is collapsed
                                        if (
                                            shouldShowNavigationBar ||
                                            !playerBottomSheetState.isDismissed ||
                                            bottomUiCompactFractionState.value.coerceIn(0f, 1f) > 0.01f
                                        ) {
                                            val compactRowVisible by remember(playerBottomSheetState, bottomUiCompactFractionState) {
                                                derivedStateOf {
                                                    bottomUiCompactFractionState.value.coerceIn(0f, 1f) *
                                                        (1f - playerBottomSheetState.progress.coerceIn(0f, 1f)) > 0.01f
                                                }
                                            }
                                            if (compactRowVisible) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .align(Alignment.BottomCenter)
                                                            .fillMaxWidth()
                                                            .padding(horizontal = CompactEdgePadding)
                                                            .padding(bottom = compactBarGeometry.controlsBottomPadding)
                                                            .height(CompactControlSize)
                                                            .graphicsLayer {
                                                                val slideDistancePx =
                                                                    (bottomInset + floatingBarsBottomPadding + navVisibleHeight + 8.dp).toPx()
                                                                val compactRowAlpha =
                                                                    (
                                                                        bottomUiCompactFractionState.value.coerceIn(0f, 1f) *
                                                                            (1f - playerBottomSheetState.progress.coerceIn(0f, 1f))
                                                                        ).coerceIn(0f, 1f)
                                                                translationY =
                                                                    (1f - compactRowAlpha) * slideDistancePx
                                                            },
                                                ) {
                                                    val leftCircleTarget = compactLeftCircleTarget(currentRoute)
                                                    CompactControlCircle(
                                                        iconRes = leftCircleTarget.iconIdActive,
                                                        contentDescription = stringResource(leftCircleTarget.titleId),
                                                        onClick = {
                                                            navController.navigateFromCompactCircle(leftCircleTarget.route)
                                                        },
                                                        backgroundStyle = compactBackgroundStyle,
                                                        glowStrength = if (glassNavBar || sukisuNavBar) navGlow else 0f,
                                                        modifier = Modifier.align(Alignment.CenterStart),
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )

                                                    if (compactSearchCircleVisible) {
                                                        CompactControlCircle(
                                                            iconRes = Screens.Search.iconIdInactive,
                                                            contentDescription = stringResource(Screens.Search.titleId),
                                                            onClick = {
                                                                val isOnSearchDestination =
                                                                    navBackStackEntry?.destination?.hierarchy
                                                                        ?.any { it.route == Screens.Search.route } == true
                                                                when {
                                                                    compactRouteHasInPageSearch -> {
                                                                        navController.currentBackStackEntry
                                                                            ?.savedStateHandle
                                                                            ?.set("openSearch", true)
                                                                    }
                                                                    isOnSearchDestination -> {
                                                                        handlePrimaryNavigationClick(Screens.Search, true)
                                                                    }
                                                                    else -> {
                                                                        navController.navigateFromCompactCircle(Screens.Search.route)
                                                                    }
                                                                }
                                                            },
                                                            backgroundStyle = compactBackgroundStyle,
                                                            glowStrength = if (glassNavBar || sukisuNavBar) navGlow else 0f,
                                                            modifier = Modifier.align(Alignment.CenterEnd),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        val connectStatusMain by connectManager.connectionStatus.collectAsStateWithLifecycle()
                                        val connectPeers by connectManager.peers.collectAsStateWithLifecycle()
                                        val isRemoteConnectBannerActive =
                                            connectStatusMain == ConnectConnectionStatus.CONNECTED &&
                                                connectPeers.activeDeviceId != connectManager.localDeviceId &&
                                                connectPeers.states.containsKey(connectPeers.activeDeviceId)
                                        val showPersistentConnectDock =
                                            showConnectInPlayer &&
                                                shouldShowNavigationBar &&
                                                !isTvDevice &&
                                                !playerBottomSheetState.isExpandedOrExpanding &&
                                                playerBottomSheetState.isDismissed &&
                                                isRemoteConnectBannerActive &&
                                                navBackStackEntry?.destination?.route != Screens.Home.route
                                        val connectDockBottomPadding =
                                            bottomInset +
                                                floatingBarsBottomPadding +
                                                navVisibleHeight +
                                                12.dp +
                                                if (!playerBottomSheetState.isDismissed) {
                                                    miniPlayerCollapsedHeight + MiniPlayerBottomSpacing
                                                } else {
                                                    0.dp
                                                }
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = showPersistentConnectDock,
                                            enter = fadeIn(tween(180)),
                                            exit = fadeOut(tween(150)),
                                            modifier =
                                                Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(
                                                        start = NavigationBarHorizontalPadding,
                                                        end = NavigationBarHorizontalPadding,
                                                        bottom = connectDockBottomPadding,
                                                    ),
                                        ) {
                                            ConnectRemoteControlBanner(
                                                connectManager = connectManager,
                                                onOpenSheet = { showMainConnectSheet = true },
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                NavHost(
                                    navController = navController,
                                    startDestination =
                                        if (launchMusicRecognitionFromShortcut) {
                                            MusicRecognitionRoute
                                        } else {
                                            when (tabOpenedFromShortcut ?: defaultOpenTab) {
                                                NavigationTab.HOME -> Screens.Home.route
                                                NavigationTab.LIBRARY -> Screens.Library.route
                                                else -> Screens.Home.route
                                            }
                                        },
                                    enterTransition = {
                                        val tabDuration = motionConfig.tabTransitionDurationMs()
                                        val subDuration = motionConfig.subScreenTransitionDurationMs()
                                        val initialTabIndex = navigationItems.indexOfFirst { it.route == initialState.destination.route }
                                        val targetTabIndex = navigationItems.indexOfFirst { it.route == targetState.destination.route }
                                        when {
                                            disableAnimations || !motionConfig.screenTransitionsEnabled ->
                                                fadeIn(tween(0))
                                            motionConfig.screenTransitionStyle != MotionTransitionStyle.DEFAULT -> {
                                                val changesTabs = initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex
                                                val direction = if (changesTabs) targetTabIndex.compareTo(initialTabIndex) else 1
                                                motionConfig.screenEnter(direction, if (changesTabs) tabDuration else subDuration)
                                            }
                                            initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex -> {
                                                val dir = if (targetTabIndex > initialTabIndex) 1 else -1
                                                slideInHorizontally(
                                                    animationSpec = tween(tabDuration, easing = FastOutSlowInEasing),
                                                    initialOffsetX = { (it * 0.16f).roundToInt() * dir },
                                                ) + fadeIn(tween(tabDuration, easing = FastOutSlowInEasing))
                                            }
                                            backAnimationStyle == BackAnimationStyle.PREDICTIVE &&
                                                targetState.destination.route !in topLevelScreens ->
                                                slideInHorizontally(
                                                    animationSpec = tween(subDuration, easing = FastOutSlowInEasing),
                                                    initialOffsetX = { it },
                                                ) + fadeIn(tween((subDuration * 0.7f).roundToInt(), delayMillis = 30, easing = FastOutSlowInEasing))
                                            else ->
                                                fadeIn(tween(tabDuration, delayMillis = 40, easing = FastOutSlowInEasing)) +
                                                    scaleIn(
                                                        animationSpec = tween(tabDuration, delayMillis = 40, easing = FastOutSlowInEasing),
                                                        initialScale = 0.96f,
                                                    )
                                        }
                                    },
                                    exitTransition = {
                                        val tabDuration = motionConfig.tabTransitionDurationMs()
                                        val subDuration = motionConfig.subScreenTransitionDurationMs()
                                        val initialTabIndex = navigationItems.indexOfFirst { it.route == initialState.destination.route }
                                        val targetTabIndex = navigationItems.indexOfFirst { it.route == targetState.destination.route }
                                        when {
                                            disableAnimations || !motionConfig.screenTransitionsEnabled ->
                                                fadeOut(tween(0))
                                            motionConfig.screenTransitionStyle != MotionTransitionStyle.DEFAULT -> {
                                                val changesTabs = initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex
                                                val direction = if (changesTabs) targetTabIndex.compareTo(initialTabIndex) else 1
                                                motionConfig.screenExit(direction, if (changesTabs) tabDuration else subDuration)
                                            }
                                            initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex -> {
                                                val dir = if (targetTabIndex > initialTabIndex) 1 else -1
                                                slideOutHorizontally(
                                                    animationSpec = tween(tabDuration, easing = FastOutSlowInEasing),
                                                    targetOffsetX = { -(it * 0.16f).roundToInt() * dir },
                                                ) + fadeOut(tween((tabDuration * 0.8f).roundToInt(), easing = LinearOutSlowInEasing))
                                            }
                                            backAnimationStyle == BackAnimationStyle.PREDICTIVE &&
                                                targetState.destination.route !in topLevelScreens ->
                                                slideOutHorizontally(
                                                    animationSpec = tween(subDuration, easing = FastOutSlowInEasing),
                                                    targetOffsetX = { -it / 3 },
                                                ) + fadeOut(tween((subDuration * 0.6f).roundToInt(), easing = LinearOutSlowInEasing))
                                            else ->
                                                fadeOut(tween((tabDuration * 0.85f).roundToInt(), easing = LinearOutSlowInEasing))
                                        }
                                    },
                                    popEnterTransition = {
                                        val tabDuration = motionConfig.tabTransitionDurationMs()
                                        val subDuration = motionConfig.subScreenTransitionDurationMs()
                                        val initialTabIndex = navigationItems.indexOfFirst { it.route == initialState.destination.route }
                                        val targetTabIndex = navigationItems.indexOfFirst { it.route == targetState.destination.route }
                                        when {
                                            disableAnimations || !motionConfig.screenTransitionsEnabled ->
                                                fadeIn(tween(0))
                                            motionConfig.screenTransitionStyle != MotionTransitionStyle.DEFAULT -> {
                                                val changesTabs = initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex
                                                val direction = if (changesTabs) targetTabIndex.compareTo(initialTabIndex) else -1
                                                motionConfig.screenEnter(direction, if (changesTabs) tabDuration else subDuration)
                                            }
                                            initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex -> {
                                                val dir = if (targetTabIndex > initialTabIndex) 1 else -1
                                                slideInHorizontally(
                                                    animationSpec = tween(tabDuration, easing = FastOutSlowInEasing),
                                                    initialOffsetX = { (it * 0.16f).roundToInt() * dir },
                                                ) + fadeIn(tween(tabDuration, easing = FastOutSlowInEasing))
                                            }
                                            (initialState.destination.route in topLevelScreens ||
                                                initialState.destination.route?.startsWith(OnlineSearchResultRoutePrefix) == true) &&
                                                targetState.destination.route in topLevelScreens ->
                                                fadeIn(tween(tabDuration))
                                            backAnimationStyle == BackAnimationStyle.PREDICTIVE ->
                                                slideInHorizontally(
                                                    animationSpec = tween(subDuration, easing = FastOutSlowInEasing),
                                                    initialOffsetX = { -it / 3 },
                                                ) + fadeIn(tween((subDuration * 0.7f).roundToInt(), delayMillis = 30, easing = FastOutSlowInEasing))
                                            else ->
                                                fadeIn(tween(tabDuration, delayMillis = 40, easing = FastOutSlowInEasing)) +
                                                    scaleIn(
                                                        animationSpec = tween(tabDuration, delayMillis = 40, easing = FastOutSlowInEasing),
                                                        initialScale = 0.96f,
                                                    )
                                        }
                                    },
                                    popExitTransition = {
                                        val tabDuration = motionConfig.tabTransitionDurationMs()
                                        val subDuration = motionConfig.subScreenTransitionDurationMs()
                                        val initialTabIndex = navigationItems.indexOfFirst { it.route == initialState.destination.route }
                                        val targetTabIndex = navigationItems.indexOfFirst { it.route == targetState.destination.route }
                                        when {
                                            disableAnimations || !motionConfig.screenTransitionsEnabled ->
                                                fadeOut(tween(0))
                                            motionConfig.screenTransitionStyle != MotionTransitionStyle.DEFAULT -> {
                                                val changesTabs = initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex
                                                val direction = if (changesTabs) targetTabIndex.compareTo(initialTabIndex) else -1
                                                motionConfig.screenExit(direction, if (changesTabs) tabDuration else subDuration)
                                            }
                                            initialTabIndex >= 0 && targetTabIndex >= 0 && initialTabIndex != targetTabIndex -> {
                                                val dir = if (targetTabIndex > initialTabIndex) 1 else -1
                                                slideOutHorizontally(
                                                    animationSpec = tween(tabDuration, easing = FastOutSlowInEasing),
                                                    targetOffsetX = { -(it * 0.16f).roundToInt() * dir },
                                                ) + fadeOut(tween((tabDuration * 0.8f).roundToInt(), easing = LinearOutSlowInEasing))
                                            }
                                            (initialState.destination.route in topLevelScreens ||
                                                initialState.destination.route?.startsWith(OnlineSearchResultRoutePrefix) == true) &&
                                                targetState.destination.route in topLevelScreens ->
                                                fadeOut(tween((tabDuration * 0.8f).roundToInt()))
                                            backAnimationStyle == BackAnimationStyle.PREDICTIVE &&
                                                initialState.destination.route !in topLevelScreens ->
                                                slideOutHorizontally(
                                                    animationSpec = tween(subDuration, easing = FastOutSlowInEasing),
                                                    targetOffsetX = { it },
                                                ) + fadeOut(tween((subDuration * 0.78f).roundToInt(), easing = LinearOutSlowInEasing))
                                            else ->
                                                fadeOut(tween((tabDuration * 0.85f).roundToInt(), easing = LinearOutSlowInEasing))
                                        }
                                    },
                                    modifier =
                                        Modifier
                                            .then(
                                                if (isTvDevice) {
                                                    Modifier
                                                        .focusRequester(contentAreaFocusRequester)
                                                        .focusGroup()
                                                        .focusable()
                                                } else {
                                                    Modifier
                                                },
                                            ).nestedScroll(
                                                topAppBarScrollBehavior.nestedScrollConnection,
                                            ).nestedScroll(
                                                navBarScrollHideConnection,
                                            ).then(
                                                if (navBackdrop != null) {
                                                    Modifier.glassSource(navBackdrop).onGloballyPositioned { coordinates ->
                                                        frostedBackdrop?.contentOffsetInRoot = coordinates.positionInRoot()
                                                    }
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                ) {
                                    navigationBuilder(
                                        navController,
                                        topAppBarScrollBehavior,
                                        homeViewModel,
                                        { latestVersionName },
                                        motionConfig = { currentMotionConfig.value },
                                        onClearUpdateBadge = { latestVersionName = BuildConfig.VERSION_NAME },
                                        homeScrollConnection = homeScrollBehavior.nestedScrollConnection,
                                        searchScrollConnection = searchScrollBehavior.nestedScrollConnection,
                                        libraryScrollBehavior = libraryScrollBehavior,
                                        onlineSearchSort = onlineSearchSort,
                                    )
                                }
                            }
                        }

                        BottomSheetMenu(
                            state = LocalMenuState.current,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )

                        BottomSheetPage(
                            state = LocalBottomSheetPageState.current,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )

                        sharedSong?.let { song ->
                            playerConnection?.let {
                                Dialog(
                                    onDismissRequest = { sharedSong = null },
                                    properties = DialogProperties(usePlatformDefaultWidth = false),
                                ) {
                                    Surface(
                                        modifier = Modifier.padding(24.dp),
                                        shape = RoundedCornerShape(16.dp),
                                        color = AlertDialogDefaults.containerColor,
                                        tonalElevation = AlertDialogDefaults.TonalElevation,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            YouTubeSongMenu(
                                                song = song,
                                                navController = navController,
                                                onDismiss = { sharedSong = null },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        NetworkStatusBanner(
                            state = networkBannerState,
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(
                                        top = if (shouldShowTopBar) topInset + AppBarHeight + 8.dp else topInset + 8.dp,
                                        start = 16.dp,
                                        end = 16.dp,
                                    ).zIndex(10f),
                        )

                        // [FIX-ZCODE] Interactive Claudie Mascot Companion Overlay
                        moe.rukamori.archivetune.ui.mascot.MascotOverlay(
                            modifier = Modifier.fillMaxSize(),
                            bottomNavHeight = bottomNavigationBarHeight,
                            miniPlayerCollapsedBound = playerBottomSheetState.collapsedBound,
                            isMiniPlayerVisible = (playerConnection != null && !playerBottomSheetState.isDismissed && playerBottomSheetState.isCollapsed),
                            isPlayerExpanded = (playerConnection != null && playerBottomSheetState.isExpandedOrExpanding),
                        )
                    }

                    pendingBackupRestoreUri?.let { uri ->
                        BackupRestoreFromIntentDialog(uri = uri)
                    }

                    LaunchedEffect(shouldShowSearchBar, openSearchImmediately) {
                        if (shouldShowSearchBar && openSearchImmediately) {
                            onActiveChange(true)
                            try {
                                delay(100)
                                searchBarFocusRequester.requestFocus()
                            } catch (_: Exception) {
                            }
                            openSearchImmediately = false
                        }
                    }

                    val openSearchFromRoute =
                        navBackStackEntry
                            ?.savedStateHandle
                            ?.getStateFlow("openSearch", false)
                            ?.collectAsStateWithLifecycle()

                    LaunchedEffect(openSearchFromRoute?.value) {
                        if (openSearchFromRoute?.value == true) {
                            navBackStackEntry?.savedStateHandle?.set("openSearch", false)
                            openSearch()
                    }
                }
            }

                    // [FIX-ZCODE] Wave 9: splash constellation overlay on top of the
                    // content (content starts at alpha 0 and is revealed on burst).
                    if (splashState.splashEnabled && !splashState.splashDone) moe.rukamori.archivetune.ui.component.splash.SplashOverlay(
                        isDark = useDarkTheme,
                        onBurstStart = splashState.onBurstStart,
                        onDismiss = splashState.onSplashDismiss,
                    )
                    ConnectRemoteVolumeHud(
                        hudState = remoteVolumeHudState,
                        modifier =
                            Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = 12.dp),
                    )
                }
        }
    }
}
}





    private fun isBackupUri(uri: Uri?): Boolean {
        if (uri == null) return false
        val path = uri.lastPathSegment?.lowercase(Locale.US)
        return path?.endsWith(".backup") == true || uri.toString().lowercase(Locale.US).endsWith(".backup")
    }

    private fun handleIntent(
        intent: Intent?,
        navController: NavHostController,
    ) {
        if (intent == null) return
        intent.getStringExtra("navigate_to")?.takeIf { it.isNotBlank() }?.let { route ->
            navController.navigate(route) {
                launchSingleTop = true
            }
            intent.removeExtra("navigate_to")
            return
        }
        val dataUri = intent.data
        if (isBackupUri(dataUri)) {
            pendingBackupRestoreUri = dataUri
            return
        }
        if (intent.action == ACTION_MUSIC_RECOGNITION) {
            navController.openMusicRecognition(0L)
            return
        }
        if (intent.action == ACTION_AOD_MODE) {
            requestAodMode()
            return
        }
        if (intent.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") {
            val query =
                (
                    intent.getStringExtra("query")
                        ?: intent.getStringExtra("android.intent.extra.TITLE")
                        ?: ""
                ).trim()
            if (query.isNotBlank()) {
                pendingVoiceSearchQuery = query
                startMusicServiceSafely()
                playPendingVoiceSearchIfReady()
            }
            return
        }
        if (handleExternalAudioIntent(intent)) {
            return
        }
        handleDeepLinkIntent(intent, navController)
    }

    private fun handleExternalAudioIntent(intent: Intent): Boolean {
        val incomingUris =
            buildList {
                intent.data?.let(::add)
                when (intent.action) {
                    Intent.ACTION_SEND -> {
                        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(::add)
                    }

                    Intent.ACTION_SEND_MULTIPLE -> {
                        addAll(
                            IntentCompat
                                .getParcelableArrayListExtra(
                                    intent,
                                    Intent.EXTRA_STREAM,
                                    Uri::class.java,
                                ).orEmpty(),
                        )
                    }
                }
            }.distinct()

        if (incomingUris.isEmpty()) return false

        val fallbackMimeType = intent.type
        val playableUris =
            incomingUris.filter { uri ->
                val mimeType = contentResolver.getType(uri)
                mimeType.isAudioMimeType() || fallbackMimeType.isAudioMimeType() || uri.hasAudioExtension()
            }
        if (playableUris.isEmpty()) return false

        pendingDeepLinkQueue = ListQueue(items = playableUris.map(::toExternalAudioMediaItem))
        startMusicServiceSafely()
        playPendingDeepLinkQueueIfReady()
        return true
    }

    private fun toExternalAudioMediaItem(uri: Uri): MediaItem {
        val mediaId = uri.toString()
        val title = resolveExternalAudioTitle(uri)
        val metadata =
            moe.rukamori.archivetune.models.MediaMetadata(
                id = mediaId,
                title = title,
                artists = emptyList(),
                duration = -1,
            )
        return MediaItem
            .Builder()
            .setMediaId(mediaId)
            .setUri(uri)
            .setTag(metadata)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata
                    .Builder()
                    .setTitle(title)
                    .setIsPlayable(true)
                    .setMediaType(MEDIA_TYPE_MUSIC)
                    .build(),
            ).build()
    }

    private fun resolveExternalAudioTitle(uri: Uri): String {
        val displayName =
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    val columnIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (columnIndex >= 0 && cursor.moveToFirst()) cursor.getString(columnIndex) else null
                }
            }.getOrNull()
        return displayName
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBefore('?')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: getString(R.string.unknown)
    }

    private fun String?.isAudioMimeType(): Boolean = this?.startsWith("audio/", ignoreCase = true) == true

    private fun Uri.hasAudioExtension(): Boolean {
        val extension = MimeTypeMap.getFileExtensionFromUrl(toString()).orEmpty()
        val normalized = extension.lowercase(Locale.US)
        return normalized in setOf("aac", "flac", "m4a", "mp3", "ogg", "opus", "wav", "webm")
    }

    private fun Intent.connectPairingUri(): Uri? {
        val uri =
            when (action) {
                Intent.ACTION_VIEW -> data
                Intent.ACTION_SEND -> data ?: getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.toUri()
                else -> null
            }
        return uri?.takeIf {
            it.scheme.equals("archivetune-connect", ignoreCase = true) &&
                it.authority.equals("pair", ignoreCase = true)
        }
    }

    private fun openConnectPairing(uri: Uri) {
        val pairing = parseConnectPairingInput(uri.toString()) ?: return
        connectPairingRequest = ConnectPairingRequest(uri, pairing)
        showMainConnectSheet = true
    }

    private fun handleDeepLinkIntent(
        intent: Intent,
        navController: NavHostController,
    ) {
        val rawUri = intent.data ?: intent.extras?.getString(Intent.EXTRA_TEXT)?.firstWebLink()?.toUri() ?: return
        val uri = rawUri.normalizeYouTubeAppUri() ?: return
        if (!uri.isHierarchical) return
        val coroutineScope = lifecycleScope

        val authority = uri.authority?.lowercase()
        if (uri.scheme.equals("archivetune", ignoreCase = true) && authority == "together") {
            pendingTogetherJoinLink = uri.toString()
            startMusicServiceSafely()
            joinPendingTogetherIfReady()
            return
        }

        if (uri.scheme.equals("archivetune", ignoreCase = true) && authority == "login") {
            navController.navigate(buildLoginRoute(uri.getQueryParameter(LOGIN_URL_ARGUMENT)))
            return
        }

        if (moe.rukamori.archivetune.utils.ExternalMusicLinkResolver.isExternalMusicHost(uri.host)) {
            handleExternalMusicLink(uri, navController)
            return
        }

        when (val path = uri.pathSegments.firstOrNull()) {
            "playlist" -> {
                uri.getQueryParameter("list")?.let { playlistId ->
                    if (playlistId.startsWith("OLAK5uy_")) {
                        coroutineScope.launch {
                            YouTube
                                .albumSongs(playlistId)
                                .onSuccess { songs ->
                                    songs.firstOrNull()?.album?.id?.let { browseId ->
                                        navController.navigate("album/$browseId")
                                    }
                                }.onFailure { reportException(it) }
                        }
                    } else {
                        navController.navigate("online_playlist/$playlistId")
                    }
                }
            }

            "browse" -> {
                uri.lastPathSegment?.let { browseId ->
                    navController.navigate("album/$browseId")
                }
            }

            "channel", "c" -> {
                uri.lastPathSegment?.let { artistId ->
                    navController.navigate("artist/$artistId")
                }
            }

            else -> {
                val videoId =
                    when {
                        path == "watch" -> uri.getQueryParameter("v")
                        path == "embed" || path == "v" -> uri.pathSegments.getOrNull(1)
                        uri.host.equals("youtu.be", ignoreCase = true) -> path
                        else -> null
                    }?.trim()?.takeIf { it.isNotEmpty() }
                val playlistId = uri.getQueryParameter("list")?.trim()?.takeIf { it.isNotEmpty() }
                val shouldShufflePlaylist = uri.requestsShuffledPlayback()

                videoId?.let { vid ->
                    coroutineScope.launch {
                        val resolvedSong =
                            withContext(Dispatchers.IO) {
                                YouTube.queue(listOf(vid))
                            }.onFailure {
                                reportException(it)
                            }.getOrNull()
                                ?.let { queued -> queued.firstOrNull { it.id == vid } ?: queued.firstOrNull() }

                        pendingDeepLinkQueue =
                            resolvedSong?.let { song -> ListQueue(items = listOf(song.toMediaItem())) }
                                ?: YouTubeQueue(WatchEndpoint(videoId = vid, playlistId = playlistId))
                        startMusicServiceSafely()
                        playPendingDeepLinkQueueIfReady()
                    }
                    return
                }

                if (path == "watch" && !playlistId.isNullOrBlank()) {
                    coroutineScope.launch {
                        val result =
                            withContext(Dispatchers.IO) {
                                YouTube.playlist(playlistId)
                            }

                        result
                            .onSuccess { playlistPage ->
                                val endpoint =
                                    when {
                                        shouldShufflePlaylist -> {
                                            playlistPage.playlist.shuffleEndpoint
                                                ?: playlistPage.playlist.playEndpoint
                                        }

                                        else -> {
                                            playlistPage.playlist.playEndpoint
                                                ?: playlistPage.playlist.shuffleEndpoint
                                        }
                                    }

                                endpoint?.let {
                                    pendingDeepLinkQueue = YouTubeQueue.playlist(it)
                                    startMusicServiceSafely()
                                    playPendingDeepLinkQueueIfReady()
                                } ?: navController.navigate("online_playlist/$playlistId")
                            }.onFailure {
                                reportException(it)
                            }
                    }
                }
            }
        }
    }

    private fun handleExternalMusicLink(
        uri: Uri,
        navController: NavHostController,
    ) {
        lifecycleScope.launch {
            when (val resolved = moe.rukamori.archivetune.utils.ExternalMusicLinkResolver.resolve(uri)) {
                is moe.rukamori.archivetune.utils.ExternalMusicLinkResolver.Result.SpotifyPlaylist -> {
                    navController.navigate("spotify_playlist/${resolved.playlistId}")
                }

                is moe.rukamori.archivetune.utils.ExternalMusicLinkResolver.Result.TrackQuery -> {
                    val song =
                        withContext(Dispatchers.IO) {
                            YouTube
                                .search(resolved.query, filter = YouTube.SearchFilter.FILTER_SONG)
                                .getOrNull()
                                ?.items
                                ?.filterIsInstance<SongItem>()
                                ?.firstOrNull()
                        }
                    if (song == null) {
                        android.widget.Toast
                            .makeText(this@MainActivity, R.string.external_link_track_not_found, android.widget.Toast.LENGTH_LONG)
                            .show()
                    } else {
                        pendingDeepLinkQueue = ListQueue(items = listOf(song.toMediaItem()))
                        startMusicServiceSafely()
                        playPendingDeepLinkQueueIfReady()
                    }
                }

                moe.rukamori.archivetune.utils.ExternalMusicLinkResolver.Result.Unsupported -> {
                    android.widget.Toast
                        .makeText(this@MainActivity, R.string.external_link_not_supported, android.widget.Toast.LENGTH_LONG)
                        .show()
                }
            }
        }
    }

    private fun android.net.Uri.requestsShuffledPlayback(): Boolean {
        val value = getQueryParameter("shuffle")?.trim()?.lowercase(Locale.US) ?: return false
        return value == "1" || value == "true"
    }

    private fun startMusicServiceSafely() {
        runCatching { startService(Intent(this, moe.rukamori.archivetune.playback.MusicService::class.java)) }
            .onFailure { reportException(it) }
    }

    @SuppressLint("ObsoleteSdkInt")
    private fun setSystemBarAppearance(isDark: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView.rootView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            window.statusBarColor =
                (if (isDark) Color.Transparent else Color.Black.copy(alpha = 0.2f)).toArgb()
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            window.navigationBarColor =
                (if (isDark) Color.Transparent else Color.Black.copy(alpha = 0.2f)).toArgb()
        }
    }

    private fun setStatusBarsHidden(hidden: Boolean) {
        immersiveStatusBarsHidden = hidden
        val controller = WindowCompat.getInsetsController(window, window.decorView)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes =
                window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        if (hidden) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                        }
                }
        }

        if (hidden) {
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }

    @Composable
    private fun BackupRestoreFromIntentDialog(
        uri: Uri,
        viewModel: BackupRestoreViewModel = hiltViewModel(),
    ) {
        var selected by remember { mutableStateOf(BackupCategory.entries.toSet()) }

        AlertDialog(
            onDismissRequest = { pendingBackupRestoreUri = null },
            icon = { Icon(painterResource(R.drawable.restore), null) },
            title = { Text(stringResource(R.string.restore_options_title)) },
            text = {
                Column {
                    BackupCategory.entries.forEach { category ->
                        val isChecked = category in selected
                        val labelRes =
                            when (category) {
                                BackupCategory.LIBRARY -> R.string.backup_category_library
                                BackupCategory.ACCOUNT -> R.string.backup_category_account
                                BackupCategory.SETTINGS -> R.string.backup_category_settings
                                BackupCategory.DOWNLOADS -> R.string.backup_category_downloads
                            }
                        val descRes =
                            when (category) {
                                BackupCategory.LIBRARY -> R.string.backup_category_library_desc
                                BackupCategory.ACCOUNT -> R.string.backup_category_account_desc
                                BackupCategory.SETTINGS -> R.string.backup_category_settings_desc
                                BackupCategory.DOWNLOADS -> R.string.backup_category_downloads_desc
                            }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color = Color.Transparent,
                            onClick = {
                                selected = if (isChecked) selected - category else selected + category
                            },
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 72.dp)
                                        .padding(horizontal = 4.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(labelRes),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                androidx.compose.material3.Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + category else selected - category
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val uri = pendingBackupRestoreUri ?: return@TextButton
                        pendingBackupRestoreUri = null
                        viewModel.restore(this@MainActivity, uri, selected)
                    },
                    enabled = selected.isNotEmpty(),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.action_restore))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingBackupRestoreUri = null },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    private fun String.firstWebLink(): String? =
        split(WhitespaceRegex).firstOrNull { token ->
            token.startsWith("https://", ignoreCase = true) || token.startsWith("http://", ignoreCase = true)
        } ?: trim().takeIf { it.isNotEmpty() }

    private fun Uri.normalizeYouTubeAppUri(): Uri? {
        val isYouTubeAppScheme =
            scheme.equals("vnd.youtube", ignoreCase = true) || scheme.equals("vnd.youtube.launch", ignoreCase = true)
        if (!isYouTubeAppScheme) return this
        val videoId =
            schemeSpecificPart
                ?.removePrefix("//")
                ?.substringBefore('?')
                ?.substringBefore('#')
                ?.substringBefore('/')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return null
        return Uri
            .Builder()
            .scheme("https")
            .authority("www.youtube.com")
            .path("watch")
            .appendQueryParameter("v", videoId)
            .build()
    }

    companion object {
        const val ACTION_SEARCH = "moe.rukamori.archivetune.action.SEARCH"
        const val ACTION_LIBRARY = "moe.rukamori.archivetune.action.LIBRARY"
        private const val STATE_CONNECT_PAIRING_URI = "connectPairingUri"
        private val WhitespaceRegex = Regex("\\s+")
    }
}

val LocalDatabase = staticCompositionLocalOf<MusicDatabase> { error("No database provided") }
val LocalPlayerConnection =
    staticCompositionLocalOf<PlayerConnection?> { null }
val LocalPlayerAwareWindowInsets =
    compositionLocalOf<WindowInsets> { error("No WindowInsets provided") }
val LocalStableSystemBarsTopPadding = compositionLocalOf<Dp> { 0.dp }
val LocalDownloadUtil = staticCompositionLocalOf<DownloadUtil> { error("No DownloadUtil provided") }
val LocalSyncUtils = staticCompositionLocalOf<SyncUtils> { error("No SyncUtils provided") }

private const val TopAppBarIconButtonContainerAlpha = 0.48f

@Composable
private fun TranslucentTopAppBarIconButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    IconButton(
        modifier = Modifier.width(44.dp),
        onClick = onClick,
        colors =
            IconButtonDefaults.iconButtonColors(
                containerColor =
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(
                        alpha = TopAppBarIconButtonContainerAlpha,
                    ),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        content = content,
    )
}

@Composable
private fun OnlineSearchSortMenu(
    selectedSort: OnlineSearchSort,
    onSortSelected: (OnlineSearchSort) -> Unit,
) {
    val menuToggle = moe.rukamori.archivetune.ui.component.rememberDropdownMenuToggle()
    val options =
        remember {
            listOf(
                OnlineSearchSort.DEFAULT,
                OnlineSearchSort.VIEWS,
            )
        }

    Box {
        IconButton(onClick = menuToggle::toggle) {
            Icon(
                painter = painterResource(R.drawable.filter_alt),
                contentDescription = null,
            )
        }

        DropdownMenu(
            expanded = menuToggle.expanded,
            onDismissRequest = menuToggle::onDismissRequest,
        ) {
            options.forEach { sort ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text =
                                stringResource(
                                    when (sort) {
                                        OnlineSearchSort.DEFAULT -> R.string.default_style
                                        OnlineSearchSort.VIEWS -> R.string.views
                                    },
                                ),
                        )
                    },
                    onClick = {
                        menuToggle.closeFromItemSelection()
                        onSortSelected(sort)
                    },
                    leadingIcon = {
                        if (sort == selectedSort) {
                            Icon(
                                painter = painterResource(R.drawable.done),
                                contentDescription = null,
                            )
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                )
            }
        }
    }
}

private fun Context.isTvDevice(): Boolean {
    val isTelevisionUiMode =
        (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
            Configuration.UI_MODE_TYPE_TELEVISION
    return isTelevisionUiMode ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
}
