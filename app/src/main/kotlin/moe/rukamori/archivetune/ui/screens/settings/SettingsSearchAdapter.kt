/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

internal object SettingsSearch {
    fun normalizeText(text: String) = SettingsSearchIndex.normalizeText(text)

    class Catalog(groups: List<SettingsGroup>) {
        private val rows = groups.flatMap { group ->
            group.items.flatMap { item ->
                listOf(item to null) + item.children.map { item to it }
            }
        }

        val entries = rows.map { (item, child) ->
            if (child == null) {
                SettingsSearchIndex.Entry(item.title, item.keywords, item.subtitle, key = item.key)
            } else {
                SettingsSearchIndex.Entry(
                    title = child.title,
                    keywords = child.keywords,
                    scrollKey = child.scrollKey,
                    context = item.keywords + listOfNotNull(item.title, item.subtitle),
                )
            }
        }

        fun result(index: Int, routeFor: (String, String) -> String?): SearchResultItem {
            val (item, child) = rows[index]
            return SearchResultItem(
                title = child?.title ?: item.title,
                parentTitle = if (child == null) item.subtitle.orEmpty() else item.title,
                parentIcon = item.icon,
                parentKey = item.key,
                parentAccentColor = item.accentColor,
                parentRoute = child?.let { routeFor(item.key, it.scrollKey) },
                scrollKey = child?.scrollKey,
                onClick = item.onClick,
                switchControl = if (child == null) item.switchControl else child.switchControl,
            )
        }
    }

    fun search(
        groups: List<SettingsGroup>,
        rawQuery: String,
        routeFor: (String, String) -> String?,
    ): List<SearchResultItem> {
        val catalog = Catalog(groups)
        return SettingsSearchIndex.Index(catalog.entries).search(rawQuery).map { catalog.result(it, routeFor) }
    }
}
