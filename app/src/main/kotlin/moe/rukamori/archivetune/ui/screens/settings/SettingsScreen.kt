/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.appBarScrollBehavior
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.Updater
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.isLowRamDevice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    latestVersionName: String,
    onClearUpdateBadge: () -> Unit = {},
) {
    val context = LocalContext.current
    val isAndroid12OrLater = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val listState = rememberLazyListState()

    val storagePermission =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    val notificationPermission =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }

    var isStorageGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, storagePermission) == PackageManager.PERMISSION_GRANTED,
        )
    }

    var isNotificationGranted by remember {
        mutableStateOf(
            notificationPermission == null ||
                ContextCompat.checkSelfPermission(context, notificationPermission) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { result ->
            isStorageGranted = result[storagePermission] == true || isStorageGranted
            if (notificationPermission != null) {
                isNotificationGranted = result[notificationPermission] == true || isNotificationGranted
            }
        }

    val scrollBehavior = appBarScrollBehavior()
    val shouldShowPermissionHint = !isStorageGranted || !isNotificationGranted
    val hasUpdate =
        BuildConfig.UPDATER_AVAILABLE &&
            Updater.isUpdateAvailable(latestVersionName, BuildConfig.VERSION_NAME)
    var isUpdateDismissed by remember { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    val prefsSnapshot by context.dataStore.data.collectAsStateWithLifecycle(initialValue = null)
    val isLowRam = remember(context) { context.isLowRamDevice() }
    val activePreset =
        remember(prefsSnapshot, isLowRam) {
            detectActiveSettingsPreset(
                prefs = prefsSnapshot,
                defaultDisableAnimations = isLowRam,
            )
        }
    val modifiedCount =
        remember(prefsSnapshot, context) {
            ModifiedSettingsRegistry.count(context, prefsSnapshot)
        }
    val quickChips =
        remember(modifiedCount) {
            SettingsRepackTaxonomy.buildQuickChips(modifiedCount)
        }
    val settingsGroups = buildSettingsGroups(navController, isAndroid12OrLater, hasUpdate, context)

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val catalog = remember(settingsGroups) { SettingsSearch.Catalog(settingsGroups) }
    val index = remember(catalog.entries) { SettingsSearchIndex.Index(catalog.entries) }
    val searchResults = remember(searchQuery, catalog, index) {
        index.search(searchQuery).map { catalog.result(it, ::searchableSettingsRoute) }
    }
    val resultsState = rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank()) resultsState.scrollToItem(0)
    }

    Scaffold(
        modifier =
            Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.settings),
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = navController::navigateUp,
                            onLongClick = navController::backToMain,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.arrow_back),
                                contentDescription = stringResource(R.string.back_button_desc),
                            )
                        }
                    },
                    colors =
                        TopAppBarDefaults.largeTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    scrollBehavior = scrollBehavior,
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_settings),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.search),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, onLongClick = {}) {
                                Icon(
                                    painter = painterResource(R.drawable.close),
                                    contentDescription = stringResource(R.string.clear_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(28.dp),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedBorderColor = Color.Transparent,
                            focusedBorderColor = Color.Transparent,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                ) {
                    items(
                        items = quickChips,
                        key = { it.id },
                    ) { chip ->
                        AssistChip(
                            onClick = { navController.navigate(chip.route) },
                            label = {
                                Text(
                                    text = chip.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors =
                                AssistChipDefaults.assistChipColors(
                                    containerColor =
                                        if (chip.id == "modified" && modifiedCount > 0) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    labelColor =
                                        if (chip.id == "modified" && modifiedCount > 0) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = if (searchQuery.isBlank()) listState else resultsState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ),
            contentPadding =
                PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = SettingsDimensions.ScreenBottomPadding,
                ),
        ) {
            if (searchQuery.isBlank() && hasUpdate && !isUpdateDismissed) {
                item(key = "update", contentType = "settings_banner") {
                    SettingsUpdateBanner(
                        latestVersion = latestVersionName,
                        onClick = { navController.navigate("settings/update") },
                        onDismiss = { isUpdateDismissed = true },
                        modifier =
                            Modifier
                                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                                .padding(bottom = SettingsDimensions.SectionSpacing),
                    )
                }
            }

            if (searchQuery.isBlank() && shouldShowPermissionHint) {
                item(key = "permission", contentType = "settings_banner") {
                    SettingsPermissionBanner(
                        onRequestPermission = {
                            val toRequest =
                                buildList {
                                    if (!isStorageGranted) add(storagePermission)
                                    if (!isNotificationGranted && notificationPermission != null) {
                                        add(notificationPermission)
                                    }
                                }
                            if (toRequest.isNotEmpty()) {
                                permissionLauncher.launch(toRequest.toTypedArray())
                            }
                        },
                        modifier =
                            Modifier
                                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                                .padding(bottom = SettingsDimensions.SectionSpacing),
                    )
                }
            }

            if (searchQuery.isNotBlank() && searchResults.isNotEmpty()) {
                itemsIndexed(
                    items = searchResults,
                    key = { index, result -> "${result.parentKey}:${result.title}:$index" },
                    contentType = { _, _ -> "settings_search_result" },
                ) { _, result ->
                    SettingsSearchResultItem(
                        result = result,
                        onClick = {
                            result.parentRoute?.let(navController::navigate) ?: result.onClick()
                        },
                        modifier =
                            Modifier
                                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding)
                                .padding(vertical = 4.dp),
                    )
                }
            } else if (searchQuery.isNotBlank()) {
                item(key = "settings_search_empty") {
                    Text(
                        text = stringResource(R.string.search_settings_empty, searchQuery),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = SettingsDimensions.ScreenHorizontalPadding, vertical = 16.dp),
                    )
                }
            } else {
                item(key = "settings_presets_card", contentType = "settings_presets") {
                    PlaybackPresetRow(
                        preferences = prefsSnapshot,
                        profile = activePreset,
                        modifier =
                            Modifier
                                .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                                .padding(top = 4.dp, bottom = SettingsDimensions.SectionSpacing),
                    )
                }
                val visibleGroups =
                    settingsGroups.mapNotNull { group ->
                        val visibleItems = group.items.filterNot { it.hidden }
                        if (visibleItems.isEmpty()) null else group.copy(items = visibleItems)
                    }
                visibleGroups.forEachIndexed { groupIndex, group ->
                    if (groupIndex > 0) {
                        item(
                            key = "settings_group_spacing_${group.title}_$groupIndex",
                            contentType = "settings_group_spacing",
                        ) {
                            Spacer(modifier = Modifier.height(SettingsDimensions.SectionSpacing))
                        }
                    }

                    if (!group.isCollapsible && group.title.isNotBlank()) {
                        item(
                            key = "settings_group_caption_${group.title}_$groupIndex",
                            contentType = "settings_group_caption",
                        ) {
                            SettingsGroupCaption(
                                title = group.title,
                                modifier =
                                    Modifier
                                        .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding + 8.dp)
                                        .padding(bottom = 6.dp),
                            )
                        }
                    }

                    if (group.isCollapsible) {
                        item(
                            key = "settings_collapsible_header_$groupIndex",
                            contentType = "settings_collapsible_header",
                        ) {
                            val headerShape =
                                if (advancedExpanded) {
                                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
                                } else {
                                    RoundedCornerShape(20.dp)
                                }
                            Card(
                                shape = headerShape,
                                colors =
                                    CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                                        .padding(bottom = if (advancedExpanded) SettingsDimensions.SegmentedItemGap else 0.dp)
                                        .clip(headerShape)
                                        .clickable { advancedExpanded = !advancedExpanded },
                            ) {
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.tune),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = group.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                            ) {
                                                Text(
                                                    text = group.items.size.toString(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = stringResource(R.string.settings_advanced_summary),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(
                                        painter =
                                            painterResource(
                                                if (advancedExpanded) R.drawable.expand_less else R.drawable.expand_more,
                                            ),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (!group.isCollapsible || advancedExpanded) {
                        itemsIndexed(
                            items = group.items,
                            key = { _, item -> item.key },
                            contentType = { _, _ -> "settings_segment" },
                        ) { index, settingsItem ->
                            SettingsSegmentedItem(
                                item = settingsItem,
                                index = index,
                                count = group.items.size,
                                modifier =
                                    Modifier
                                        .padding(horizontal = SettingsDimensions.SegmentedGroupHorizontalPadding)
                                        .padding(
                                            bottom =
                                                if (index < group.items.lastIndex) {
                                                    SettingsDimensions.SegmentedItemGap
                                                } else {
                                                    0.dp
                                                },
                                        ),
                            )
                        }
                    }
                }
            }
        }
    }
}

// [FIX-ZCODE] Wave 9: maps a settings item key (and optional scroll target key) to the
// navigation route of the owning settings screen. Unmapped keys return null so the search
// result falls back to the item's own onClick action.
internal fun searchableSettingsRoute(
    parentKey: String,
    scrollKey: String?,
): String? {
    when (scrollKey) {
        "hidden_playlists" -> return "settings/hidden_playlists"
        "app_icon" -> return "settings/appearance/icon"
        "theme_creator", "palette_picker", "lyrics_animations" -> return "settings/appearance/$scrollKey"
        "changelog", "about_changelog" -> return "settings/changelog"
        "export_downloaded_songs" -> return "settings/storage/export_songs"
        "other_sources" -> return "settings/sources"
        "lyrics_provider" -> return "settings/lyrics/providers"
        "low_data_mode" -> return "settings/player?scrollTo=low_data_mode"
    }
    if (parentKey == "integration" && scrollKey != null) {
        when {
            scrollKey == "discord_experimental" -> return "settings/discord/experimental"
            scrollKey.startsWith("discord_") ||
                scrollKey in setOf("activity_status", "platform_status", "large_image", "large_text", "small_image") ->
                return "settings/discord"
            scrollKey.startsWith("lastfm_") || scrollKey.startsWith("scrobble_") ||
                scrollKey == "enable_scrobbling" -> return "settings/lastfm"
        }
    }
    if (parentKey == "appearance") return appearanceSearchRoute(scrollKey)

    val route =
        when (parentKey) {
            "account" -> "settings/account"
            "stats" -> "stats"
            "connect_pc" -> "settings/connect"
            "appearance_studio" -> "settings/appearance_studio"
            "modified", "modified_settings" -> "settings/modified"
            "mascot" -> "settings/mascot"
            "appearance_extras" -> "settings/appearance/extras"
            "aod" -> "settings/appearance/aod_customized"
            "navigation_bar" -> "settings/appearance/navigation_bar"
            "playback" -> "settings/player"
            "playback_pro_dsp" -> return "settings/player?scrollTo=pro_audiophile"
            "canvas" -> "settings/canvas"
            "music_together" -> "settings/music_together"
            "jiosaavn" -> "settings/jiosaavn"
            "deezer" -> "settings/deezer"
            "sources" -> "settings/sources"
            "lyrics" -> "settings/lyrics"
            "lyrics_providers" -> "settings/lyrics/providers"
            "lyrics_romanisation" -> "settings/lyrics/romanisation"
            "content" -> "settings/content"
            "language_packs" -> "settings/language_packs"
            "behavior" -> "settings/privacy"
            "android_auto" -> "settings/android_auto"
            "integration" -> "settings/integration"
            "discord" -> "settings/discord"
            "discord_experimental" -> "settings/discord/experimental"
            "tidal" -> "settings/tidal"
            "qobuz" -> "settings/qobuz"
            "telegram" -> "settings/telegram"
            "ai_integration" -> "settings/ai_integration"
            "internet" -> "settings/internet"
            "po_token" -> PO_TOKEN_ROUTE
            "storage" -> "settings/storage"
            "export_songs" -> "settings/storage/export_songs"
            "downloads" -> "settings/downloads"
            "backup_restore" -> "settings/backup_restore"
            "system_developer" -> SettingsRepackTaxonomy.DEVELOPER_SUBMENU_ROUTE
            "logcat" -> SettingsRepackTaxonomy.LOGCAT_ROUTE
            "developer_options" -> SettingsRepackTaxonomy.DEBUG_SETTINGS_ROUTE
            "updates" -> "settings/update"
            "about" -> "settings/about"
            else -> return null
        }

    // Only these destinations declare the optional scrollTo={scrollTo} nav argument;
    // appending it to any other route would crash NavController.navigate.
    val supportsScroll =
        parentKey in
            setOf(
                "account",
                "stats",
                "appearance_studio",
                "appearance_extras",
                "navigation_bar",
                "playback",
                "content",
                "lyrics",
                "lyrics_providers",
                "lyrics_romanisation",
                "downloads",
                "sources",
                "deezer",
                "tidal",
                "qobuz",
                "jiosaavn",
                "telegram",
            )
    return if (!supportsScroll || scrollKey.isNullOrBlank()) route else "$route?scrollTo=$scrollKey"
}
