/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import moe.rukamori.archivetune.constants.ThemeColorSource

enum class RootSettingsSectionId(
    val id: String,
    val defaultTitle: String,
) {
    ACCOUNTS_SOURCES("accounts_sources", "Accounts & Sources"),
    PLAYBACK_AUDIO("playback_audio", "Playback & Audio"),
    LYRICS("lyrics", "Lyrics"),
    DOWNLOADS_STORAGE("downloads_storage", "Downloads & Storage"),
    APPEARANCE("appearance", "Appearance"),
    CONNECT_INTEGRATIONS("connect_integrations", "Connect & Integrations"),
    SYSTEM("system", "System"),
}

enum class LyricsSettingsTab(
    val route: String,
    val label: String,
) {
    GENERAL("settings/lyrics", "General"),
    PROVIDERS("settings/lyrics/providers", "Providers"),
    ANIMATIONS("settings/appearance/lyrics_animations", "Animations"),
    ROMANIZATION("settings/lyrics/romanisation", "Romanization"),
    ;

    companion object {
        fun fromRoute(route: String?): LyricsSettingsTab {
            val base = route?.substringBefore('?')?.trim().orEmpty()
            return entries.firstOrNull { it.route == base } ?: GENERAL
        }

        fun fromScrollKey(scrollKey: String?): LyricsSettingsTab {
            val normalized = scrollKey?.trim().orEmpty()
            return when {
                normalized.startsWith("roman") || normalized.contains("romaniz", ignoreCase = true) -> ROMANIZATION
                normalized.contains("provider", ignoreCase = true) ||
                    normalized == "lyrics_order" ||
                    normalized == "enable_musixmatch" -> PROVIDERS
                normalized.contains("anim", ignoreCase = true) ||
                    normalized.contains("fade", ignoreCase = true) ||
                    normalized.contains("blur", ignoreCase = true) ||
                    normalized.contains("glow", ignoreCase = true) -> ANIMATIONS
                else -> GENERAL
            }
        }
    }
}

data class SettingsQuickChip(
    val id: String,
    val label: String,
    val route: String,
    val count: Int? = null,
)

data class SettingsSubmenuDestination(
    val key: String,
    val title: String,
    val route: String,
)

data class SettingsSectionTaxonomy(
    val id: RootSettingsSectionId,
    val title: String,
    val rootVisibleKeys: List<String>,
    val searchableKeys: List<String>,
    val reachableRoutes: List<String>,
    val submenus: Map<String, List<SettingsSubmenuDestination>> = emptyMap(),
)

object SettingsRepackTaxonomy {
    const val DEVELOPER_SUBMENU_ROUTE = "settings/system/developer"
    const val DEBUG_SETTINGS_ROUTE = "settings/misc"
    const val LOGCAT_ROUTE = "settings/logcat"

