/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import androidx.compose.runtime.Immutable

enum class HomeSection {
    MIXES_FOR_YOU,
    SPEED_DIAL,
    QUICK_PICKS,
    SPOTIFY_DAILY_DISCOVER,
    SPOTIFY_TRENDING,
    COMMUNITY,
    ACCOUNT_PLAYLISTS,
    FORGOTTEN_FAVORITES,
    SIMILAR_RECOMMENDATIONS,
    YOUTUBE_HOME_SECTIONS,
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
    )

fun parseHomeSectionOrder(raw: String?): List<HomeSection> {
    if (raw.isNullOrBlank()) return DefaultHomeSectionOrder
    val parsed =
        raw
            .split(',')
            .mapNotNull { token ->
                val trimmed = token.trim()
                HomeSection.entries.firstOrNull { it.name == trimmed }
            }.distinct()
    val missing = DefaultHomeSectionOrder.filterNot(parsed::contains)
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
        .mapNotNull { token ->
            val trimmed = token.trim()
            HomeSection.entries.firstOrNull { it.name == trimmed }
        }.toSet()
}

fun serializeDisabledHomeSections(disabled: Set<HomeSection>): String =
    DefaultHomeSectionOrder
        .filter(disabled::contains)
        .joinToString(",") { it.name }
