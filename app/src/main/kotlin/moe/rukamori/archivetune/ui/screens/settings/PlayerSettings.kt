/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.google.common.collect.ImmutableList
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ArtistSeparatorsKey
import moe.rukamori.archivetune.constants.AudioNormalizationKey
import moe.rukamori.archivetune.constants.AudioOffload
import moe.rukamori.archivetune.constants.AudioQuality
import moe.rukamori.archivetune.constants.AudioQualityKey
import moe.rukamori.archivetune.constants.AutoDownloadOnLikeKey
import moe.rukamori.archivetune.constants.AutoSkipNextOnErrorKey
import moe.rukamori.archivetune.constants.AutoStartOnBluetoothKey
import moe.rukamori.archivetune.constants.BitPerfectNativeRateKey
import moe.rukamori.archivetune.constants.BitPerfectOutputKey
import moe.rukamori.archivetune.constants.CrossfadeDurationKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeGaplessKey
import moe.rukamori.archivetune.constants.AutoMixModeKey
import moe.rukamori.archivetune.constants.SmartDjAutomixEnabledKey
import moe.rukamori.archivetune.constants.DeviceMutePlaybackRecoveryVolumeKey
import moe.rukamori.archivetune.constants.DolbyFfmpegDecoderKey
import moe.rukamori.archivetune.constants.ExternalDownloaderEnabledKey
import moe.rukamori.archivetune.constants.ExternalDownloaderPackageKey
import moe.rukamori.archivetune.constants.FloatDspEnabledKey
import moe.rukamori.archivetune.constants.HISTORY_DURATION_DEFAULT
import moe.rukamori.archivetune.constants.HistoryDuration
import moe.rukamori.archivetune.constants.LastwaveAudioProcessingKey
import moe.rukamori.archivetune.constants.PauseOnDeviceMuteKey
import moe.rukamori.archivetune.constants.PermanentShuffleKey
import moe.rukamori.archivetune.constants.PersistentQueueKey
import moe.rukamori.archivetune.constants.PreventAudioInterruptionsKey
import moe.rukamori.archivetune.constants.ReplayGainMode
import moe.rukamori.archivetune.constants.ReplayGainModeKey
import moe.rukamori.archivetune.constants.SeekExtraSeconds
import moe.rukamori.archivetune.constants.SkipSilenceKey
import moe.rukamori.archivetune.constants.StopMusicOnTaskClearKey
import moe.rukamori.archivetune.constants.TryptifyAudioProcessingKey
import moe.rukamori.archivetune.constants.UsbExclusiveAudioKey
import moe.rukamori.archivetune.constants.WakelockKey
import moe.rukamori.archivetune.ui.menu.EqualizerDialog
import moe.rukamori.archivetune.sponsorblock.DEFAULT_SPONSOR_BLOCK_API_URL
import moe.rukamori.archivetune.ui.component.ArtistSeparatorsDialog
import moe.rukamori.archivetune.ui.component.CrossfadeSliderPreference
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.ListPreference
import moe.rukamori.archivetune.ui.component.MultiSelectListPreference
import moe.rukamori.archivetune.ui.component.NumberPickerPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.PreferenceGroupScope
import moe.rukamori.archivetune.ui.component.SliderPreference
import moe.rukamori.archivetune.constants.ShowCastInPlayerMenuKey
import moe.rukamori.archivetune.constants.ShowConnectInPlayerKey
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.component.TextFieldDialog
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.PlaybackPerformanceSettingsUiState
import moe.rukamori.archivetune.viewmodels.PlaybackPerformanceSettingsViewModel
import moe.rukamori.archivetune.viewmodels.SponsorBlockCategoryUiModel
import moe.rukamori.archivetune.viewmodels.SponsorBlockSettingsScreenState
import moe.rukamori.archivetune.viewmodels.SponsorBlockSettingsViewModel

