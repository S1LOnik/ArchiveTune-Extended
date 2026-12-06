/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.Preferences
import moe.rukamori.archivetune.constants.DisabledHomeSectionsKey
import moe.rukamori.archivetune.constants.HomeFeedStyle
import moe.rukamori.archivetune.constants.HomeFeedStyleKey
import moe.rukamori.archivetune.constants.HomeHiddenSectionsKey
import moe.rukamori.archivetune.constants.HomeSectionOrderKey
import moe.rukamori.archivetune.extensions.toEnum

enum class HomeSection(val legacyKey: String) {
    MIXES_FOR_YOU("mix_pages"),
    SPEED_DIAL("speed_dial"),
    QUICK_PICKS("quick_picks"),
    SPOTIFY_DAILY_DISCOVER("spotify_playlists"),
    SPOTIFY_TRENDING("spotify_trending"),
    COMMUNITY("community"),
    ACCOUNT_PLAYLISTS("account_playlists"),
    FORGOTTEN_FAVORITES("forgotten_favorites"),
    SIMILAR_RECOMMENDATIONS("similar_recommendations"),
    YOUTUBE_HOME_SECTIONS("remote_sections"),
    CONTINUE_LISTEN("continue_listen"),
    PINNED_PLAYLISTS("pinned_playlists"),
    ;

    companion object {
        fun fromStoredKey(key: String): HomeSection? = entries.firstOrNull { it.name == key || it.legacyKey == key }
    }
}

@Immutable
data class HomeSectionsConfig(
    val order: List<HomeSection> = DefaultHomeSectionOrder,
    val disabled: Set<HomeSection> = emptySet(),
) {
    val enabledOrder: List<HomeSection>
        get() = order.filterNot(disabled::contains)

    fun isEnabled(section: HomeSection): Boolean = section !in disabled
}

val DefaultHomeSectionOrder: List<HomeSection> =
    listOf(
        HomeSection.MIXES_FOR_YOU,
        HomeSection.SPEED_DIAL,
        HomeSection.QUICK_PICKS,
        HomeSection.SPOTIFY_DAILY_DISCOVER,
        HomeSection.SPOTIFY_TRENDING,
        HomeSection.COMMUNITY,
        HomeSection.ACCOUNT_PLAYLISTS,
        HomeSection.FORGOTTEN_FAVORITES,
        HomeSection.SIMILAR_RECOMMENDATIONS,
        HomeSection.YOUTUBE_HOME_SECTIONS,
        HomeSection.CONTINUE_LISTEN,
        HomeSection.PINNED_PLAYLISTS,
    )

fun defaultHomeSectionOrder(style: HomeFeedStyle): List<HomeSection> =
    when (style) {
        HomeFeedStyle.NOW, HomeFeedStyle.COVERS -> listOf(
            HomeSection.QUICK_PICKS,
            HomeSection.CONTINUE_LISTEN,
            HomeSection.PINNED_PLAYLISTS,
            HomeSection.MIXES_FOR_YOU,
            HomeSection.SPOTIFY_DAILY_DISCOVER,
            HomeSection.SPOTIFY_TRENDING,
            HomeSection.COMMUNITY,
            HomeSection.SPEED_DIAL,
            HomeSection.ACCOUNT_PLAYLISTS,
            HomeSection.FORGOTTEN_FAVORITES,
            HomeSection.SIMILAR_RECOMMENDATIONS,
            HomeSection.YOUTUBE_HOME_SECTIONS,
        )
        else -> DefaultHomeSectionOrder
    }

fun parseHomeSectionOrder(
    raw: String?,
    defaultOrder: List<HomeSection> = DefaultHomeSectionOrder,
): List<HomeSection> {
    if (raw.isNullOrBlank()) return defaultOrder
    val parsed =
        raw
            .split(',')
            .mapNotNull { HomeSection.fromStoredKey(it.trim()) }.distinct()
    val missing = defaultOrder.filterNot(parsed::contains)
    return parsed + missing
}

fun serializeHomeSectionOrder(order: List<HomeSection>): String {
    val normalized = order.distinct() + DefaultHomeSectionOrder.filterNot(order::contains)
    return normalized.joinToString(",") { it.name }
}

fun parseDisabledHomeSections(raw: String?): Set<HomeSection> {
    if (raw.isNullOrBlank()) return emptySet()
    return raw
        .split(',')
        .mapNotNull { HomeSection.fromStoredKey(it.trim()) }.toSet()
}

fun serializeDisabledHomeSections(disabled: Set<HomeSection>): String =
    DefaultHomeSectionOrder
        .filter(disabled::contains)
        .joinToString(",") { it.name }

fun Preferences.readHomeSectionsConfig(): HomeSectionsConfig =
    HomeSectionsConfig(
        order =
            parseHomeSectionOrder(
                this[HomeSectionOrderKey],
                defaultHomeSectionOrder(this[HomeFeedStyleKey].toEnum(HomeFeedStyle.STANDARD)),
            ),
        disabled = this[DisabledHomeSectionsKey]?.let(::parseDisabledHomeSections)
            ?: this[HomeHiddenSectionsKey].orEmpty().mapNotNull(HomeSection::fromStoredKey).toSet(),
    )
