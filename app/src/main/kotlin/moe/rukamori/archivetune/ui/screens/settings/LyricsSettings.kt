/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import dev.chrisbanes.haze.hazeSource
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalStableSystemBarsTopPadding
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.LyricsAudioAlignEnabledKey
import moe.rukamori.archivetune.constants.LyricsClickKey
import moe.rukamori.archivetune.constants.LyricsDisplayCharacter
import moe.rukamori.archivetune.constants.LyricsDisplayCharacterKey
import moe.rukamori.archivetune.constants.LyricsLineBlurKey
import moe.rukamori.archivetune.constants.LyricsLineSpacingKey
import moe.rukamori.archivetune.constants.LyricsMode
import moe.rukamori.archivetune.constants.LyricsModeKey
import moe.rukamori.archivetune.constants.LyricsScrollKey
import moe.rukamori.archivetune.constants.LyricsTempoOverridesKey
import moe.rukamori.archivetune.constants.LyricsTextSizeKey
import moe.rukamori.archivetune.constants.PreferredLyricsProvider
import moe.rukamori.archivetune.lyrics.LyricsTempoOverrideCodec
import moe.rukamori.archivetune.paxsenix.models.PaxsenixStats
import moe.rukamori.archivetune.paxsenix.models.ProviderStats
import moe.rukamori.archivetune.ui.component.ActionPromptDialog
import moe.rukamori.archivetune.ui.component.DefaultDialog
import moe.rukamori.archivetune.ui.component.EnumListPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SettingsPageTopBar
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.component.TextFieldDialog
import moe.rukamori.archivetune.ui.component.resolveLyricsCharacterStyle
import moe.rukamori.archivetune.ui.motion.ArchiveTuneHapticKind
import moe.rukamori.archivetune.ui.motion.LocalMotionConfig
import moe.rukamori.archivetune.ui.motion.rememberArchiveTuneHapticTrigger
import moe.rukamori.archivetune.ui.screens.ScreenHeaderHaze
import moe.rukamori.archivetune.ui.screens.rememberScreenHeaderHaze
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.ContentSettingsViewModel
import moe.rukamori.archivetune.viewmodels.PaxsenixStatsState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.roundToInt