private val PRO_AUDIOPHILE_SCROLL_KEYS =
    setOf(
        "pro_audiophile",
        "audiophile",
        "equalizer",
        "smart_dj_automix",
        "smart_dj_automix_mode",
        "replay_gain",
        "bit_perfect_output",
        "bit_perfect_native_rate",
        "float_dsp",
        "usb_exclusive_audio",
        "audio_offload",
        "tryptify_audio_processing",
        "lastwave_audio_processing",
        "dolby_ffmpeg_decoder",
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettings(
    navController: NavController,
    scrollTo: String? = null,
) {
    val (showCast, setShowCast) = rememberPreference(ShowCastInPlayerMenuKey, true)
    val (showConnectInPlayer, setShowConnectInPlayer) = rememberPreference(ShowConnectInPlayerKey, true)
    val (pinnedActionsRaw, onPinnedActionsRawChange) =
        rememberPreference(
            moe.rukamori.archivetune.constants.PlayerMenuPinnedActionsKey,
            defaultValue = moe.rukamori.archivetune.constants.DEFAULT_PLAYER_MENU_PINNED_ACTIONS,
        )
    val configuredPinnedActions =
        remember(pinnedActionsRaw) {
            moe.rukamori.archivetune.ui.menu.parsePinnedPlayerMenuActions(pinnedActionsRaw)
        }
    var showCustomizePinnedActionsDialog by rememberSaveable {
        mutableStateOf(false)
    }
    var proAudiophileExpanded by rememberSaveable {
        mutableStateOf(scrollTo in PRO_AUDIOPHILE_SCROLL_KEYS)
    }
    var showEqualizerDialog by rememberSaveable {
        mutableStateOf(false)
    }
    val equalizerContext = LocalContext.current
    val systemEqualizerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val scrollState = rememberScrollState()
    val preferencePositions = rememberPreferencePositions()
    androidx.compose.runtime.LaunchedEffect(scrollTo) {
        if (scrollTo in PRO_AUDIOPHILE_SCROLL_KEYS) {
            proAudiophileExpanded = true
        }
        preferencePositions.scrollToKey(scrollTo, scrollState)
    }
    val playbackPerformanceSettingsViewModel: PlaybackPerformanceSettingsViewModel =
        hiltViewModel()
    val playbackPerformanceSettingsState by
        playbackPerformanceSettingsViewModel.uiState.collectAsStateWithLifecycle()
    val onLowDataModeChange =
        remember(playbackPerformanceSettingsViewModel) {
            playbackPerformanceSettingsViewModel::onLowDataModeChange
        }
    val onPreloadNextSongChange =
        remember(playbackPerformanceSettingsViewModel) {
            playbackPerformanceSettingsViewModel::onPreloadNextSongChange
        }
    val onPlaybackPerformanceRetry =
        remember(playbackPerformanceSettingsViewModel) {
            playbackPerformanceSettingsViewModel::retry
        }
    val sponsorBlockSettingsViewModel: SponsorBlockSettingsViewModel = hiltViewModel()
    val sponsorBlockSettingsState by
        sponsorBlockSettingsViewModel.uiState.collectAsStateWithLifecycle()
    val onSponsorBlockEnabledChange =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onEnabledChange
        }
    val onSponsorBlockCategorySheetOpen =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategorySheetOpen
        }
    val onSponsorBlockCategorySheetDismiss =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategorySheetDismiss
        }
    val onSponsorBlockCategoryCheckedChange =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategoryOptionCheckedChange
        }
    val onSponsorBlockCategorySelectionConfirm =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onCategorySelectionConfirm
        }
    val onSponsorBlockApiUrlEditorOpen =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlEditorOpen
        }
    val onSponsorBlockApiUrlEditorDismiss =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlEditorDismiss
        }
    val onSponsorBlockApiUrlDraftChange =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlDraftChange
        }
    val onSponsorBlockApiUrlConfirm =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::onApiUrlConfirm
        }
    val onSponsorBlockRetry =
        remember(sponsorBlockSettingsViewModel) {
            sponsorBlockSettingsViewModel::retry
        }
    val (audioQuality, onAudioQualityChange) =
        rememberEnumPreference(
            AudioQualityKey,
            defaultValue = AudioQuality.AUTO,
        )
    val (persistentQueue, onPersistentQueueChange) =
        rememberPreference(
            PersistentQueueKey,
            defaultValue = true,
        )
    val (permanentShuffle, onPermanentShuffleChange) =
        rememberPreference(
            PermanentShuffleKey,
            defaultValue = false,
        )
    val (skipSilence, onSkipSilenceChange) =
        rememberPreference(
            SkipSilenceKey,
            defaultValue = false,
        )
    val (audioNormalization, onAudioNormalizationChange) =
        rememberPreference(
            AudioNormalizationKey,
            defaultValue = true,
        )
    val (audioOffload, onAudioOffloadChange) =
        rememberPreference(
            AudioOffload,
            defaultValue = false,
        )

    val (seekExtraSeconds, onSeekExtraSeconds) =
        rememberPreference(
            SeekExtraSeconds,
            defaultValue = false,
        )

    val (autoDownloadOnLike, onAutoDownloadOnLikeChange) =
        rememberPreference(
            AutoDownloadOnLikeKey,
            defaultValue = false,
        )
    val (autoSkipNextOnError, onAutoSkipNextOnErrorChange) =
        rememberPreference(
            AutoSkipNextOnErrorKey,
            defaultValue = false,
        )
    val (pauseOnDeviceMute, onPauseOnDeviceMuteChange) =
        rememberPreference(
            PauseOnDeviceMuteKey,
            defaultValue = false,
        )
    val (preventAudioInterruptions, onPreventAudioInterruptionsChange) =
        rememberPreference(
            PreventAudioInterruptionsKey,
            defaultValue = false,
        )
    val (
        deviceMutePlaybackRecoveryVolume,
        onDeviceMutePlaybackRecoveryVolumeChange,
    ) =
        rememberPreference(
            DeviceMutePlaybackRecoveryVolumeKey,
            defaultValue = 0,
        )

    val (stopMusicOnTaskClear, onStopMusicOnTaskClearChange) =
        rememberPreference(
            StopMusicOnTaskClearKey,
            defaultValue = false,
        )
    val (historyDuration, onHistoryDurationChange) =
        rememberPreference(
            HistoryDuration,
            defaultValue = HISTORY_DURATION_DEFAULT,
        )

    val (crossfadeEnabled, onCrossfadeEnabledChange) =
        rememberPreference(
            CrossfadeEnabledKey,
            defaultValue = false,
        )
    val (crossfadeDurationSeconds, onCrossfadeDurationSecondsChange) =
        rememberPreference(
            CrossfadeDurationKey,
            defaultValue = 5f,
        )
    val (crossfadeGapless, onCrossfadeGaplessChange) =
        rememberPreference(
            CrossfadeGaplessKey,
            defaultValue = true,
        )
    val (smartDjAutomixEnabled, onSmartDjAutomixEnabledChange) =
        rememberPreference(
            SmartDjAutomixEnabledKey,
            defaultValue = false,
        )
    val (autoMixMode, onAutoMixModeChange) =
        rememberPreference(
            AutoMixModeKey,
            defaultValue = "auto",
        )

    val (artistSeparators, onArtistSeparatorsChange) =
        rememberPreference(
            ArtistSeparatorsKey,
            defaultValue = ",;/&",
        )
    val (externalDownloaderEnabled, onExternalDownloaderEnabledChange) =
        rememberPreference(
            ExternalDownloaderEnabledKey,
            defaultValue = false,
        )
    val (externalDownloaderPackage, onExternalDownloaderPackageChange) =
        rememberPreference(
            ExternalDownloaderPackageKey,
            defaultValue = "",
        )

    val (wakelockEnabled, onWakelockChange) =
        rememberPreference(
            WakelockKey,
            defaultValue = false,
        )
    val (replayGainMode, onReplayGainModeChange) =
        rememberEnumPreference(
            ReplayGainModeKey,
            defaultValue = ReplayGainMode.OFF,
        )
    val (bitPerfectOutput, onBitPerfectOutputChange) =
        rememberPreference(
            BitPerfectOutputKey,
            defaultValue = false,
        )
    val (bitPerfectNativeRate, onBitPerfectNativeRateChange) =
        rememberPreference(
            BitPerfectNativeRateKey,
            defaultValue = false,
        )
    val (floatDspEnabled, onFloatDspEnabledChange) =
        rememberPreference(
            FloatDspEnabledKey,
            defaultValue = true,
        )
    val (usbExclusiveAudio, onUsbExclusiveAudioChange) =
        rememberPreference(
            UsbExclusiveAudioKey,
            defaultValue = false,
        )
    val (tryptifyAudioProcessing, onTryptifyAudioProcessingChange) =
        rememberPreference(
            TryptifyAudioProcessingKey,
            defaultValue = false,
        )
    val (lastwaveAudioProcessing, onLastwaveAudioProcessingChange) =
        rememberPreference(
            LastwaveAudioProcessingKey,
            defaultValue = false,
        )
    val (dolbyFfmpegDecoder, onDolbyFfmpegDecoderChange) =
        rememberPreference(
            DolbyFfmpegDecoderKey,
            defaultValue = false,
        )
    var showArtistSeparatorsDialog by remember { mutableStateOf(false) }
    var showExternalDownloaderPackageDialog by remember { mutableStateOf(false) }

    if (showEqualizerDialog) {
        EqualizerDialog(
            onDismiss = { showEqualizerDialog = false },
            openSystemEqualizer = {
                val intent =
                    Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, equalizerContext.packageName)
                        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                    }
                if (intent.resolveActivity(equalizerContext.packageManager) != null) {
                    systemEqualizerLauncher.launch(intent)
                }
            },
        )
    }

    if (showArtistSeparatorsDialog) {
        ArtistSeparatorsDialog(
            currentSeparators = artistSeparators,
            onDismiss = { showArtistSeparatorsDialog = false },
            onSave = { newSeparators ->
                onArtistSeparatorsChange(newSeparators)
                showArtistSeparatorsDialog = false
            },
        )
    }

    if (showExternalDownloaderPackageDialog) {
        TextFieldDialog(
            initialTextFieldValue =
                androidx.compose.ui.text.input
                    .TextFieldValue(externalDownloaderPackage),
            onDone = { pkg ->
                onExternalDownloaderPackageChange(pkg.trim())
                showExternalDownloaderPackageDialog = false
            },
            onDismiss = { showExternalDownloaderPackageDialog = false },
            singleLine = true,
            maxLines = 1,
        )
    }

    if (showCustomizePinnedActionsDialog) {
        moe.rukamori.archivetune.ui.component.ListDialog(
            onDismiss = { showCustomizePinnedActionsDialog = false },
        ) {
            item(key = "customize_header") {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Text(
                        text = stringResource(R.string.player_menu_quick_actions),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(R.string.player_menu_customize_hint),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(
                count = moe.rukamori.archivetune.ui.menu.PlayerMenuQuickAction.entries.size,
                key = { moe.rukamori.archivetune.ui.menu.PlayerMenuQuickAction.entries[it].name },
            ) { index ->
                val candidate = moe.rukamori.archivetune.ui.menu.PlayerMenuQuickAction.entries[index]
                val pinnedIdx = configuredPinnedActions.indexOf(candidate)
                val isPinned = pinnedIdx >= 0
                val canToggleOn =
                    isPinned ||
                        configuredPinnedActions.size < moe.rukamori.archivetune.ui.menu.MAX_PINNED_PLAYER_MENU_ACTIONS
                androidx.compose.foundation.layout.Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = canToggleOn) {
                                val next =
                                    moe.rukamori.archivetune.ui.menu.togglePinnedPlayerMenuAction(
                                        configuredPinnedActions,
                                        candidate,
                                    )
                                onPinnedActionsRawChange(
                                    moe.rukamori.archivetune.ui.menu.serializePinnedPlayerMenuActions(next),
                                )
                            }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(candidate.iconRes),
                        contentDescription = null,
                        tint =
                            if (isPinned) {
                                androidx.compose.material3.MaterialTheme.colorScheme.primary
                            } else {
                                androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(candidate.labelRes),
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        fontWeight =
                            if (isPinned) {
                                androidx.compose.ui.text.font.FontWeight.SemiBold
                            } else {
                                androidx.compose.ui.text.font.FontWeight.Normal
                            },
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isPinned) {
                        androidx.compose.material3.IconButton(
                            enabled = pinnedIdx > 0,
                            onClick = {
                                val next =
                                    moe.rukamori.archivetune.ui.menu.movePinnedPlayerMenuAction(
                                        configuredPinnedActions,
                                        pinnedIdx,
                                        pinnedIdx - 1,
                                    )
                                onPinnedActionsRawChange(
                                    moe.rukamori.archivetune.ui.menu.serializePinnedPlayerMenuActions(next),
                                )
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.arrow_upward),
                                contentDescription = stringResource(R.string.home_move_up),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        androidx.compose.material3.IconButton(
                            enabled = pinnedIdx < configuredPinnedActions.lastIndex,
                            onClick = {
                                val next =
                                    moe.rukamori.archivetune.ui.menu.movePinnedPlayerMenuAction(
                                        configuredPinnedActions,
                                        pinnedIdx,
                                        pinnedIdx + 1,
                                    )
                                onPinnedActionsRawChange(
                                    moe.rukamori.archivetune.ui.menu.serializePinnedPlayerMenuActions(next),
                                )
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.arrow_downward),
                                contentDescription = stringResource(R.string.home_move_down),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Icon(
                        painter = painterResource(if (isPinned) R.drawable.check else R.drawable.add),
                        contentDescription = null,
                        tint =
                            when {
                                isPinned -> androidx.compose.material3.MaterialTheme.colorScheme.primary
                                canToggleOn -> androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                                else -> androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                            },
                    )
                }
            }
            item(key = "customize_footer") {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            onPinnedActionsRawChange(
                                moe.rukamori.archivetune.constants.DEFAULT_PLAYER_MENU_PINNED_ACTIONS,
                            )
                        },
                    ) {
                        Text(stringResource(R.string.player_menu_reset_actions))
                    }
                    androidx.compose.material3.TextButton(
                        onClick = { showCustomizePinnedActionsDialog = false },
                    ) {
                        Text(stringResource(android.R.string.ok))
                    }
                }
            }
        }
    }

    SponsorBlockApiUrlDialog(
        state = sponsorBlockSettingsState,
        onValueChange = onSponsorBlockApiUrlDraftChange,
        onConfirm = onSponsorBlockApiUrlConfirm,
        onDismiss = onSponsorBlockApiUrlEditorDismiss,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.player_and_audio)) },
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
            PreferenceGroup(title = stringResource(R.string.settings_player_basic_title)) {
                if (moe.rukamori.archivetune.BuildConfig.FLAVOR.contains("gms", ignoreCase = true)) {
                    item {
                        androidx.compose.foundation.layout.Box(
                            modifier = preferencePositions.modifierFor("show_cast_in_player_menu"),
                        ) {
                            SwitchPreference(
                                title = { Text(stringResource(R.string.show_cast_in_player_menu)) },
                                checked = showCast,
                                onCheckedChange = setShowCast,
                            )
                        }
                    }
                }
                item {
                    androidx.compose.foundation.layout.Box(
                        modifier = preferencePositions.modifierFor("show_connect_in_player"),
                    ) {
                        SwitchPreference(
                            title = { Text(stringResource(R.string.show_connect_in_player)) },
                            description = stringResource(R.string.show_connect_in_player_desc),
                            checked = showConnectInPlayer,
                            onCheckedChange = setShowConnectInPlayer,
                        )
                    }
                }
                item {
                    PreferenceEntry(
                        modifier = preferencePositions.modifierFor("player_menu_pinned"),
                        title = { Text(stringResource(R.string.player_menu_pinned_actions_title)) },
                        description = stringResource(R.string.player_menu_pinned_actions_desc),
                        icon = { Icon(painterResource(R.drawable.push_pin), null) },
                        onClick = { showCustomizePinnedActionsDialog = true },
                    )
                }
                item {
                    PreferenceEntry(
                        modifier = preferencePositions.modifierFor("other_sources"),
                        title = { Text(stringResource(R.string.other_sources)) },
                        description = stringResource(R.string.other_sources_settings_desc),
                        icon = { Icon(painterResource(R.drawable.manage_search), null) },
                        onClick = { navController.navigate("settings/sources") },
                    )
                }
                item {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.audio_quality)) },
                        icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                        selectedValue = audioQuality,
                        onValueSelected = onAudioQualityChange,
                        valueText = {
                            when (it) {
                                AudioQuality.HIGHEST -> stringResource(R.string.audio_quality_max)
                                AudioQuality.HIGH -> stringResource(R.string.audio_quality_high)
                                AudioQuality.AUTO -> stringResource(R.string.audio_quality_auto)
                                AudioQuality.LOW -> stringResource(R.string.audio_quality_low)
                            }
                        },
                    )
                }

                playbackPerformancePreferences(
                    state = playbackPerformanceSettingsState,
                    onLowDataModeChange = onLowDataModeChange,
                    onPreloadNextSongChange = onPreloadNextSongChange,
                    onRetry = onPlaybackPerformanceRetry,
                )

                item {
                    SliderPreference(
                        modifier = preferencePositions.modifierFor("history_duration"),
                        title = { Text(stringResource(R.string.history_duration)) },
                        icon = { Icon(painterResource(R.drawable.history), null) },
                        value = historyDuration,
                        onValueChange = onHistoryDurationChange,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("crossfade"),
                        title = { Text(stringResource(R.string.audio_crossfade_title)) },
                        description = stringResource(R.string.audio_crossfade_description),
                        icon = { Icon(painterResource(R.drawable.animation), null) },
                        checked = crossfadeEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                onAudioOffloadChange(false)
                            }
                            onCrossfadeEnabledChange(enabled)
                        },
                    )
                }

                item {
                    CrossfadeSliderPreference(
                        valueSeconds = crossfadeDurationSeconds,
                        onValueChange = onCrossfadeDurationSecondsChange,
                        isEnabled = crossfadeEnabled,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("crossfade_gapless", "crossfade_gapless_title"),
                        title = { Text(stringResource(R.string.crossfade_gapless_title)) },
                        description = stringResource(R.string.crossfade_gapless_description),
                        icon = { Icon(painterResource(R.drawable.fast_forward), null) },
                        checked = crossfadeGapless,
                        onCheckedChange = onCrossfadeGaplessChange,
                        isEnabled = crossfadeEnabled,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("skip_silence"),
                        title = { Text(stringResource(R.string.skip_silence)) },
                        icon = { Icon(painterResource(R.drawable.fast_forward), null) },
                        checked = skipSilence,
                        onCheckedChange = onSkipSilenceChange,
                        isEnabled = !audioOffload,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("audio_normalization"),
                        title = { Text(stringResource(R.string.audio_normalization)) },
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        checked = audioNormalization,
                        onCheckedChange = onAudioNormalizationChange,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("seek_seconds", "seek_seconds_addup"),
                        title = { Text(stringResource(R.string.seek_seconds_addup)) },
                        description = stringResource(R.string.seek_seconds_addup_description),
                        icon = { Icon(painterResource(R.drawable.arrow_forward), null) },
                        checked = seekExtraSeconds,
                        onCheckedChange = onSeekExtraSeconds,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.prevent_audio_interruptions)) },
                        description = stringResource(R.string.prevent_audio_interruptions_desc),
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        checked = preventAudioInterruptions,
                        onCheckedChange = onPreventAudioInterruptionsChange,
                    )
                }

                item {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.pause_on_device_mute)) },
                        description = stringResource(R.string.pause_on_device_mute_desc),
                        icon = { Icon(painterResource(R.drawable.volume_off), null) },
                        checked = pauseOnDeviceMute,
                        onCheckedChange = onPauseOnDeviceMuteChange,
                    )
                }

                item(visible = pauseOnDeviceMute) {
                    val context = LocalContext.current
                    val disabledLabel = stringResource(R.string.device_mute_recovery_volume_disabled)
                    val recoveryVolumeText =
                        remember(context, disabledLabel) {
                            { value: Int ->
                                if (value == 0) {
                                    disabledLabel
                                } else {
                                    context.getString(R.string.percentage_format, value)
                                }
                            }
                        }
                    NumberPickerPreference(
                        title = { Text(stringResource(R.string.device_mute_recovery_volume)) },
                        icon = { Icon(painterResource(R.drawable.volume_up), null) },
                        value = deviceMutePlaybackRecoveryVolume,
                        onValueChange = onDeviceMutePlaybackRecoveryVolumeChange,
                        minValue = 0,
                        maxValue = 100,
                        valueText = recoveryVolumeText,
                        isEnabled = pauseOnDeviceMute,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.settings_player_pro_title)) {
                item {
                    PreferenceEntry(
                        modifier = preferencePositions.modifierFor("pro_audiophile", "audiophile"),
                        title = { Text(stringResource(R.string.settings_player_pro_title)) },
                        description = stringResource(R.string.settings_player_pro_subtitle),
                        icon = { Icon(painterResource(R.drawable.tune), null) },
                        trailingContent = {
                            Icon(
                                painter =
                                    painterResource(
                                        if (proAudiophileExpanded) R.drawable.expand_less else R.drawable.expand_more,
                                    ),
                                contentDescription = null,
                            )
                        },
                        onClick = { proAudiophileExpanded = !proAudiophileExpanded },
                    )
                }

                if (proAudiophileExpanded) {
                    item {
                        PreferenceEntry(
                            modifier = preferencePositions.modifierFor("equalizer"),
                            title = { Text(stringResource(R.string.equalizer)) },
                            description = stringResource(R.string.settings_equalizer_desc),
                            icon = { Icon(painterResource(R.drawable.equalizer), null) },
                            onClick = { showEqualizerDialog = true },
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("smart_dj_automix"),
                            title = { Text(stringResource(R.string.smart_dj_automix_title)) },
                            description = stringResource(R.string.smart_dj_automix_desc),
                            icon = { Icon(painterResource(R.drawable.tune), null) },
                            checked = smartDjAutomixEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    onAudioOffloadChange(false)
                                }
                                onSmartDjAutomixEnabledChange(enabled)
                            },
                            isEnabled = true,
                        )
                    }

                    if (smartDjAutomixEnabled) {
                        item {
                            ListPreference(
                                modifier = preferencePositions.modifierFor("smart_dj_automix_mode"),
                                title = { Text(stringResource(R.string.smart_dj_automix_mode_title)) },
                                icon = { Icon(painterResource(R.drawable.tune), null) },
                                selectedValue = autoMixMode,
                                values = listOf("auto", "dj_blend", "filter_ride", "equal_power", "gapless"),
                                valueText = { mode ->
                                    when (mode) {
                                        "dj_blend" -> stringResource(R.string.smart_dj_automix_mode_dj_blend)
                                        "filter_ride" -> stringResource(R.string.smart_dj_automix_mode_filter_ride)
                                        "equal_power" -> stringResource(R.string.smart_dj_automix_mode_equal_power)
                                        "gapless" -> stringResource(R.string.smart_dj_automix_mode_gapless)
                                        else -> stringResource(R.string.smart_dj_automix_mode_auto)
                                    }
                                },
                                valueDescription = { mode ->
                                    when (mode) {
                                        "dj_blend" -> stringResource(R.string.smart_dj_automix_mode_dj_blend_desc)
                                        "filter_ride" -> stringResource(R.string.smart_dj_automix_mode_filter_ride_desc)
                                        "equal_power" -> stringResource(R.string.smart_dj_automix_mode_equal_power_desc)
                                        "gapless" -> stringResource(R.string.smart_dj_automix_mode_gapless_desc)
                                        else -> stringResource(R.string.smart_dj_automix_mode_auto_desc)
                                    }
                                },
                                onValueSelected = onAutoMixModeChange,
                                isEnabled = smartDjAutomixEnabled,
                            )
                        }
                    }

                    item {
                        EnumListPreference(
                            modifier = preferencePositions.modifierFor("replay_gain"),
                            title = { Text(stringResource(R.string.replay_gain)) },
                            description = stringResource(R.string.replay_gain_desc),
                            icon = { Icon(painterResource(R.drawable.volume_up), null) },
                            selectedValue = replayGainMode,
                            onValueSelected = onReplayGainModeChange,
                            valueText = { mode ->
                                when (mode) {
                                    ReplayGainMode.OFF -> stringResource(R.string.replay_gain_off)
                                    ReplayGainMode.TRACK -> stringResource(R.string.replay_gain_track)
                                    ReplayGainMode.ALBUM -> stringResource(R.string.replay_gain_album)
                                }
                            },
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("bit_perfect_output"),
                            title = { Text(stringResource(R.string.bit_perfect_output)) },
                            description = stringResource(R.string.bit_perfect_output_desc),
                            icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                            checked = bitPerfectOutput,
                            onCheckedChange = onBitPerfectOutputChange,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("bit_perfect_native_rate"),
                            title = { Text(stringResource(R.string.bit_perfect_native_rate)) },
                            description = stringResource(R.string.bit_perfect_native_rate_desc),
                            icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                            checked = bitPerfectNativeRate,
                            onCheckedChange = onBitPerfectNativeRateChange,
                            isEnabled = bitPerfectOutput,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("float_dsp"),
                            title = { Text(stringResource(R.string.float_dsp)) },
                            description = stringResource(R.string.float_dsp_desc),
                            icon = { Icon(painterResource(R.drawable.tune), null) },
                            checked = floatDspEnabled,
                            onCheckedChange = onFloatDspEnabledChange,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("usb_exclusive_audio"),
                            title = { Text(stringResource(R.string.usb_exclusive_audio)) },
                            description = stringResource(R.string.usb_exclusive_audio_desc),
                            icon = { Icon(painterResource(R.drawable.speed), null) },
                            checked = usbExclusiveAudio,
                            onCheckedChange = onUsbExclusiveAudioChange,
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("audio_offload"),
                            title = { Text(stringResource(R.string.audio_offload)) },
                            description = stringResource(R.string.audio_offload_desc),
                            icon = { Icon(painterResource(R.drawable.speed), null) },
                            checked = audioOffload,
                            onCheckedChange = { enabled ->
                                onAudioOffloadChange(enabled)
                                if (enabled) {
                                    onSkipSilenceChange(false)
                                    onCrossfadeEnabledChange(false)
                                    onSmartDjAutomixEnabledChange(false)
                                }
                            },
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("tryptify_audio_processing"),
                            title = { Text(stringResource(R.string.tryptify_audio_processing)) },
                            description = stringResource(R.string.tryptify_audio_processing_desc),
                            icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                            checked = tryptifyAudioProcessing,
                            onCheckedChange = { enabled ->
                                onTryptifyAudioProcessingChange(enabled)
                                if (enabled) {
                                    onLastwaveAudioProcessingChange(false)
                                }
                            },
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("lastwave_audio_processing"),
                            title = { Text(stringResource(R.string.lastwave_audio_processing)) },
                            description = stringResource(R.string.lastwave_audio_processing_desc),
                            icon = { Icon(painterResource(R.drawable.graphic_eq), null) },
                            checked = lastwaveAudioProcessing,
                            onCheckedChange = { enabled ->
                                onLastwaveAudioProcessingChange(enabled)
                                if (enabled) {
                                    onTryptifyAudioProcessingChange(false)
                                }
                            },
                        )
                    }

                    item {
                        SwitchPreference(
                            modifier = preferencePositions.modifierFor("dolby_ffmpeg_decoder"),
                            title = { Text(stringResource(R.string.settings_dolby_ffmpeg_decoder)) },
                            description = stringResource(R.string.settings_dolby_ffmpeg_decoder_desc),
                            icon = { Icon(painterResource(R.drawable.equalizer), null) },
                            checked = dolbyFfmpegDecoder,
                            onCheckedChange = onDolbyFfmpegDecoderChange,
                        )
                    }
                }
            }

            PreferenceGroup(title = stringResource(R.string.sponsor_block_group)) {
                sponsorBlockPreferences(
                    state = sponsorBlockSettingsState,
                    onEnabledChange = onSponsorBlockEnabledChange,
                    onCategorySheetOpen = onSponsorBlockCategorySheetOpen,
                    onCategorySheetDismiss = onSponsorBlockCategorySheetDismiss,
                    onCategoryCheckedChange = onSponsorBlockCategoryCheckedChange,
                    onCategorySelectionConfirm = onSponsorBlockCategorySelectionConfirm,
                    onApiUrlEditorOpen = onSponsorBlockApiUrlEditorOpen,
                    onRetry = onSponsorBlockRetry,
                )
            }

            PreferenceGroup(title = stringResource(R.string.queue)) {
                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("persistent_queue"),
                        title = { Text(stringResource(R.string.persistent_queue)) },
                        description = stringResource(R.string.persistent_queue_desc),
                        icon = { Icon(painterResource(R.drawable.queue_music), null) },
                        checked = persistentQueue,
                        onCheckedChange = onPersistentQueueChange,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("permanent_shuffle"),
                        title = { Text(stringResource(R.string.permanent_shuffle)) },
                        description = stringResource(R.string.permanent_shuffle_desc),
                        icon = { Icon(painterResource(R.drawable.shuffle), null) },
                        checked = permanentShuffle,
                        onCheckedChange = onPermanentShuffleChange,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("auto_download_on_like"),
                        title = { Text(stringResource(R.string.auto_download_on_like)) },
                        description = stringResource(R.string.auto_download_on_like_desc),
                        icon = { Icon(painterResource(R.drawable.download), null) },
                        checked = autoDownloadOnLike,
                        onCheckedChange = onAutoDownloadOnLikeChange,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("auto_skip_error", "auto_skip_next_on_error"),
                        title = { Text(stringResource(R.string.auto_skip_next_on_error)) },
                        description = stringResource(R.string.auto_skip_next_on_error_desc),
                        icon = { Icon(painterResource(R.drawable.skip_next), null) },
                        checked = autoSkipNextOnError,
                        onCheckedChange = onAutoSkipNextOnErrorChange,
                    )
                }
            }

            PreferenceGroup(title = stringResource(R.string.misc)) {
                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("stop_task_clear", "stop_music_on_task_clear"),
                        title = { Text(stringResource(R.string.stop_music_on_task_clear)) },
                        icon = { Icon(painterResource(R.drawable.clear_all), null) },
                        checked = stopMusicOnTaskClear,
                        onCheckedChange = onStopMusicOnTaskClearChange,
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("wakelock"),
                        title = { Text(stringResource(R.string.wakelock)) },
                        description = stringResource(R.string.wakelock_desc),
                        icon = { Icon(painterResource(R.drawable.bolt), null) },
                        checked = wakelockEnabled,
                        onCheckedChange = onWakelockChange,
                    )
                }

                item {
                    PreferenceEntry(
                        modifier = preferencePositions.modifierFor("artist_separators"),
                        title = { Text(stringResource(R.string.artist_separators)) },
                        description = artistSeparators.map { "\"$it\"" }.joinToString("  "),
                        icon = { Icon(painterResource(R.drawable.artist), null) },
                        onClick = { showArtistSeparatorsDialog = true },
                    )
                }

                item {
                    SwitchPreference(
                        modifier = preferencePositions.modifierFor("external_downloader"),
                        title = { Text(stringResource(R.string.external_downloader)) },
                        description = stringResource(R.string.external_downloader_desc),
                        icon = { Icon(painterResource(R.drawable.download), null) },
                        checked = externalDownloaderEnabled,
                        onCheckedChange = onExternalDownloaderEnabledChange,
                    )
                }

                item {
                    PreferenceEntry(
                        modifier = preferencePositions.modifierFor("external_downloader_package"),
                        title = { Text(stringResource(R.string.external_downloader_package)) },
                        description = externalDownloaderPackage.ifEmpty { stringResource(R.string.external_downloader_package_desc) },
                        icon = { Icon(painterResource(R.drawable.integration), null) },
                        onClick = { showExternalDownloaderPackageDialog = true },
                        isEnabled = externalDownloaderEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun SponsorBlockApiUrlDialog(
    state: SponsorBlockSettingsScreenState,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val data = (state as? SponsorBlockSettingsScreenState.Success)?.data ?: return
    if (!data.isApiUrlEditorVisible) return
    val isInputValid =
        remember(data.isApiUrlDraftValid) {
            { _: String -> data.isApiUrlDraftValid }
        }
    val confirmValue =
        remember(onConfirm) {
            { _: String -> onConfirm() }
        }

    TextFieldDialog(
        title = { Text(stringResource(R.string.sponsor_block_api_url)) },
        textFieldValue = data.apiUrlDraft,
        onTextFieldValueChange = onValueChange,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
        isInputValid = isInputValid,
        dismissOnDone = false,
        onDone = confirmValue,
        onDismiss = onDismiss,
    )
}

private fun PreferenceGroupScope.sponsorBlockPreferences(
    state: SponsorBlockSettingsScreenState,
    onEnabledChange: (Boolean) -> Unit,
    onCategorySheetOpen: () -> Unit,
    onCategorySheetDismiss: () -> Unit,
    onCategoryCheckedChange: (SponsorBlockCategoryUiModel, Boolean) -> Unit,
    onCategorySelectionConfirm: () -> Unit,
    onApiUrlEditorOpen: () -> Unit,
    onRetry: () -> Unit,
) {
    val data = (state as? SponsorBlockSettingsScreenState.Success)?.data
    val controlsEnabled = data != null
    val configurationEnabled = controlsEnabled && data?.enabled == true
    val categoryOptions = data?.categoryOptions ?: EMPTY_SPONSOR_BLOCK_CATEGORY_OPTIONS
    val draftCategoryOptions = data?.draftCategoryOptions ?: EMPTY_SPONSOR_BLOCK_CATEGORY_OPTIONS

    item {
        SwitchPreference(
            title = { Text(stringResource(R.string.sponsor_block_use)) },
            icon = { Icon(painterResource(R.drawable.block), null) },
            checked = data?.enabled ?: false,
            onCheckedChange = onEnabledChange,
            isEnabled = controlsEnabled,
        )
    }

    item {
        val selectedCount = data?.selectedCategoryOptions?.size ?: 0
        MultiSelectListPreference(
            title = { Text(stringResource(R.string.sponsor_block_categories)) },
            description = stringResource(R.string.sponsor_block_categories_desc),
            icon = { Icon(painterResource(R.drawable.fast_forward), null) },
            values = categoryOptions,
            checkedValues = draftCategoryOptions,
            selectionText =
                androidx.compose.ui.res.pluralStringResource(
                    R.plurals.n_selected,
                    selectedCount,
                    selectedCount,
                ),
            valueText = { option -> stringResource(option.labelRes) },
            isBottomSheetVisible = data?.isCategorySheetVisible == true,
            onOpen = onCategorySheetOpen,
            onDismiss = onCategorySheetDismiss,
            onValueCheckedChange = onCategoryCheckedChange,
            onConfirm = onCategorySelectionConfirm,
            isEnabled = configurationEnabled,
        )
    }

    item {
        PreferenceEntry(
            title = { Text(stringResource(R.string.sponsor_block_api_url)) },
            description = data?.apiUrl ?: DEFAULT_SPONSOR_BLOCK_API_URL,
            icon = { Icon(painterResource(R.drawable.link), null) },
            onClick = onApiUrlEditorOpen,
            isEnabled = configurationEnabled,
        )
    }

    if (state is SponsorBlockSettingsScreenState.Error) {
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.retry)) },
                description = stringResource(state.messageRes),
                onClick = onRetry,
            )
        }
    }
}