    val rootSections: List<SettingsSectionTaxonomy> =
        listOf(
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.ACCOUNTS_SOURCES,
                title = RootSettingsSectionId.ACCOUNTS_SOURCES.defaultTitle,
                rootVisibleKeys = listOf("account", "sources"),
                searchableKeys =
                    listOf(
                        "account",
                        "sources",
                        "content",
                        "tidal",
                        "qobuz",
                        "deezer",
                        "jiosaavn",
                        "po_token",
                    ),
                reachableRoutes =
                    listOf(
                        "settings/account",
                        "settings/sources",
                        "settings/content",
                        "settings/tidal",
                        "settings/qobuz",
                        "settings/deezer",
                        "settings/jiosaavn",
                        PO_TOKEN_ROUTE,
                    ),
            ),
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.PLAYBACK_AUDIO,
                title = RootSettingsSectionId.PLAYBACK_AUDIO.defaultTitle,
                rootVisibleKeys = listOf("playback", "playback_pro_dsp", "android_auto"),
                searchableKeys = listOf("playback", "playback_pro_dsp", "android_auto"),
                reachableRoutes =
                    listOf(
                        "settings/player",
                        "settings/player?scrollTo=pro_audiophile",
                        "settings/android_auto",
                    ),
            ),
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.LYRICS,
                title = RootSettingsSectionId.LYRICS.defaultTitle,
                rootVisibleKeys = listOf("lyrics"),
                searchableKeys =
                    listOf(
                        "lyrics",
                        "lyrics_providers",
                        "lyrics_animations",
                        "lyrics_romanisation",
                    ),
                reachableRoutes = LyricsSettingsTab.entries.map { it.route },
                submenus =
                    mapOf(
                        "settings/lyrics" to
                            LyricsSettingsTab.entries.map { tab ->
                                SettingsSubmenuDestination(
                                    key = tab.name.lowercase(),
                                    title = tab.label,
                                    route = tab.route,
                                )
                            },
                    ),
            ),
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.DOWNLOADS_STORAGE,
                title = RootSettingsSectionId.DOWNLOADS_STORAGE.defaultTitle,
                rootVisibleKeys = listOf("downloads", "export_songs", "storage"),
                searchableKeys = listOf("downloads", "export_songs", "storage"),
                reachableRoutes =
                    listOf(
                        "settings/downloads",
                        "settings/storage/export_songs",
                        "settings/storage",
                    ),
            ),
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.APPEARANCE,
                title = RootSettingsSectionId.APPEARANCE.defaultTitle,
                rootVisibleKeys =
                    listOf(
                        "appearance_studio",
                        "appearance_extras",
                        "canvas",
                        "mascot",
                    ),
                searchableKeys =
                    listOf(
                        "appearance_studio",
                        "appearance",
                        "appearance_extras",
                        "aod",
                        "navigation_bar",
                        "canvas",
                        "mascot",
                    ),
                reachableRoutes =
                    listOf(
                        "settings/appearance_studio",
                        "settings/appearance_studio/theme",
                        "settings/appearance_studio/player",
                        "settings/appearance_studio/details",
                        "settings/appearance/palette_picker",
                        "settings/appearance/icon",
                        "settings/appearance/navigation_bar",
                        "customize_background",
                        "settings/canvas",
                        "settings/appearance/aod_customized",
                        "settings/appearance/extras",
                        "settings/mascot",
                    ),
            ),
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.CONNECT_INTEGRATIONS,
                title = RootSettingsSectionId.CONNECT_INTEGRATIONS.defaultTitle,
                rootVisibleKeys =
                    listOf(
                        "connect_pc",
                        "music_together",
                        "integration",
                        "ai_integration",
                    ),
                searchableKeys =
                    listOf(
                        "connect_pc",
                        "music_together",
                        "integration",
                        "discord_experimental",
                        "telegram",
                        "ai_integration",
                    ),
                reachableRoutes =
                    listOf(
                        "settings/connect",
                        "settings/music_together",
                        "settings/integration",
                        "settings/discord",
                        "settings/discord/experimental",
                        "settings/lastfm",
                        "settings/telegram",
                        "settings/ai_integration",
                    ),
            ),
            SettingsSectionTaxonomy(
                id = RootSettingsSectionId.SYSTEM,
                title = RootSettingsSectionId.SYSTEM.defaultTitle,
                rootVisibleKeys =
                    listOf(
                        "backup_restore",
                        "behavior",
                        "internet",
                        "updates",
                        "about",
                        "system_developer",
                    ),
                searchableKeys =
                    listOf(
                        "backup_restore",
                        "behavior",
                        "internet",
                        "updates",
                        "about",
                        "system_developer",
                        "developer_options",
                        "logcat",
                        "modified_settings",
                        "stats",
                        "language_packs",
                        "default_links",
                    ),
                reachableRoutes =
                    listOf(
                        "settings/backup_restore",
                        "settings/privacy",
                        "settings/internet",
                        "settings/update",
                        "settings/about",
                        DEVELOPER_SUBMENU_ROUTE,
                        DEBUG_SETTINGS_ROUTE,
                        LOGCAT_ROUTE,
                        "settings/modified",
                        "settings/language_packs",
                    ),
                submenus =
                    mapOf(
                        DEVELOPER_SUBMENU_ROUTE to
                            listOf(
                                SettingsSubmenuDestination(
                                    key = "developer_options",
                                    title = "Debug & Diagnostics",
                                    route = DEBUG_SETTINGS_ROUTE,
                                ),
                                SettingsSubmenuDestination(
                                    key = "logcat",
                                    title = "Logcat",
                                    route = LOGCAT_ROUTE,
                                ),
                            ),
                    ),
            ),
        )

    fun presetLabel(preset: SettingsProfilePreset): String =
        when (preset) {
            SettingsProfilePreset.MINIMAL -> "Fast"
            SettingsProfilePreset.BALANCED -> "Default"
            SettingsProfilePreset.MAX_FEATURES -> "Full DSP"
        }

    fun buildQuickChips(modifiedCount: Int): List<SettingsQuickChip> {
        val safeCount = modifiedCount.coerceAtLeast(0)
        return listOf(
            SettingsQuickChip(
                id = "modified",
                label = "Modified ($safeCount)",
                route = "settings/modified",
                count = safeCount,
            ),
            SettingsQuickChip(
                id = "downloads",
                label = "Downloads",
                route = "settings/downloads",
            ),
            SettingsQuickChip(
                id = "connect",
                label = "Connect",
                route = "settings/connect",
            ),
            SettingsQuickChip(
                id = "backup",
                label = "Backup",
                route = "settings/backup_restore",
            ),
        )
    }

    fun formatAccountsSummary(
        activeSources: List<String>,
        ytmSignedIn: Boolean,
    ): String {
        val normalized = activeSources.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (normalized.isEmpty()) {
            return if (ytmSignedIn) "YTM · Signed in" else "Not signed in"
        }
        return if (normalized.size <= 3) {
            normalized.joinToString(" · ")
        } else {
            "${normalized.take(3).joinToString(" · ")} +${normalized.size - 3}"
        }
    }

    fun formatSignedInBadge(signedInCount: Int): String? =
        if (signedInCount > 0) "Signed in" else null

    fun formatPlaybackSummary(
        activePreset: SettingsProfilePreset?,
        smartDjEnabled: Boolean,
        bitPerfectEnabled: Boolean,
        equalizerEnabled: Boolean,
        crossfadeEnabled: Boolean,
    ): String {
        val baseMode =
            when (activePreset) {
                SettingsProfilePreset.MINIMAL -> "Fast"
                SettingsProfilePreset.BALANCED -> "Balanced"
                SettingsProfilePreset.MAX_FEATURES -> "Full DSP"
                null -> "Custom"
            }
        val activeFeature =
            when {
                bitPerfectEnabled -> "Bit-Perfect"
                smartDjEnabled -> "Dynamic"
                equalizerEnabled -> "EQ Active"
                crossfadeEnabled -> "Crossfade"
                else -> "Standard"
            }
        return "$baseMode · $activeFeature"
    }

    fun formatLyricsSummary(
        romanizationEnabled: Boolean,
        translationEnabled: Boolean,
        tempoSyncEnabled: Boolean,
        providerCount: Int,
    ): String {
        val parts =
            buildList {
                if (tempoSyncEnabled) add("Tempo Sync")
                if (romanizationEnabled) add("Romanization")
                if (translationEnabled) add("Translation")
                if (isEmpty()) add("${providerCount.coerceAtLeast(1)} providers")
            }
        return parts.take(2).joinToString(" · ")
    }

    fun formatDownloadsSummary(
        downloadedCount: Int,
        queuedCount: Int,
    ): String {
        val safeDownloaded = downloadedCount.coerceAtLeast(0)
        val safeQueued = queuedCount.coerceAtLeast(0)
        return if (safeDownloaded == 0) {
            "Offline · $safeQueued queued"
        } else {
            "$safeDownloaded tracks · $safeQueued queued"
        }
    }

    fun formatStorageSummary(
        usedLabel: String?,
        smartTrimmerEnabled: Boolean,
    ): String {
        val cleanUsed = usedLabel?.trim().orEmpty()
        return when {
            cleanUsed.isNotEmpty() && smartTrimmerEnabled -> "$cleanUsed · Auto-trim"
            cleanUsed.isNotEmpty() -> cleanUsed
            smartTrimmerEnabled -> "Auto-trim active"
            else -> "Cache & local files"
        }
    }

    fun formatAppearanceSummary(
        activePreset: SettingsProfilePreset?,
        dynamicColors: Boolean,
        amoledDark: Boolean,
        themeColorSource: ThemeColorSource? = null,
    ): String {
        val mode =
            when {
                amoledDark -> "Pure Black"
                activePreset == SettingsProfilePreset.MINIMAL -> "Fast"
                activePreset == SettingsProfilePreset.MAX_FEATURES -> "Full FX"
                else -> "Balanced"
            }
        val colorTag =
            when (themeColorSource) {
                ThemeColorSource.WALLPAPER -> "Wallpaper"
                ThemeColorSource.SONG -> "Song Dynamic"
                ThemeColorSource.MANUAL -> "Custom Palette"
                null -> if (dynamicColors) "Dynamic" else "Custom Palette"
            }
        return "$mode · $colorTag"
    }

    fun formatConnectSummary(
        isConnected: Boolean,
        isPaired: Boolean,
        peerName: String?,
        serverName: String?,
    ): String {
        val device = peerName?.trim()?.takeIf { it.isNotEmpty() }
            ?: serverName?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            isConnected && device != null -> "Connected · $device"
            isConnected -> "Connected · Desktop"
            isPaired && device != null -> "Paired · $device"
            isPaired -> "Paired · Ready"
            else -> "Desktop bridge · Offline"
        }
    }

    fun formatSystemSummary(
        versionName: String,
        hasUpdate: Boolean,
        modifiedCount: Int,
    ): String {
        val cleanVersion = versionName.trim().removePrefix("v")
        return when {
            hasUpdate -> "Update available · v$cleanVersion"
            modifiedCount > 0 -> "v$cleanVersion · $modifiedCount modified"
            else -> "v$cleanVersion · Up to date"
        }
    }
}
