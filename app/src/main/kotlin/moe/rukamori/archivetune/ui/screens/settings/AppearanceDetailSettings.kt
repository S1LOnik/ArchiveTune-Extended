/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.TikTokMainLyricsEnabledKey
import moe.rukamori.archivetune.constants.LargeAlbumCoverKey
import moe.rukamori.archivetune.constants.MinimalHomeModeKey
import moe.rukamori.archivetune.constants.TabletModeEnabledKey
import moe.rukamori.archivetune.constants.HideScrollbarKey
import moe.rukamori.archivetune.constants.EnableHapticFeedbackKey
import moe.rukamori.archivetune.constants.HideStatusBarKey
import moe.rukamori.archivetune.constants.AppFontPreference
import moe.rukamori.archivetune.constants.BackAnimationStyle
import moe.rukamori.archivetune.constants.BackAnimationStyleKey
import moe.rukamori.archivetune.constants.BackdropBlurAmountKey
import moe.rukamori.archivetune.constants.BackdropEnabledKey
import moe.rukamori.archivetune.constants.BlurRadiusKey
import moe.rukamori.archivetune.constants.ChipSortTypeKey
import moe.rukamori.archivetune.constants.CropThumbnailToSquareKey
import moe.rukamori.archivetune.constants.CustomFontNameKey
import moe.rukamori.archivetune.constants.CustomFontUriKey
import moe.rukamori.archivetune.constants.DarkModeKey
import moe.rukamori.archivetune.constants.DefaultLibraryFilterOrder
import moe.rukamori.archivetune.constants.DefaultLibraryFilterOrderPreference
import moe.rukamori.archivetune.constants.DefaultOpenTabKey
import moe.rukamori.archivetune.constants.DisableAnimationsKey
import moe.rukamori.archivetune.constants.DisableBlurKey
import moe.rukamori.archivetune.constants.FontPreferenceKey
import moe.rukamori.archivetune.constants.ThemeColorSource
import moe.rukamori.archivetune.constants.ForceHighRefreshRateKey
import moe.rukamori.archivetune.constants.GridItemSize
import moe.rukamori.archivetune.constants.GridItemsSizeKey
import moe.rukamori.archivetune.constants.HidePlayerThumbnailKey
import moe.rukamori.archivetune.constants.LibraryChipOrderKey
import moe.rukamori.archivetune.constants.LibraryFilter
import moe.rukamori.archivetune.constants.LyricsBackgroundStyle
import moe.rukamori.archivetune.constants.LyricsBackgroundStyleKey
import moe.rukamori.archivetune.constants.MiniPlayerBackgroundStyle
import moe.rukamori.archivetune.constants.MiniPlayerBackgroundStyleKey
import moe.rukamori.archivetune.constants.PlayerBackgroundStyle
import moe.rukamori.archivetune.constants.PlayerBackgroundStyleKey
import moe.rukamori.archivetune.constants.PlayerButtonsStyle
import moe.rukamori.archivetune.constants.PlayerButtonsStyleKey
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.constants.RemovedPlayerDesignStyles
import moe.rukamori.archivetune.constants.PlaylistTagOrderKey
import moe.rukamori.archivetune.constants.PureBlackKey
import moe.rukamori.archivetune.constants.HomeFeedStyle
import moe.rukamori.archivetune.constants.HomeFeedStyleKey
import moe.rukamori.archivetune.constants.QuickPicksDisplayMode
import moe.rukamori.archivetune.constants.QuickPicksDisplayModeKey
import moe.rukamori.archivetune.constants.RandomThemeOnStartupKey
import moe.rukamori.archivetune.constants.ShowHomeCategoryChipsKey
import moe.rukamori.archivetune.constants.ShowMixSongTitlesKey
import moe.rukamori.archivetune.constants.ShowPlayerVolumeBarKey
import moe.rukamori.archivetune.constants.ShowTagsInLibraryKey
import moe.rukamori.archivetune.constants.SliderStyle
import moe.rukamori.archivetune.constants.SliderStyleKey
import moe.rukamori.archivetune.constants.SwipeSensitivityKey
import moe.rukamori.archivetune.constants.SwipeThumbnailKey
import moe.rukamori.archivetune.constants.SwipeToSongKey
import moe.rukamori.archivetune.constants.ThumbnailCornerRadiusKey
import moe.rukamori.archivetune.constants.UiScaleFactorKey
import moe.rukamori.archivetune.constants.WallpaperExtractionFailedKey
import moe.rukamori.archivetune.constants.toLibraryFilterOrder
import moe.rukamori.archivetune.constants.toLibraryFilterPreference
import moe.rukamori.archivetune.constants.toPlaylistTagOrder
import moe.rukamori.archivetune.constants.toPlaylistTagPreference
import moe.rukamori.archivetune.ui.component.DefaultDialog
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.LibraryChipOrderDialog
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.PlaylistTagOrderDialog
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.component.TagsManagementDialog
import moe.rukamori.archivetune.ui.component.ThumbnailCornerRadiusSelectorButton
import moe.rukamori.archivetune.ui.player.StyledPlaybackSlider
import moe.rukamori.archivetune.ui.theme.CustomFontLoader
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.isLowRamDevice
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.utils.rememberThemeColorSource
import moe.rukamori.archivetune.viewmodels.PlaylistTagUiModel
import moe.rukamori.archivetune.viewmodels.PlaylistTagsScreenState
import moe.rukamori.archivetune.viewmodels.PlaylistTagsViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceDetailSettings(
    navController: NavController,
    page: AppearanceDetailPage,
    scrollTo: String? = null,
) {
    val scrollState = rememberScrollState()
    val preferencePositions = rememberPreferencePositions()
    LaunchedEffect(scrollTo) {
        preferencePositions.scrollToKey(scrollTo, scrollState)
    }
    val playlistTagsViewModel: PlaylistTagsViewModel = hiltViewModel()
    val playlistTagsState by playlistTagsViewModel.screenState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val defaultDisableAnimations = remember(context) { context.isLowRamDevice() }
    var themeColorSource by rememberThemeColorSource()
    val (wallpaperExtractionFailed) =
        rememberPreference(
            WallpaperExtractionFailedKey,
            defaultValue = false,
        )
    val (randomThemeOnStartup, onRandomThemeOnStartupChange) =
        rememberPreference(
            RandomThemeOnStartupKey,
            defaultValue = false,
        )
    val (darkMode, onDarkModeChange) =
        rememberEnumPreference(
            DarkModeKey,
            defaultValue = DarkMode.AUTO,
        )
    val (playerDesignStyle, onPlayerDesignStyleChange) =
        rememberEnumPreference(
            PlayerDesignStyleKey,
            defaultValue = PlayerDesignStyle.APPLE_MUSIC,
        )
    val (showPlayerVolumeBar, onShowPlayerVolumeBarChange) =
        rememberPreference(
            ShowPlayerVolumeBarKey,
            defaultValue = true,
        )
    val (hidePlayerThumbnail, onHidePlayerThumbnailChange) =
        rememberPreference(
            HidePlayerThumbnailKey,
            defaultValue = false,
        )
    val (thumbnailCornerRadius, onThumbnailCornerRadiusChange) =
        rememberPreference(
            key = ThumbnailCornerRadiusKey,
            defaultValue = 16f, // default dp
        )
    val (cropThumbnailToSquare, onCropThumbnailToSquareChange) =
        rememberPreference(
            CropThumbnailToSquareKey,
            defaultValue = false,
        )
    val (playerBackground, onPlayerBackgroundChange) =
        rememberEnumPreference(
            PlayerBackgroundStyleKey,
            defaultValue = PlayerBackgroundStyle.DEFAULT,
        )
    val (configuredLyricsBackground, onLyricsBackgroundChange) =
        rememberEnumPreference(
            LyricsBackgroundStyleKey,
            defaultValue = LyricsBackgroundStyle.DEFAULT,
        )
    val (miniPlayerBackground, onMiniPlayerBackgroundChange) =
        rememberEnumPreference(
            MiniPlayerBackgroundStyleKey,
            defaultValue = MiniPlayerBackgroundStyle.THEME,
        )
    val (pureBlack, onPureBlackChange) = rememberPreference(PureBlackKey, defaultValue = false)
    val (disableBlur, onDisableBlurChange) = rememberPreference(DisableBlurKey, defaultValue = false)
    val (disableAnimations, onDisableAnimationsChange) =
        rememberPreference(
            DisableAnimationsKey,
            defaultValue = defaultDisableAnimations,
        )
    val (forceHighRefreshRate, onForceHighRefreshRateChange) =
        rememberPreference(
            ForceHighRefreshRateKey,
            defaultValue = false,
        )
    val (blurRadius, onBlurRadiusChange) = rememberPreference(BlurRadiusKey, defaultValue = 48f)
    val (backdropEnabled, onBackdropEnabledChange) = rememberPreference(BackdropEnabledKey, defaultValue = true)
    val (backdropBlurAmount, onBackdropBlurAmountChange) = rememberPreference(BackdropBlurAmountKey, defaultValue = 60)
    val (fontPreference, onFontPreferenceChange) =
        rememberEnumPreference(
            FontPreferenceKey,
            defaultValue = AppFontPreference.DEFAULT,
        )
    val (backAnimationStyle, onBackAnimationStyleChange) =
        rememberEnumPreference(
            BackAnimationStyleKey,
            defaultValue = BackAnimationStyle.DEFAULT,
        )
    val (customFontUri, onCustomFontUriChange) = rememberPreference(CustomFontUriKey, defaultValue = "")
    val (customFontName, onCustomFontNameChange) = rememberPreference(CustomFontNameKey, defaultValue = "")
    val (defaultOpenTab, onDefaultOpenTabChange) =
        rememberEnumPreference(
            DefaultOpenTabKey,
            defaultValue = NavigationTab.HOME,
        )
    val (playerButtonsStyle, onPlayerButtonsStyleChange) =
        rememberEnumPreference(
            PlayerButtonsStyleKey,
            defaultValue = PlayerButtonsStyle.DEFAULT,
        )
    val (sliderStyle, onSliderStyleChange) =
        rememberEnumPreference(
            SliderStyleKey,
            defaultValue = SliderStyle.Standard,
        )
    val (swipeThumbnail, onSwipeThumbnailChange) =
        rememberPreference(
            SwipeThumbnailKey,
            defaultValue = true,
        )
    val (swipeSensitivity, onSwipeSensitivityChange) =
        rememberPreference(
            SwipeSensitivityKey,
            defaultValue = 0.73f,
        )
    val (gridItemSize, onGridItemSizeChange) =
        rememberEnumPreference(
            GridItemsSizeKey,
            defaultValue = GridItemSize.SMALL,
        )

    val (swipeToSong, onSwipeToSongChange) =
        rememberPreference(
            SwipeToSongKey,
            defaultValue = false,
        )

    val (showTagsInLibrary, onShowTagsInLibraryChange) =
        rememberPreference(
            ShowTagsInLibraryKey,
            defaultValue = true,
        )
    val (showHomeCategoryChips, onShowHomeCategoryChipsChange) =
        rememberPreference(
            ShowHomeCategoryChipsKey,
            defaultValue = true,
        )
    val (showMixSongTitles, onShowMixSongTitlesChange) =
        rememberPreference(
            ShowMixSongTitlesKey,
            defaultValue = false,
        )
    val (libraryChipOrderPreference, onLibraryChipOrderChange) =
        rememberPreference(
            LibraryChipOrderKey,
            defaultValue = DefaultLibraryFilterOrderPreference,
        )
    val libraryChipOrder =
        remember(libraryChipOrderPreference) {
            libraryChipOrderPreference.toLibraryFilterOrder()
        }
    val (playlistTagOrderPreference, onPlaylistTagOrderChange) =
        rememberPreference(
            PlaylistTagOrderKey,
            defaultValue = "",
        )
    val availablePlaylistTags =
        (playlistTagsState as? PlaylistTagsScreenState.Success)?.tags.orEmpty()
    val playlistTagOrder =
        remember(availablePlaylistTags, playlistTagOrderPreference) {
            val tagsById = availablePlaylistTags.associateBy(PlaylistTagUiModel::id)
            playlistTagOrderPreference
                .toPlaylistTagOrder(availablePlaylistTags.map(PlaylistTagUiModel::id))
                .mapNotNull { tagId -> tagsById[tagId] }
        }
    val (homeFeedStyle, setHomeFeedStyle) = rememberEnumPreference(HomeFeedStyleKey, HomeFeedStyle.STANDARD)
    val (quickPicksDisplayMode, onQuickPicksDisplayModeChange) =
        rememberEnumPreference(
            QuickPicksDisplayModeKey,
            defaultValue = QuickPicksDisplayMode.CARD,
        )

    val customFontPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            if (!CustomFontLoader.isSupportedTtf(context, uri)) {
                Toast.makeText(context, context.getString(R.string.custom_font_invalid), Toast.LENGTH_SHORT).show()
                return@rememberLauncherForActivityResult
            }

            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            if (customFontUri.isNotBlank() && customFontUri != uri.toString()) {
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        Uri.parse(customFontUri),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }

            onCustomFontUriChange(uri.toString())
            onCustomFontNameChange(CustomFontLoader.displayName(context, uri))
            onFontPreferenceChange(AppFontPreference.CUSTOM)
        }
    val pickCustomFont =
        remember(customFontPickerLauncher) {
            {
                customFontPickerLauncher.launch(CustomFontLoader.supportedMimeTypes)
            }
        }
    val onFontPreferenceSelected =
        remember(customFontUri, onFontPreferenceChange, pickCustomFont) {
            { value: AppFontPreference ->
                onFontPreferenceChange(value)
                if (value == AppFontPreference.CUSTOM && customFontUri.isBlank()) {
                    pickCustomFont()
                }
            }
        }

    val availableBackgroundStyles =
        PlayerBackgroundStyle.entries.filter {
            it != PlayerBackgroundStyle.BLUR || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        }
    val availableLyricsBackgroundStyles =
        remember {
            listOf(
                LyricsBackgroundStyle.DEFAULT,
                LyricsBackgroundStyle.FOLLOW_THEME,
                LyricsBackgroundStyle.COLORING,
            )
        }
    val lyricsBackground = configuredLyricsBackground.resolveFor(playerBackground)
    val isPlayerBackgroundCustomizationEnabled =
        moe.rukamori.archivetune.ui.screens.settings.studio.playerStyleSupportsCustomBackground(playerDesignStyle)
    val isPlayerStyleCustomizationEnabled =
        when (playerDesignStyle) {
            PlayerDesignStyle.V7,
            PlayerDesignStyle.V8,
            PlayerDesignStyle.V9,
            PlayerDesignStyle.V10,
            -> false

            else -> true
        }
    val isVolumeBarSupported =
        moe.rukamori.archivetune.ui.screens.settings.studio.playerStyleSupportsVolumeBar(playerDesignStyle)
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val useDarkTheme =
        remember(darkMode, isSystemInDarkTheme) {
            if (darkMode == DarkMode.AUTO) isSystemInDarkTheme else darkMode == DarkMode.ON
        }

    val (defaultChip, onDefaultChipChange) =
        rememberEnumPreference(
            key = ChipSortTypeKey,
            defaultValue = LibraryFilter.LIBRARY,
        )
    val supportedHighestFps = rememberSupportedHighestFps()
    val isHighRefreshRateSupported = supportedHighestFps > HIGH_REFRESH_RATE_THRESHOLD_FPS

    ApplyRefreshRate(
        isEnabled = forceHighRefreshRate && isHighRefreshRateSupported,
        targetFps = supportedHighestFps,
    )

    var showSliderOptionDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showLibraryChipOrderDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showPlaylistTagOrderDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var showTagsManagementDialog by rememberSaveable {
        mutableStateOf(false)
    }

    LaunchedEffect(isPlayerStyleCustomizationEnabled) {
        if (!isPlayerStyleCustomizationEnabled) {
            showSliderOptionDialog = false
        }
    }

    if (showSliderOptionDialog && isPlayerStyleCustomizationEnabled) {
        val sliderStyles =
            remember {
                listOf(
                    SliderStyle.Standard,
                    SliderStyle.Wavy,
                    SliderStyle.Thick,
                    SliderStyle.Circular,
                    SliderStyle.Simple,
                )
            }
        DefaultDialog(
            buttons = {
                TextButton(
                    onClick = { showSliderOptionDialog = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            },
            onDismiss = {
                showSliderOptionDialog = false
            },
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sliderStyles.chunked(3).forEach { styleRow ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        styleRow.forEach { style ->
                            SliderStyleOptionCard(
                                sliderStyle = style,
                                selected = sliderStyle == style,
                                onClick = {
                                    onSliderStyleChange(style)
                                    showSliderOptionDialog = false
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - styleRow.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showLibraryChipOrderDialog) {
        LibraryChipOrderDialog(
            initialOrder = libraryChipOrder,
            onDismiss = { showLibraryChipOrderDialog = false },
            onConfirm = { newOrder ->
                onLibraryChipOrderChange(newOrder.toLibraryFilterPreference())
                showLibraryChipOrderDialog = false
            },
        )
    }

    if (showPlaylistTagOrderDialog) {
        PlaylistTagOrderDialog(
            state = playlistTagsState,
            initialOrder = playlistTagOrder,
            onDismiss = { showPlaylistTagOrderDialog = false },
            onConfirm = { newOrder ->
                onPlaylistTagOrderChange(
                    newOrder.map(PlaylistTagUiModel::id).toPlaylistTagPreference(),
                )
                showPlaylistTagOrderDialog = false
            },
        )
    }

    if (showTagsManagementDialog) {
        TagsManagementDialog(
            onDismiss = { showTagsManagementDialog = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(page.title)) },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(
                            painterResource(R.drawable.arrow_back),
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        val topPadding = innerPadding.calculateTopPadding()

        Column(
            Modifier
                .padding(top = topPadding)
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .then(preferencePositions.containerModifier())
                .verticalScroll(scrollState)
                .padding(bottom = SettingsDimensions.ScreenBottomPadding),
        ) {
            when (page) {
                AppearanceDetailPage.THEME -> PreferenceGroup(title = stringResource(page.title)) {
                    item {
                        ListPreference(
                            modifier = preferencePositions.modifierFor("color_source"),
                            title = { Text(stringResource(R.string.theme_color_source)) },
                            description =
                                when (themeColorSource) {
                                    ThemeColorSource.WALLPAPER -> stringResource(R.string.theme_color_source_wallpaper_desc)
                                    ThemeColorSource.SONG -> stringResource(R.string.theme_color_source_song_desc)
                                    ThemeColorSource.MANUAL -> stringResource(R.string.theme_color_source_manual_desc)
                                },
                            icon = { Icon(painterResource(R.drawable.palette), null) },
                            selectedValue = themeColorSource,
                            values = ThemeColorSource.entries,
                            valueText = {
                                when (it) {
                                    ThemeColorSource.WALLPAPER -> stringResource(R.string.theme_color_source_wallpaper)
                                    ThemeColorSource.SONG -> stringResource(R.string.theme_color_source_song)
                                    ThemeColorSource.MANUAL -> stringResource(R.string.theme_color_source_manual)
                                }
                            },
                            valueDescription = {
                                when (it) {
                                    ThemeColorSource.WALLPAPER -> stringResource(R.string.theme_color_source_wallpaper_desc)
                                    ThemeColorSource.SONG -> stringResource(R.string.theme_color_source_song_desc)
                                    ThemeColorSource.MANUAL -> stringResource(R.string.theme_color_source_manual_desc)
                                }
                            },
                            onValueSelected = { themeColorSource = it },
                        )
                    }

                    item(
                        visible =
                            themeColorSource != ThemeColorSource.MANUAL &&
                                Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                                wallpaperExtractionFailed,
                    ) {
                        PreferenceEntry(
                            title = { Text(stringResource(R.string.wallpaper_permission)) },
                            description = stringResource(R.string.wallpaper_permission_desc),
                            icon = { Icon(painterResource(R.drawable.storage), null) },
                            onClick = {
                                val intent =
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.fromParts("package", context.packageName, null),
                                    )
                                context.startActivity(intent)
                            },
                        )
                    }

                    item(visible = themeColorSource == ThemeColorSource.MANUAL) {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("random_theme_on_startup"),
                            title = { Text(stringResource(R.string.random_theme_on_startup)) },
                            description = stringResource(R.string.random_theme_on_startup_desc),
                            icon = { Icon(painterResource(R.drawable.shuffle), null) },
                            checked = randomThemeOnStartup,
                            onCheckedChange = onRandomThemeOnStartupChange,
                        )
                    }

                    item(visible = themeColorSource == ThemeColorSource.MANUAL || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("color_palette", "palette_picker"),
                            title = { Text(stringResource(R.string.color_palette)) },
                            description = stringResource(R.string.customize_theme_colors),
                            icon = { Icon(painterResource(R.drawable.format_paint), null) },
                            onClick = { navController.navigate("settings/appearance/palette_picker") },
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("app_icon"),
                            title = { Text(stringResource(R.string.app_icon)) },
                            description = stringResource(R.string.app_icon_description),
                            icon = { Icon(painterResource(R.drawable.app_icon_small), null) },
                            onClick = { navController.navigate("settings/appearance/icon") },
                        )
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("dark_theme"),
                        ) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.dark_theme)) },
                                icon = { Icon(painterResource(R.drawable.dark_mode), null) },
                                selectedValue = darkMode,
                                onValueSelected = onDarkModeChange,
                                valueText = {
                                    when (it) {
                                        DarkMode.ON -> stringResource(R.string.dark_theme_on)
                                        DarkMode.OFF -> stringResource(R.string.dark_theme_off)
                                        DarkMode.AUTO -> stringResource(R.string.dark_theme_follow_system)
                                    }
                                },
                            )
                        }
                    }

                    item(visible = useDarkTheme) {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("pure_black"),
                            title = { Text(stringResource(R.string.pure_black)) },
                            icon = { Icon(painterResource(R.drawable.contrast), null) },
                            checked = pureBlack,
                            onCheckedChange = onPureBlackChange,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("disable_blur"),
                            title = { Text(stringResource(R.string.disable_blur)) },
                            description = stringResource(R.string.disable_blur_desc),
                            icon = { Icon(painterResource(R.drawable.blur_off), null) },
                            checked = disableBlur,
                            onCheckedChange = onDisableBlurChange,
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("blur_intensity"),
                            title = { Text(stringResource(R.string.blur_intensity)) },
                            description = stringResource(R.string.blur_intensity_value, blurRadius.roundToInt()),
                            icon = { Icon(painterResource(R.drawable.blur_on), null) },
                            isEnabled = !disableBlur,
                            content = {
                                Spacer(modifier = Modifier.height(10.dp))
                                Slider(
                                    value = blurRadius,
                                    onValueChange = onBlurRadiusChange,
                                    valueRange = 0f..64f,
                                    steps = 63,
                                    enabled = !disableBlur,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("liquid_glass_customisation"),
                            title = { Text(stringResource(R.string.studio_glass_details)) },
                            description = stringResource(R.string.liquid_glass_customisation_subtitle),
                            icon = { Icon(painterResource(R.drawable.palette), null) },
                            onClick = { navController.navigate("settings/appearance_studio/glass") },
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("theme_creator"),
                            title = { Text(stringResource(R.string.studio_theme_creator_short)) },
                            icon = { Icon(painterResource(R.drawable.palette), null) },
                            onClick = { navController.navigate("settings/appearance/theme_creator") },
                        )
                    }
                }

                AppearanceDetailPage.DISPLAY -> PreferenceGroup(title = stringResource(page.title)) {
                    item {
                        // UI Scale v16.0-alpha1 - Source: ArchiveTune v18.0 AppearanceSettings.kt:599-625
                        val (uiScale, onUiScaleChange) = rememberPreference(UiScaleFactorKey, defaultValue = 1.0f)

                        Column(modifier = preferencePositions.modifierFor("ui_scale")) {
                            PreferenceEntry(
                                title = { Text(stringResource(R.string.ui_scale)) },
                                description = stringResource(R.string.ui_scale_desc),
                                icon = { Icon(painterResource(R.drawable.text_fields), null) },
                                content = {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Slider(
                                        value = uiScale,
                                        onValueChange = { v ->
                                            onUiScaleChange((v * 100f).roundToInt() / 100f)
                                        },
                                        valueRange = 0.85f..1.30f,
                                        steps = 44,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Text(
                                        text = stringResource(R.string.ui_scale_value, (uiScale * 100f).roundToInt()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 56.dp, top = 4.dp),
                                    )
                                },
                            )
                        }
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("font_preference"),
                        ) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.font_preference)) },
                                description = stringResource(R.string.font_preference_desc),
                                icon = { Icon(painterResource(R.drawable.text_fields), null) },
                                selectedValue = fontPreference,
                                onValueSelected = onFontPreferenceSelected,
                                valueText = {
                                    when (it) {
                                        AppFontPreference.DEFAULT -> stringResource(R.string.font_preference_default)
                                        AppFontPreference.SYSTEM -> stringResource(R.string.font_preference_system)
                                        AppFontPreference.CUSTOM -> stringResource(R.string.font_preference_custom)
                                    }
                                },
                            )
                        }
                    }

                    item(visible = fontPreference == AppFontPreference.CUSTOM || scrollTo == "custom_font") {
                        val customFontDescription =
                            if (customFontName.isNotBlank()) {
                                customFontName
                            } else if (customFontUri.isBlank()) {
                                stringResource(R.string.custom_font_desc)
                            } else {
                                customFontUri
                            }
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("custom_font"),
                            title = { Text(stringResource(R.string.custom_font)) },
                            description = customFontDescription,
                            icon = { Icon(painterResource(R.drawable.text_fields), null) },
                            onClick = pickCustomFont,
                        )
                    }

                    item {
                        val (enabled, setEnabled) = rememberPreference(HideStatusBarKey, false)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("hide_status_bar"),
                            title = { Text(stringResource(R.string.hide_status_bar)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }

                    item {
                        val (enabled, setEnabled) = rememberPreference(HideScrollbarKey, false)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("hide_scrollbar"),
                            title = { Text(stringResource(R.string.hide_scrollbar)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }

                    item {
                        val (enabled, setEnabled) = rememberPreference(TabletModeEnabledKey, false)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("tablet_mode"),
                            title = { Text(stringResource(R.string.tablet_mode)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("app_language"),
                            title = { Text(stringResource(R.string.app_language)) },
                            icon = { Icon(painterResource(R.drawable.language), null) },
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_APP_LOCALE_SETTINGS,
                                            android.net.Uri.fromParts("package", context.packageName, null),
                                        ),
                                    )
                                } else {
                                    navController.navigate("settings/content?scrollTo=app_language")
                                }
                            },
                        )
                    }
                }

                AppearanceDetailPage.MOTION -> PreferenceGroup(title = stringResource(page.title)) {
                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("disable_animations", "motion_profile"),
                        ) {
                            SwitchPreference(
                                title = { Text(stringResource(R.string.disable_animations)) },
                                description = stringResource(R.string.disable_animations_desc),
                                icon = { Icon(painterResource(R.drawable.animation), null) },
                                checked = disableAnimations,
                                onCheckedChange = onDisableAnimationsChange,
                            )
                        }
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("force_high_refresh_rate"),
                            title = { Text(stringResource(R.string.force_high_refresh_rate)) },
                            description =
                                stringResource(
                                    R.string.max_supported_refresh_rate,
                                    supportedHighestFps.roundToInt(),
                                ),
                            icon = { Icon(painterResource(R.drawable.speed), null) },
                            checked = forceHighRefreshRate,
                            onCheckedChange = onForceHighRefreshRateChange,
                            isEnabled = isHighRefreshRateSupported,
                        )
                    }

                    item {
                        val (enabled, setEnabled) = rememberPreference(EnableHapticFeedbackKey, true)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("haptics"),
                            title = { Text(stringResource(R.string.haptics)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }

                    item {
                        Column(modifier = preferencePositions.modifierFor("back_animation_style")) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.back_animation_style)) },
                                icon = { Icon(painterResource(R.drawable.arrow_back), null) },
                                selectedValue = backAnimationStyle,
                                onValueSelected = onBackAnimationStyleChange,
                                valueText = {
                                    when (it) {
                                        BackAnimationStyle.DEFAULT -> stringResource(R.string.back_animation_style_default)
                                        BackAnimationStyle.PREDICTIVE -> stringResource(R.string.back_animation_style_predictive)
                                    }
                                },
                            )
                        }
                    }
                }

                AppearanceDetailPage.PLAYER -> PreferenceGroup(title = stringResource(page.title)) {
                    item {
                        androidx.compose.foundation.layout.Box(modifier = preferencePositions.modifierFor("player_design_style")) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.player_design_style)) },
                                icon = { Icon(painterResource(R.drawable.palette), null) },
                                selectedValue = playerDesignStyle,
                                onValueSelected = onPlayerDesignStyleChange,
                                availableValues = SelectablePlayerDesignStyles,
                            valueText = {
                                when (it) {
                                    PlayerDesignStyle.V1 -> stringResource(R.string.player_design_v1)
                                    PlayerDesignStyle.V2 -> stringResource(R.string.player_design_v2)
                                    PlayerDesignStyle.V3 -> stringResource(R.string.player_design_v3)
                                    PlayerDesignStyle.V4 -> stringResource(R.string.player_design_v4)
                                    PlayerDesignStyle.V5 -> stringResource(R.string.player_design_v5)
                                    PlayerDesignStyle.V6 -> stringResource(R.string.player_design_v6)
                                    PlayerDesignStyle.V7 -> stringResource(R.string.player_design_v7)
                                    PlayerDesignStyle.V8 -> stringResource(R.string.player_design_v8)
                                    PlayerDesignStyle.V9 -> stringResource(R.string.player_design_v9)
                                    PlayerDesignStyle.V10 -> stringResource(R.string.player_design_v10)
                                    PlayerDesignStyle.APPLE_MUSIC -> stringResource(R.string.player_design_apple_music)
                                    PlayerDesignStyle.BITCHORD -> stringResource(R.string.player_design_bitchord)
                                    PlayerDesignStyle.TIKTOK -> stringResource(R.string.player_design_tiktok)
                                    PlayerDesignStyle.SIMPMUSIC -> stringResource(R.string.player_design_simpmusic)
                                    PlayerDesignStyle.SPATIALFLOW -> stringResource(R.string.player_design_spatialflow)
                                    PlayerDesignStyle.LOOPER -> stringResource(R.string.player_design_looper)
                                }
                            },
                            )
                        }
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("show_player_volume_bar"),
                            title = { Text(stringResource(R.string.show_player_volume_bar)) },
                            description =
                                if (isVolumeBarSupported) {
                                    null
                                } else {
                                    stringResource(R.string.dependency_player_volume_bar)
                                },
                            icon = { Icon(painterResource(R.drawable.volume_up), null) },
                            checked = showPlayerVolumeBar,
                            onCheckedChange = onShowPlayerVolumeBarChange,
                            isEnabled = isVolumeBarSupported,
                        )
                    }

                    item {
                        val activeStyleLabel =
                            stringResource(
                                moe.rukamori.archivetune.ui.screens.settings.studio.playerDesignStyleLabelRes(
                                    playerDesignStyle,
                                ),
                            )
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("player_background_style"),
                        ) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.player_background_style)) },
                                description =
                                    if (isPlayerBackgroundCustomizationEnabled) {
                                        null
                                    } else {
                                        stringResource(
                                            R.string.dependency_player_style_custom_locked,
                                            activeStyleLabel,
                                        )
                                    },
                                icon = { Icon(painterResource(R.drawable.gradient), null) },
                                selectedValue = playerBackground,
                                onValueSelected = { selectedBackground ->
                                    onPlayerBackgroundChange(selectedBackground)
                                    when {
                                        selectedBackground == PlayerBackgroundStyle.CUSTOM -> {
                                            onLyricsBackgroundChange(LyricsBackgroundStyle.CUSTOM)
                                        }

                                        configuredLyricsBackground == LyricsBackgroundStyle.CUSTOM -> {
                                            onLyricsBackgroundChange(LyricsBackgroundStyle.DEFAULT)
                                        }
                                    }
                                },
                                isEnabled = isPlayerBackgroundCustomizationEnabled,
                                valueText = {
                                    stringResource(
                                        moe.rukamori.archivetune.ui.screens.settings.studio.playerBackgroundStyleLabelRes(
                                            it,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("lyrics_background_style"),
                        ) {
                            ListPreference(
                                title = { Text(stringResource(R.string.lyrics_background_style)) },
                                icon = { Icon(painterResource(R.drawable.lyrics), null) },
                                selectedValue = lyricsBackground,
                                values = availableLyricsBackgroundStyles,
                                onValueSelected = onLyricsBackgroundChange,
                                isEnabled = playerBackground != PlayerBackgroundStyle.CUSTOM,
                                valueText = {
                                    stringResource(
                                        moe.rukamori.archivetune.ui.screens.settings.studio.lyricsBackgroundStyleLabelRes(
                                            it,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    item(visible = playerBackground == PlayerBackgroundStyle.CUSTOM && isPlayerBackgroundCustomizationEnabled) {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("customized_background"),
                            title = { Text(stringResource(R.string.customized_background)) },
                            icon = { Icon(painterResource(R.drawable.image), null) },
                            onClick = { navController.navigate("customize_background") },
                        )
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("mini_player_background_style"),
                        ) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.mini_player_background_style)) },
                                icon = { Icon(painterResource(R.drawable.gradient), null) },
                                selectedValue = miniPlayerBackground,
                                onValueSelected = onMiniPlayerBackgroundChange,
                                valueText = {
                                    stringResource(
                                        moe.rukamori.archivetune.ui.screens.settings.studio.miniPlayerBackgroundStyleLabelRes(
                                            it,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("hide_player_thumbnail"),
                            title = { Text(stringResource(R.string.hide_player_thumbnail)) },
                            description = stringResource(R.string.hide_player_thumbnail_desc),
                            icon = { Icon(painterResource(R.drawable.hide_image), null) },
                            checked = hidePlayerThumbnail,
                            onCheckedChange = onHidePlayerThumbnailChange,
                        )
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("thumbnail_corner_radius"),
                        ) {
                            ThumbnailCornerRadiusSelectorButton(
                                onRadiusSelected = {},
                            )
                        }
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("crop_thumbnail_to_square"),
                        ) {
                            SwitchPreference(
                                title = { Text(stringResource(R.string.crop_thumbnail_to_square)) },
                                description = stringResource(R.string.crop_thumbnail_to_square_desc),
                                icon = { Icon(painterResource(R.drawable.image), null) },
                                checked = cropThumbnailToSquare,
                                onCheckedChange = onCropThumbnailToSquareChange,
                            )
                        }
                    }

                    item {
                        PreferenceEntry(
                            title = { Text(stringResource(R.string.aod_customize_title)) },
                            description = stringResource(R.string.aod_customize_entry_desc),
                            icon = { Icon(painterResource(R.drawable.bedtime), null) },
                            onClick = { navController.navigate("settings/appearance/aod_customized") },
                        )
                    }

                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("player_buttons_style"),
                        ) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.player_buttons_style)) },
                                description =
                                    if (isPlayerStyleCustomizationEnabled) {
                                        null
                                    } else {
                                        stringResource(
                                            R.string.dependency_player_style_custom_locked,
                                            stringResource(
                                                moe.rukamori.archivetune.ui.screens.settings.studio.playerDesignStyleLabelRes(
                                                    playerDesignStyle,
                                                ),
                                            ),
                                        )
                                    },
                                icon = { Icon(painterResource(R.drawable.palette), null) },
                                selectedValue = playerButtonsStyle,
                                onValueSelected = onPlayerButtonsStyleChange,
                                isEnabled = isPlayerStyleCustomizationEnabled,
                                valueText = {
                                    when (it) {
                                        PlayerButtonsStyle.DEFAULT -> stringResource(R.string.default_style)
                                        PlayerButtonsStyle.SECONDARY -> stringResource(R.string.secondary_color_style)
                                    }
                                },
                            )
                        }
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("player_slider_style"),
                            title = { Text(stringResource(R.string.player_slider_style)) },
                            description = sliderStyleLabel(sliderStyle),
                            icon = { Icon(painterResource(R.drawable.sliders), null) },
                            onClick = {
                                showSliderOptionDialog = true
                            },
                            isEnabled = isPlayerStyleCustomizationEnabled,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("enable_swipe_thumbnail"),
                            title = { Text(stringResource(R.string.enable_swipe_thumbnail)) },
                            icon = { Icon(painterResource(R.drawable.swipe), null) },
                            checked = swipeThumbnail,
                            onCheckedChange = onSwipeThumbnailChange,
                        )
                    }

                    item(visible = swipeThumbnail) {
                        var showSensitivityDialog by rememberSaveable { mutableStateOf(false) }

                        if (showSensitivityDialog) {
                            var tempSensitivity by remember { mutableFloatStateOf(swipeSensitivity) }

                            DefaultDialog(
                                onDismiss = {
                                    tempSensitivity = swipeSensitivity
                                    showSensitivityDialog = false
                                },
                                buttons = {
                                    TextButton(
                                        onClick = {
                                            tempSensitivity = 0.73f
                                        },
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Text(stringResource(R.string.reset))
                                    }

                                    Spacer(modifier = Modifier.weight(1f))

                                    TextButton(
                                        onClick = {
                                            tempSensitivity = swipeSensitivity
                                            showSensitivityDialog = false
                                        },
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Text(stringResource(android.R.string.cancel))
                                    }
                                    TextButton(
                                        onClick = {
                                            onSwipeSensitivityChange(tempSensitivity)
                                            showSensitivityDialog = false
                                        },
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Text(stringResource(android.R.string.ok))
                                    }
                                },
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(16.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.swipe_sensitivity),
                                        style = MaterialTheme.typography.headlineSmall,
                                        modifier = Modifier.padding(bottom = 16.dp),
                                    )

                                    Text(
                                        text = stringResource(R.string.sensitivity_percentage, (tempSensitivity * 100).roundToInt()),
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.padding(bottom = 16.dp),
                                    )

                                    Slider(
                                        value = tempSensitivity,
                                        onValueChange = { tempSensitivity = it },
                                        valueRange = 0f..1f,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }

                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("swipe_sensitivity"),
                            title = { Text(stringResource(R.string.swipe_sensitivity)) },
                            description = stringResource(R.string.sensitivity_percentage, (swipeSensitivity * 100).roundToInt()),
                            icon = { Icon(painterResource(R.drawable.tune), null) },
                            onClick = { showSensitivityDialog = true },
                        )
                    }

                    item {
                        val (enabled, setEnabled) = rememberPreference(TikTokMainLyricsEnabledKey, false)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("tiktok_main_lyrics"),
                            title = { Text(stringResource(R.string.studio_tiktok_lyrics)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }
                }

                AppearanceDetailPage.HOME -> PreferenceGroup(title = stringResource(page.title)) {
                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("home_feed_style"),
                        ) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.home_feed_style)) },
                                icon = { Icon(painterResource(R.drawable.home_outlined), null) },
                                selectedValue = homeFeedStyle,
                                onValueSelected = setHomeFeedStyle,
                                valueText = {
                                    when (it) {
                                        HomeFeedStyle.STANDARD -> stringResource(R.string.home_feed_style_standard)
                                        HomeFeedStyle.COMPACT -> stringResource(R.string.home_feed_style_compact)
                                        HomeFeedStyle.GALLERY -> stringResource(R.string.home_feed_style_gallery)
                                        HomeFeedStyle.NOW -> stringResource(R.string.home_feed_style_now)
                                        HomeFeedStyle.COVERS -> stringResource(R.string.home_feed_style_covers)
                                    }
                                },
                            )
                        }
                    }

                    item {
                        Box(modifier = preferencePositions.modifierFor("quick_picks_display_mode")) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.quick_picks_display_mode)) },
                                icon = { Icon(painterResource(R.drawable.grid_view), null) },
                                selectedValue = quickPicksDisplayMode,
                                onValueSelected = onQuickPicksDisplayModeChange,
                                valueText = {
                                    when (it) {
                                        QuickPicksDisplayMode.CARD -> stringResource(R.string.quick_picks_display_mode_card)
                                        QuickPicksDisplayMode.LIST -> stringResource(R.string.quick_picks_display_mode_list)
                                        QuickPicksDisplayMode.GRID -> stringResource(R.string.quick_picks_display_mode_grid)
                                        QuickPicksDisplayMode.COVER_STRIP -> stringResource(R.string.quick_picks_display_mode_cover_strip)
                                        QuickPicksDisplayMode.MOSAIC -> stringResource(R.string.quick_picks_display_mode_mosaic)
                                    }
                                },
                            )
                        }
                    }

                    item {
                        Box(modifier = preferencePositions.modifierFor("default_open_tab")) {
                            EnumListPreference(
                                title = { Text(stringResource(R.string.default_open_tab)) },
                                icon = { Icon(painterResource(R.drawable.nav_bar), null) },
                                selectedValue = defaultOpenTab,
                                onValueSelected = onDefaultOpenTabChange,
                                valueText = {
                                    when (it) {
                                        NavigationTab.HOME -> stringResource(R.string.home)
                                        NavigationTab.SEARCH -> stringResource(R.string.search)
                                        NavigationTab.LIBRARY -> stringResource(R.string.filter_library)
                                    }
                                },
                            )
                        }
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("show_home_category_chips"),
                            title = { Text(stringResource(R.string.show_home_category_chips)) },
                            description = stringResource(R.string.show_home_category_chips_desc),
                            icon = { Icon(painterResource(R.drawable.home_outlined), null) },
                            checked = showHomeCategoryChips,
                            onCheckedChange = onShowHomeCategoryChipsChange,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("show_mix_song_titles"),
                            title = { Text(stringResource(R.string.show_mix_song_titles)) },
                            description = stringResource(R.string.show_mix_song_titles_desc),
                            icon = { Icon(painterResource(R.drawable.queue_music), null) },
                            checked = showMixSongTitles,
                            onCheckedChange = onShowMixSongTitlesChange,
                        )
                    }

                    item {
                        val (enabled, setEnabled) = rememberPreference(MinimalHomeModeKey, false)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("minimal_home_mode"),
                            title = { Text(stringResource(R.string.minimal_home_mode)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("extras"),
                            title = { Text(stringResource(R.string.studio_card_visibility)) },
                            icon = { Icon(painterResource(R.drawable.grid_view), null) },
                            onClick = { navController.navigate("settings/appearance/extras") },
                        )
                    }
                }

                AppearanceDetailPage.LIBRARY -> PreferenceGroup(title = stringResource(page.title)) {
                    item {
                        val (enabled, setEnabled) = rememberPreference(LargeAlbumCoverKey, false)
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("album_large_cover"),
                            title = { Text(stringResource(R.string.album_large_cover)) },
                            checked = enabled,
                            onCheckedChange = setEnabled,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("backdrop_blur"),
                            title = { Text(stringResource(R.string.album_backdrop)) },
                            description = stringResource(R.string.album_backdrop_desc),
                            icon = { Icon(painterResource(R.drawable.blur_on), null) },
                            checked = backdropEnabled,
                            onCheckedChange = onBackdropEnabledChange,
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("backdrop_blur_amount"),
                            title = { Text(stringResource(R.string.backdrop_blur_amount)) },
                            description = stringResource(R.string.backdrop_blur_amount_value, backdropBlurAmount),
                            icon = { Icon(painterResource(R.drawable.blur_on), null) },
                            isEnabled = backdropEnabled,
                            content = {
                                Spacer(modifier = Modifier.height(10.dp))
                                Slider(
                                    value = backdropBlurAmount.toFloat(),
                                    onValueChange = { onBackdropBlurAmountChange(it.roundToInt()) },
                                    valueRange = 0f..100f,
                                    steps = 19,
                                    enabled = backdropEnabled,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                        )
                    }

                    item {
                        Box(modifier = preferencePositions.modifierFor("default_lib_chips")) {
                            ListPreference(
                                title = { Text(stringResource(R.string.default_lib_chips)) },
                                icon = { Icon(painterResource(R.drawable.tab), null) },
                                selectedValue = defaultChip,
                                values = DefaultLibraryFilterOrder,
                                valueText = {
                                    when (it) {
                                        LibraryFilter.SONGS -> stringResource(R.string.songs)
                                        LibraryFilter.ARTISTS -> stringResource(R.string.artists)
                                        LibraryFilter.ALBUMS -> stringResource(R.string.albums)
                                        LibraryFilter.PLAYLISTS -> stringResource(R.string.playlists)
                                        LibraryFilter.PODCASTS -> stringResource(R.string.podcast)
                                        LibraryFilter.SPOTIFY -> stringResource(R.string.spotify_playlists)
                                        LibraryFilter.SOUNDCLOUD -> stringResource(R.string.filter_soundcloud)
                                        LibraryFilter.LIBRARY -> stringResource(R.string.filter_library)
                                    }
                                },
                                onValueSelected = onDefaultChipChange,
                            )
                        }
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("arrange_library_chips"),
                            title = { Text(stringResource(R.string.arrange_library_chips)) },
                            description = stringResource(R.string.arrange_library_chips_desc),
                            icon = { Icon(painterResource(R.drawable.tab), null) },
                            onClick = { showLibraryChipOrderDialog = true },
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("arrange_playlist_tags"),
                            title = { Text(stringResource(R.string.arrange_playlist_tags)) },
                            description = stringResource(R.string.arrange_playlist_tags_desc),
                            icon = { Icon(painterResource(R.drawable.style), null) },
                            onClick = { showPlaylistTagOrderDialog = true },
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("manage_playlist_tags"),
                            title = { Text(stringResource(R.string.manage_playlist_tags)) },
                            description = stringResource(R.string.manage_playlist_tags_desc),
                            icon = { Icon(painterResource(R.drawable.style), null) },
                            onClick = { showTagsManagementDialog = true },
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("show_tags_in_library"),
                            title = { Text(stringResource(R.string.show_tags_in_library)) },
                            description = stringResource(R.string.show_tags_in_library_desc),
                            icon = { Icon(painterResource(R.drawable.filter_alt), null) },
                            checked = showTagsInLibrary,
                            onCheckedChange = onShowTagsInLibraryChange,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("swipe_to_song"),
                            title = { Text(stringResource(R.string.swipe_song_to_add)) },
                            icon = { Icon(painterResource(R.drawable.swipe), null) },
                            checked = swipeToSong,
                            onCheckedChange = onSwipeToSongChange,
                        )
                    }

                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("extras"),
                            title = { Text(stringResource(R.string.studio_card_visibility)) },
                            icon = { Icon(painterResource(R.drawable.grid_view), null) },
                            onClick = { navController.navigate("settings/appearance/extras") },
                        )
                    }
                }

                AppearanceDetailPage.GLASS -> LiquidGlassPreferences(preferencePositions)
            }
        }
    }
}