private val EMPTY_SPONSOR_BLOCK_CATEGORY_OPTIONS: ImmutableList<SponsorBlockCategoryUiModel> =
    ImmutableList.of()

private fun PreferenceGroupScope.playbackPerformancePreferences(
    state: PlaybackPerformanceSettingsUiState,
    onLowDataModeChange: (Boolean) -> Unit,
    onPreloadNextSongChange: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    val data = (state as? PlaybackPerformanceSettingsUiState.Success)?.data

    val lowDataModeEnabled = data?.lowDataModeEnabled ?: false
    val preloadNextSongEnabled = data?.preloadNextSongEnabled ?: false
    val lowDataModeControlEnabled =
        when (state) {
            PlaybackPerformanceSettingsUiState.Loading,
            is PlaybackPerformanceSettingsUiState.Error -> false
            PlaybackPerformanceSettingsUiState.Empty,
            is PlaybackPerformanceSettingsUiState.Success -> true
        }
    val preloadNextSongControlEnabled =
        lowDataModeControlEnabled && (data?.preloadNextSongAvailable ?: true)

    item {
        SwitchPreference(
            title = { Text(stringResource(R.string.low_data_mode_title)) },
            description = stringResource(R.string.low_data_mode_description),
            icon = { Icon(painterResource(R.drawable.android_cell), null) },
            checked = lowDataModeEnabled,
            onCheckedChange = onLowDataModeChange,
            isEnabled = lowDataModeControlEnabled,
        )
    }

    item {
        SwitchPreference(
            title = { Text(stringResource(R.string.preload_next_song_title)) },
            description = stringResource(R.string.preload_next_song_warning),
            icon = { Icon(painterResource(R.drawable.error), null) },
            checked = preloadNextSongEnabled,
            onCheckedChange = onPreloadNextSongChange,
            isEnabled = preloadNextSongControlEnabled,
        )
    }

    if (state is PlaybackPerformanceSettingsUiState.Error) {
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.retry)) },
                description = stringResource(R.string.error_unknown),
                onClick = onRetry,
            )
        }
    }
}

private fun openOplusAutoStartSettings(context: Context) {
    val intents = listOf(
        Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
        Intent().setComponent(ComponentName("com.oplus.battery", "com.oplus.battery.view.AppPowerUsageActivity")),
        Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")),
    )
    for (intent in intents) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (_: Exception) {}
    }
    try {
        val fallback = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = android.net.Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallback)
    } catch (_: Exception) {}
}