@Composable
fun LyricsSettings(
    navController: NavController,
    viewModel: ContentSettingsViewModel = hiltViewModel(),
    scrollTo: String? = null,
    initialTab: LyricsSettingsTab = LyricsSettingsTab.GENERAL,
) {
    val resolvedInitialTab =
        remember(initialTab, scrollTo) {
            if (initialTab == LyricsSettingsTab.GENERAL && scrollTo != null) {
                LyricsSettingsTab.fromScrollKey(scrollTo)
            } else {
                initialTab
            }
        }
    var selectedTab by rememberSaveable(resolvedInitialTab) { mutableStateOf(resolvedInitialTab) }
    val scrollState = rememberScrollState()
    val preferencePositions = rememberPreferencePositions()
    LaunchedEffect(scrollTo, selectedTab) {
        preferencePositions.scrollToKey(scrollTo, scrollState)
    }
    var showClearLyricsDialog by remember { mutableStateOf(false) }
    var showClearTempoOverridesDialog by remember { mutableStateOf(false) }

    if (showClearLyricsDialog) {
        ActionPromptDialog(
            title = stringResource(R.string.clear_lyrics_cache),
            onDismiss = { showClearLyricsDialog = false },
            onConfirm = {
                viewModel.clearLyricsCache()
                showClearLyricsDialog = false
            },
            onCancel = { showClearLyricsDialog = false },
        ) {
            Text(stringResource(R.string.clear_lyrics_cache_confirm))
        }
    }

    val (lyricsClick, onLyricsClickChange) = rememberPreference(LyricsClickKey, defaultValue = true)
    val (lyricsScroll, onLyricsScrollChange) = rememberPreference(LyricsScrollKey, defaultValue = true)
    val (lyricsTextSize, onLyricsTextSizeChange) = rememberPreference(LyricsTextSizeKey, defaultValue = 26f)
    val (lyricsLineSpacing, onLyricsLineSpacingChange) = rememberPreference(LyricsLineSpacingKey, defaultValue = 1.3f)
    val (lyricsMode, onLyricsModeChange) = rememberEnumPreference(LyricsModeKey, defaultValue = LyricsMode.ENHANCED)
    val (lyricsDisplayCharacter, onLyricsDisplayCharacterChange) =
        rememberEnumPreference(LyricsDisplayCharacterKey, defaultValue = LyricsDisplayCharacter.FOCUS)
    val (lyricsLineBlur, onLyricsLineBlurChange) = rememberPreference(LyricsLineBlurKey, defaultValue = true)
    val (lyricsAudioAlignEnabled, onLyricsAudioAlignEnabledChange) =
        rememberPreference(LyricsAudioAlignEnabledKey, defaultValue = true)
    val (lyricsTempoOverridesJson, onLyricsTempoOverridesJsonChange) =
        rememberPreference(LyricsTempoOverridesKey, defaultValue = "")
    val tempoOverridesCount =
        remember(lyricsTempoOverridesJson) {
            LyricsTempoOverrideCodec.decode(lyricsTempoOverridesJson).size
        }

    if (showClearTempoOverridesDialog) {
        ActionPromptDialog(
            title = stringResource(R.string.settings_lyrics_tempo_overrides_clear),
            onDismiss = { showClearTempoOverridesDialog = false },
            onConfirm = {
                onLyricsTempoOverridesJsonChange("")
                showClearTempoOverridesDialog = false
            },
            onCancel = { showClearTempoOverridesDialog = false },
        ) {
            Text(
                if (tempoOverridesCount == 0) {
                    stringResource(R.string.settings_lyrics_tempo_overrides_empty)
                } else {
                    stringResource(R.string.settings_lyrics_tempo_overrides_count, tempoOverridesCount)
                },
            )
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            SettingsPageTopBar(
                titleText = stringResource(R.string.lyrics),
                onBack = navController::navigateUp,
                onBackLongClick = navController::backToMain,
            )
        },
    ) { innerPadding ->
        val headerHaze = rememberScreenHeaderHaze()
        val systemBarsTopPadding = LocalStableSystemBarsTopPadding.current
        val playerAwareBottomPadding =
            LocalPlayerAwareWindowInsets.current
                .only(WindowInsetsSides.Bottom)
                .asPaddingValues()
                .calculateBottomPadding()
        val tabScrollModifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    LocalPlayerAwareWindowInsets.current.only(
                        WindowInsetsSides.Horizontal,
                    ),
                )
                .then(preferencePositions.containerModifier())
                .verticalScroll(scrollState)
                .hazeSource(headerHaze)
                .padding(bottom = playerAwareBottomPadding + SettingsDimensions.ScreenBottomPadding)

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding()),
            ) {
                PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                    LyricsSettingsTab.entries.forEach { tab ->
                        val tabTitle =
                            when (tab) {
                                LyricsSettingsTab.GENERAL -> stringResource(R.string.settings_lyrics_tab_general)
                                LyricsSettingsTab.PROVIDERS -> stringResource(R.string.settings_lyrics_tab_providers)
                                LyricsSettingsTab.ANIMATIONS -> stringResource(R.string.settings_lyrics_tab_animations)
                                LyricsSettingsTab.ROMANIZATION -> stringResource(R.string.settings_lyrics_tab_romanization)
                            }
                        Tab(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            text = {
                                Text(
                                    text = tabTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                when (selectedTab) {
                    LyricsSettingsTab.GENERAL -> {
                        Column(modifier = tabScrollModifier) {
                            LyricsRehearsalPreviewCard(
            character = lyricsDisplayCharacter,
            textSizeSp = lyricsTextSize,
            lineSpacing = lyricsLineSpacing,
            lineBlur = lyricsLineBlur,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        var showLyricsTextSizeDialog by rememberSaveable { mutableStateOf(false) }

        if (showLyricsTextSizeDialog) {
            var tempTextSize by remember { mutableFloatStateOf(lyricsTextSize) }

            DefaultDialog(
                onDismiss = {
                    tempTextSize = lyricsTextSize
                    showLyricsTextSizeDialog = false
                },
                buttons = {
                    TextButton(
                        onClick = { tempTextSize = 24f },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.reset))
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    TextButton(
                        onClick = {
                            tempTextSize = lyricsTextSize
                            showLyricsTextSizeDialog = false
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    TextButton(
                        onClick = {
                            onLyricsTextSizeChange(tempTextSize)
                            showLyricsTextSizeDialog = false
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
                        text = stringResource(R.string.lyrics_text_size),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )

                    Text(
                        text = "${tempTextSize.roundToInt()} sp",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )

                    Slider(
                        value = tempTextSize,
                        onValueChange = { tempTextSize = it },
                        valueRange = 16f..36f,
                        steps = 19,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        var showLyricsLineSpacingDialog by rememberSaveable { mutableStateOf(false) }

        if (showLyricsLineSpacingDialog) {
            var tempLineSpacing by remember { mutableFloatStateOf(lyricsLineSpacing) }

            DefaultDialog(
                onDismiss = {
                    tempLineSpacing = lyricsLineSpacing
                    showLyricsLineSpacingDialog = false
                },
                buttons = {
                    TextButton(
                        onClick = { tempLineSpacing = 1.3f },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.reset))
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    TextButton(
                        onClick = {
                            tempLineSpacing = lyricsLineSpacing
                            showLyricsLineSpacingDialog = false
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    TextButton(
                        onClick = {
                            onLyricsLineSpacingChange(tempLineSpacing)
                            showLyricsLineSpacingDialog = false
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
                        text = stringResource(R.string.lyrics_line_spacing),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )

                    Text(
                        text = "${String.format("%.1f", tempLineSpacing)}x",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )

                    Slider(
                        value = tempLineSpacing,
                        onValueChange = { tempLineSpacing = it },
                        valueRange = 1.0f..2.0f,
                        steps = 19,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        PreferenceGroup(title = stringResource(R.string.display)) {
            item {
                Box(modifier = preferencePositions.modifierFor("lyrics_mode")) {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.lyrics_mode)) },
                        icon = { Icon(painterResource(R.drawable.lyrics), null) },
                        selectedValue = lyricsMode,
                        onValueSelected = onLyricsModeChange,
                        valueText = {
                            when (it) {
                                LyricsMode.V2 -> stringResource(R.string.lyrics_mode_v2)
                                LyricsMode.ENHANCED -> stringResource(R.string.lyrics_mode_enhanced)
                                LyricsMode.SPOTIFY -> stringResource(R.string.lyrics_mode_spotify)
                            }
                        },
                    )
                }
            }

            item {
                Box(modifier = preferencePositions.modifierFor("lyrics_display_character")) {
                    EnumListPreference(
                        title = { Text(stringResource(R.string.lyrics_character_title)) },
                        description =
                            when (lyricsDisplayCharacter) {
                                LyricsDisplayCharacter.READING -> stringResource(R.string.lyrics_character_reading_desc)
                                LyricsDisplayCharacter.FOCUS -> stringResource(R.string.lyrics_character_focus_desc)
                                LyricsDisplayCharacter.STAGE -> stringResource(R.string.lyrics_character_stage_desc)
                            },
                        icon = { Icon(painterResource(R.drawable.lyrics), null) },
                        selectedValue = lyricsDisplayCharacter,
                        onValueSelected = onLyricsDisplayCharacterChange,
                        valueText = {
                            when (it) {
                                LyricsDisplayCharacter.READING -> stringResource(R.string.lyrics_character_reading)
                                LyricsDisplayCharacter.FOCUS -> stringResource(R.string.lyrics_character_focus)
                                LyricsDisplayCharacter.STAGE -> stringResource(R.string.lyrics_character_stage)
                            }
                        },
                    )
                }
            }

            item {
                val animationSettingsEnabled = lyricsMode == LyricsMode.V2

                PreferenceEntry(
                    title = { Text(stringResource(R.string.lyrics_animation_style)) },
                    description = if (animationSettingsEnabled) null else stringResource(R.string.lyrics_animation_style_v2_only),
                    icon = { Icon(painterResource(R.drawable.animation), null) },
                    onClick = { selectedTab = LyricsSettingsTab.ANIMATIONS },
                    isEnabled = animationSettingsEnabled,
                )
            }

            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.lyrics_click_change)) },
                    icon = { Icon(painterResource(R.drawable.lyrics), null) },
                    checked = lyricsClick,
                    onCheckedChange = onLyricsClickChange,
                )
            }

            item {
                SwitchPreference(
                    title = { Text(stringResource(R.string.lyrics_auto_scroll)) },
                    icon = { Icon(painterResource(R.drawable.lyrics), null) },
                    checked = lyricsScroll,
                    onCheckedChange = onLyricsScrollChange,
                )
            }

            item {
                Box(modifier = preferencePositions.modifierFor("lyrics_line_blur")) {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.lyrics_line_blur)) },
                        icon = { Icon(painterResource(R.drawable.lyrics), null) },
                        checked = lyricsLineBlur,
                        onCheckedChange = onLyricsLineBlurChange,
                    )
                }
            }

            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.lyrics_text_size)) },
                    description = "${lyricsTextSize.roundToInt()} sp",
                    icon = { Icon(painterResource(R.drawable.text_fields), null) },
                    onClick = { showLyricsTextSizeDialog = true },
                )
            }

            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.lyrics_line_spacing)) },
                    description = "${String.format("%.1f", lyricsLineSpacing)}x",
                    icon = { Icon(painterResource(R.drawable.text_fields), null) },
                    onClick = { showLyricsLineSpacingDialog = true },
                )
            }
        }

        PreferenceGroup(title = stringResource(R.string.settings_lyrics_tempo_sync_title)) {
            item {
                Box(modifier = preferencePositions.modifierFor("lyrics_audio_align_enabled")) {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.settings_lyrics_tempo_align_title)) },
                        description = stringResource(R.string.settings_lyrics_tempo_align_desc),
                        icon = { Icon(painterResource(R.drawable.speed), null) },
                        checked = lyricsAudioAlignEnabled,
                        onCheckedChange = onLyricsAudioAlignEnabledChange,
                    )
                }
            }

            item {
                Box(modifier = preferencePositions.modifierFor("lyrics_tempo_overrides")) {
                    PreferenceEntry(
                        title = { Text(stringResource(R.string.settings_lyrics_tempo_overrides_clear)) },
                        description =
                            if (tempoOverridesCount == 0) {
                                stringResource(R.string.settings_lyrics_tempo_overrides_empty)
                            } else {
                                stringResource(R.string.settings_lyrics_tempo_overrides_count, tempoOverridesCount)
                            },
                        icon = { Icon(painterResource(R.drawable.delete), null) },
                        onClick = { showClearTempoOverridesDialog = true },
                    )
                }
            }
        }

        PreferenceGroup(title = stringResource(R.string.cache)) {
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.clear_lyrics_cache)) },
                    icon = { Icon(painterResource(R.drawable.delete), null) },
                    onClick = { showClearLyricsDialog = true },
                )
            }
        }
                            }
                        }

                        LyricsSettingsTab.PROVIDERS -> {
                            LyricsProvidersContent(
                                viewModel = viewModel,
                                positions = preferencePositions,
                                modifier = tabScrollModifier,
                            )
                        }

                        LyricsSettingsTab.ANIMATIONS -> {
                            LyricsAnimationsContent(
                                isV2Enabled = lyricsMode == LyricsMode.V2,
                                positions = preferencePositions,
                                modifier = tabScrollModifier,
                            )
                        }

                        LyricsSettingsTab.ROMANIZATION -> {
                            LyricsRomanisationContent(
                                positions = preferencePositions,
                                modifier = tabScrollModifier,
                            )
                        }
                    }
                }

                ScreenHeaderHaze(
                    hazeState = headerHaze,
                    systemBarsTopPadding = systemBarsTopPadding,
                )
            }
        }
    }