@Composable
fun ApplyRefreshRate(
    isEnabled: Boolean,
    targetFps: Float,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val requestedFps = if (isEnabled) targetFps else DEFAULT_REFRESH_RATE_REQUEST

    DisposableEffect(view, activity, requestedFps) {
        applyRefreshRate(
            view = view,
            activity = activity,
            requestedFps = requestedFps,
        )

        onDispose {
            applyRefreshRate(
                view = view,
                activity = activity,
                requestedFps = DEFAULT_REFRESH_RATE_REQUEST,
            )
        }
    }
}

@Composable
private fun rememberSupportedHighestFps(): Float {
    val view = LocalView.current

    return remember(view) {
        val display = view.display
        display
            ?.supportedModes
            ?.maxOfOrNull { mode -> mode.refreshRate }
            ?: display?.refreshRate
            ?: DEFAULT_STANDARD_REFRESH_RATE_FPS
    }
}

private fun applyRefreshRate(
    view: View,
    activity: Activity?,
    requestedFps: Float,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
        view.setRequestedFrameRate(requestedFps)
        return
    }

    activity?.window?.let { window ->
        val attributes = window.attributes
        if (attributes.preferredRefreshRate != requestedFps) {
            attributes.preferredRefreshRate = requestedFps
            window.attributes = attributes
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

private const val HIGH_REFRESH_RATE_THRESHOLD_FPS = 60.5f
private const val DEFAULT_STANDARD_REFRESH_RATE_FPS = 60f
private const val DEFAULT_REFRESH_RATE_REQUEST = 0f

@Composable
private fun SliderStyleOptionCard(
    sliderStyle: SliderStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderValue by remember {
        mutableFloatStateOf(0.5f)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .border(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(16.dp),
                ).clickable(onClick = onClick)
                .padding(16.dp),
    ) {
        StyledPlaybackSlider(
            sliderStyle = sliderStyle,
            value = sliderValue,
            valueRange = 0f..1f,
            onValueChange = { sliderValue = it },
            onValueChangeFinished = {},
            activeColor = MaterialTheme.colorScheme.primary,
            isPlaying = true,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
        )

        Text(
            text = sliderStyleLabel(sliderStyle),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun sliderStyleLabel(sliderStyle: SliderStyle): String =
    when (sliderStyle) {
        SliderStyle.Standard -> stringResource(R.string.slider_style_standard)
        SliderStyle.Wavy -> stringResource(R.string.slider_style_wavy)
        SliderStyle.Thick -> stringResource(R.string.slider_style_thick)
        SliderStyle.Circular -> stringResource(R.string.slider_style_circular)
        SliderStyle.Simple -> stringResource(R.string.slider_style_simple)
    }

enum class DarkMode {
    ON,
    OFF,
    AUTO,
}

enum class NavigationTab {
    HOME,
    SEARCH,
    LIBRARY,
}

enum class PlayerTextAlignment {
    SIDED,
    CENTER,
}

enum class LyricsPosition {
    LEFT,
    CENTER,
    RIGHT,
}


// Legacy styles (Classic, Modern, Minimal, Little, Expressive) are hidden from the picker
// and migrated to the default style on startup (see App.migrateRemovedPlayerStyles).
internal val SelectablePlayerDesignStyles: List<PlayerDesignStyle> =
    PlayerDesignStyle.entries.filterNot { it in RemovedPlayerDesignStyles }