private enum class PaxsenixServerStatus { Operational, Degraded, Down }

@Composable
// [FIX-ZCODE] internal (was private): also used by LyricsProvidersSettings ported from the donor
internal fun PreferredLyricsProvider.displayName(): String =
    when (this) {
        PreferredLyricsProvider.LRC_RED -> "LRC Red"
        PreferredLyricsProvider.BINI_LYRICS -> "Bini Lyrics"
        PreferredLyricsProvider.BETTER_LYRICS -> "BetterLyrics"
        PreferredLyricsProvider.BETTER_LYRICS_PORTATO -> "BetterLyrics Portato"
        PreferredLyricsProvider.PAXSENIX -> stringResource(R.string.paxsenix_apple_music)
        PreferredLyricsProvider.PAXSENIX_SPOTIFY -> stringResource(R.string.paxsenix_spotify)
        PreferredLyricsProvider.PAXSENIX_MUSIXMATCH -> stringResource(R.string.paxsenix_musixmatch)
        PreferredLyricsProvider.YOULY_PLUS -> "YouLyPlus"
        PreferredLyricsProvider.SIMP_MUSIC -> "SimpMusic"
        PreferredLyricsProvider.UNISON -> "Unison"
        PreferredLyricsProvider.LRCLIB -> "LrcLib"
        PreferredLyricsProvider.KUGOU -> "KuGou"
        PreferredLyricsProvider.MEGALOBIZ -> "Megalobiz"
        PreferredLyricsProvider.APPLE_MUSIC -> "Apple Music"
        PreferredLyricsProvider.MUSIXMATCH_EXPERIMENTAL -> "Musixmatch (Experimental)"
        PreferredLyricsProvider.GENIUS -> "Genius"
    }

@Composable
// [FIX-ZCODE] internal (was private): also used by LyricsProvidersSettings ported from the donor
internal fun LyricsProviderOrderDialog(
    initialOrder: List<PreferredLyricsProvider>,
    onDismiss: () -> Unit,
    onConfirm: (List<PreferredLyricsProvider>) -> Unit,
) {
    val providers = remember { mutableStateListOf(*initialOrder.toTypedArray()) }
    val lazyListState = rememberLazyListState()
    val reorderableState =
        rememberReorderableLazyListState(lazyListState) { from, to ->
            val item = providers.removeAt(from.index)
            providers.add(to.index, item)
        }

    DefaultDialog(
        onDismiss = onDismiss,
        constrainContentHeight = true,
        buttons = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.cancel))
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { onConfirm(providers.toList()) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        Column(modifier = Modifier.padding(top = 4.dp)) {
            Text(
                text = stringResource(R.string.set_first_lyrics_provider),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            LazyColumn(
                state = lazyListState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
            ) {
                itemsIndexed(providers, key = { _, item -> item.name }) { index, provider ->
                    ReorderableItem(reorderableState, key = provider.name) {
                        val isFirst = index == 0
                        val containerColor =
                            if (isFirst) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        val contentColor =
                            if (isFirst) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = if (index < providers.size - 1) 4.dp else 0.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(containerColor)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = contentColor.copy(alpha = 0.7f),
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = provider.displayName(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = contentColor,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                painter = painterResource(R.drawable.drag_handle),
                                contentDescription = null,
                                tint = contentColor.copy(alpha = 0.6f),
                                modifier =
                                    Modifier
                                        .size(20.dp)
                                        .draggableHandle(),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun successRateToStatus(rate: Float): PaxsenixServerStatus =
    when {
        rate >= 90f -> PaxsenixServerStatus.Operational
        rate >= 70f -> PaxsenixServerStatus.Degraded
        else -> PaxsenixServerStatus.Down
    }

private fun formatUptimeSeconds(seconds: Double): String {
    val total = seconds.toLong()
    val days = total / 86400L
    val hours = (total % 86400L) / 3600L
    val minutes = (total % 3600L) / 60L
    return when {
        days > 0L -> "${days}d ${hours}h ${minutes}m"
        hours > 0L -> "${hours}h ${minutes}m"
        else -> "${minutes}m"
    }
}

@Composable
internal fun PaxsenixStatsDialog(
    state: PaxsenixStatsState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current

    DefaultDialog(
        onDismiss = onDismiss,
        title = { Text(stringResource(R.string.paxsenix_stats)) },
        icon = { Icon(painterResource(R.drawable.stats), contentDescription = null) },
        buttons = {
            if (state is PaxsenixStatsState.Error) {
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.retry))
                }
            } else {
                TextButton(onClick = { uriHandler.openUri("https://lyrics.paxsenix.org/") }) {
                    Text(stringResource(R.string.visit_website))
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        when (state) {
            PaxsenixStatsState.Loading -> {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LoadingIndicator()
                }
            }

            PaxsenixStatsState.Error -> {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painterResource(R.drawable.error),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = stringResource(R.string.paxsenix_stats_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            is PaxsenixStatsState.Success -> {
                PaxsenixStatsContent(stats = state.stats)
            }
        }
    }
}

@Composable
private fun PaxsenixStatsContent(stats: PaxsenixStats) {
    val overallRate =
        remember(stats.overallSuccessRate) {
            stats.overallSuccessRate.trimEnd('%').toFloatOrNull() ?: 0f
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PaxsenixStatusBar(successRate = overallRate)

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.uptime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatUptimeSeconds(stats.uptimeSeconds),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.total_requests),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stats.totalRequests.toString(),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.success_rate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stats.overallSuccessRate,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (stats.providers.isNotEmpty()) {
            HorizontalDivider()
            Text(
                text = stringResource(R.string.providers),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                stats.providers.forEach { (name, providerStats) ->
                    key(name) {
                        PaxsenixProviderRow(name = name, providerStats = providerStats)
                    }
                }
            }
        }

        if (stats.requestLog.isNotEmpty()) {
            HorizontalDivider()
            Text(
                text = stringResource(R.string.recent_requests),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                stats.requestLog.take(5).forEach { entry ->
                    key(entry.timestamp + entry.endpoint) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors =
                                CardDefaults.cardColors(
                                    containerColor =
                                        if (entry.success) {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        } else {
                                            MaterialTheme.colorScheme.errorContainer
                                        },
                                ),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.endpoint,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = entry.provider,
                                        style = MaterialTheme.typography.labelSmall,
                                        color =
                                            if (entry.success) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            },
                                    )
                                }
                                Text(
                                    text = "${entry.responseTimeMs.toInt()}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color =
                                        if (entry.success) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaxsenixStatusBar(successRate: Float) {
    val status = remember(successRate) { successRateToStatus(successRate) }
    val statusColor =
        when (status) {
            PaxsenixServerStatus.Operational -> Color(0xFF4CAF50)
            PaxsenixServerStatus.Degraded -> Color(0xFFFF9800)
            PaxsenixServerStatus.Down -> MaterialTheme.colorScheme.error
        }
    val statusLabel =
        when (status) {
            PaxsenixServerStatus.Operational -> stringResource(R.string.paxsenix_status_operational)
            PaxsenixServerStatus.Degraded -> stringResource(R.string.paxsenix_status_degraded)
            PaxsenixServerStatus.Down -> stringResource(R.string.paxsenix_status_down)
        }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = "${successRate.toInt()}%",
                style = MaterialTheme.typography.titleSmall,
                color = statusColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun LyricsRehearsalPreviewCard(
    character: LyricsDisplayCharacter,
    textSizeSp: Float,
    lineSpacing: Float,
    lineBlur: Boolean,
    modifier: Modifier = Modifier,
) {
    val motionConfig = LocalMotionConfig.current
    val triggerHaptic = rememberArchiveTuneHapticTrigger()
    var isPlaying by rememberSaveable { mutableStateOf(true) }
    var activeLineIndex by rememberSaveable { mutableStateOf(0) }

    val sampleLines =
        remember {
            listOf(
                Pair("Длинная русская строка для проверки переносов и ширины", "A long Russian line to check wrapping & width"),
                Pair("Feel the rhythm settle in", "Почувствуй, как выстраивается ритм"),
                Pair("Чистый контраст даже без анимаций", "Crisp contrast even when motion is off"),
            )
        }

    val rehearsalMotionActive =
        moe.rukamori.archivetune.ui.motion.rememberDecorativeMotionActive(
            isPlaying = isPlaying,
            isVisible = true,
        )
    LaunchedEffect(rehearsalMotionActive) {
        if (!rehearsalMotionActive) return@LaunchedEffect
        while (isActive) {
            delay(1_800L)
            activeLineIndex = (activeLineIndex + 1) % sampleLines.size
        }
    }

    val charStyle =
        remember(character, motionConfig.animationsEnabled) {
            resolveLyricsCharacterStyle(character, motionConfig.animationsEnabled)
        }
    val previewFontSp = (textSizeSp * 0.68f).coerceIn(13f, 22f)

    Card(
        shape = RoundedCornerShape(22.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lyrics_rehearsal_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.FilledTonalIconButton(
                    onClick = {
                        triggerHaptic(ArchiveTuneHapticKind.PLAY_PAUSE)
                        isPlaying = !isPlaying
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        painter = painterResource(if (isPlaying) R.drawable.pause else R.drawable.play),
                        contentDescription =
                            stringResource(
                                if (isPlaying) R.string.lyrics_rehearsal_pause else R.string.lyrics_rehearsal_play,
                            ),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(((previewFontSp * (lineSpacing - 1f)).coerceIn(2f, 14f)).dp),
            ) {
                sampleLines.forEachIndexed { index, (mainLine, translation) ->
                    val isActive = index == activeLineIndex
                    val distance = kotlin.math.abs(index - activeLineIndex)
                    val targetAlpha =
                        when {
                            isActive -> 1f
                            distance == 1 -> charStyle.nearInactiveAlpha
                            else -> charStyle.midInactiveAlpha
                        }
                    val targetScale = if (isActive) charStyle.activeScale else charStyle.inactiveScale
                    val targetBlur =
                        if (!isActive && lineBlur && motionConfig.animationsEnabled) {
                            (distance * 1.6f * charStyle.blurMultiplier).coerceAtMost(6f)
                        } else {
                            0f
                        }

                    val alpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = if (motionConfig.animationsEnabled) tween(260) else snap(),
                        label = "rehearsalAlpha",
                    )
                    val scale by animateFloatAsState(
                        targetValue = targetScale,
                        animationSpec = if (motionConfig.animationsEnabled) tween(260) else snap(),
                        label = "rehearsalScale",
                    )

                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    triggerHaptic(ArchiveTuneHapticKind.SELECTION)
                                    activeLineIndex = index
                                }
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .then(if (targetBlur > 0.2f) Modifier.blur(targetBlur.dp) else Modifier)
                                .alpha(alpha),
                    ) {
                        Text(
                            text = mainLine,
                            fontSize = previewFontSp.sp,
                            lineHeight = (previewFontSp * lineSpacing.coerceIn(1.05f, 1.8f)).sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = translation,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaxsenixProviderRow(
    name: String,
    providerStats: ProviderStats,
) {
    val rate =
        remember(providerStats.successRate) {
            providerStats.successRate.trimEnd('%').toFloatOrNull() ?: 0f
        }
    val status = remember(rate) { successRateToStatus(rate) }
    val dotColor =
        when (status) {
            PaxsenixServerStatus.Operational -> Color(0xFF4CAF50)
            PaxsenixServerStatus.Degraded -> Color(0xFFFF9800)
            PaxsenixServerStatus.Down -> MaterialTheme.colorScheme.error
        }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
            )
            Text(
                text = name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${providerStats.hits} hits",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = providerStats.successRate,
                style = MaterialTheme.typography.labelSmall,
                color = dotColor,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
