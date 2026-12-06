/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.component

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DisabledHomeSectionsKey
import moe.rukamori.archivetune.constants.HomeFeedStyle
import moe.rukamori.archivetune.constants.HomeFeedStyleKey
import moe.rukamori.archivetune.constants.HomeSectionOrderKey
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.home.HomeSection
import moe.rukamori.archivetune.home.defaultHomeSectionOrder
import moe.rukamori.archivetune.home.readHomeSectionsConfig
import moe.rukamori.archivetune.home.serializeDisabledHomeSections
import moe.rukamori.archivetune.home.serializeHomeSectionOrder
import moe.rukamori.archivetune.ui.screens.HomeLayoutWireframeCard
import moe.rukamori.archivetune.utils.PreferenceStore
import moe.rukamori.archivetune.utils.dataStore
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun CustomizeHomeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val preferences by context.dataStore.data.collectAsStateWithLifecycle(initialValue = null)
    val initialPreferences = preferences ?: return
    val initialConfig = initialPreferences.readHomeSectionsConfig()
    var style by remember { mutableStateOf(initialPreferences[HomeFeedStyleKey].toEnum(HomeFeedStyle.STANDARD)) }
    val sections = remember { mutableStateListOf(*initialConfig.order.toTypedArray()) }
    val disabledState = remember { mutableStateOf(initialConfig.disabled) }
    val visibleSections =
        if (style == HomeFeedStyle.NOW || style == HomeFeedStyle.COVERS) {
            sections.toList()
        } else {
            sections.filterNot { it == HomeSection.CONTINUE_LISTEN || it == HomeSection.PINNED_PLAYLISTS }
        }
    val lazyListState = rememberLazyListState()
    fun moveSection(from: HomeSection, to: HomeSection) {
        val fromIndex = sections.indexOf(from)
        val toIndex = sections.indexOf(to)
        sections.add(toIndex, sections.removeAt(fromIndex))
    }

    val reorderableState =
        rememberReorderableLazyListState(lazyListState) { from, to ->
            moveSection(visibleSections[from.index], visibleSections[to.index])
        }

    DefaultDialog(
        onDismiss = onDismiss,
        constrainContentHeight = true,
        buttons = {
            TextButton(
                onClick = {
                    sections.clear()
                    sections.addAll(defaultHomeSectionOrder(style))
                    disabledState.value = emptySet()
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.reset))
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.cancel))
            }
            TextButton(
                onClick = {
                    val order = serializeHomeSectionOrder(sections.toList())
                    val disabled = serializeDisabledHomeSections(disabledState.value)
                    val selectedStyle = style.name
                    PreferenceStore.launchEdit(context.dataStore) {
                        this[HomeFeedStyleKey] = selectedStyle
                        this[HomeSectionOrderKey] = order
                        this[DisabledHomeSectionsKey] = disabled
                    }
                    onDismiss()
                },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
    ) {
        Column(modifier = Modifier.padding(top = 4.dp)) {
            Text(
                text = stringResource(R.string.customize_home_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.home_feed_style),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            LazyRow(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(HomeFeedStyle.entries, key = { it.name }) { option ->
                    HomeLayoutWireframeCard(
                        style = option,
                        selected = option == style,
                        onClick = { style = option },
                    )
                }
            }
            Text(
                text = stringResource(R.string.customize_home_sections_order),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            LazyColumn(
                state = lazyListState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = visibleSections,
                    key = { _, section -> section.name },
                    contentType = { _, _ -> "home_section_order_item" },
                ) { index, section ->
                    val isEnabled = section !in disabledState.value
                    val moveUpLabel = stringResource(R.string.home_move_up)
                    val moveDownLabel = stringResource(R.string.home_move_down)
                    ReorderableItem(reorderableState, key = section.name) {
                        val contentColor = MaterialTheme.colorScheme.onSurface

                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        customActions = buildList {
                                            visibleSections.getOrNull(index - 1)?.let { previous ->
                                                add(CustomAccessibilityAction(moveUpLabel) {
                                                    moveSection(section, previous)
                                                    true
                                                })
                                            }
                                            visibleSections.getOrNull(index + 1)?.let { next ->
                                                add(CustomAccessibilityAction(moveDownLabel) {
                                                    moveSection(section, next)
                                                    true
                                                })
                                            }
                                        }
                                    }
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.drag_handle),
                                contentDescription = null,
                                tint = contentColor.copy(alpha = 0.6f),
                                modifier =
                                    Modifier
                                        .size(20.dp)
                                        .draggableHandle(),
                            )
                            Column(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .alpha(if (isEnabled) 1f else 0.5f),
                            ) {
                                Text(
                                    text = stringResource(section.titleResId()),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = contentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                section.subtitleResId()?.let { subRes ->
                                    Text(
                                        text = stringResource(subRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Switch(
                                checked = isEnabled,
                                onCheckedChange = { checked ->
                                    disabledState.value =
                                        if (checked) {
                                            disabledState.value - section
                                        } else {
                                            disabledState.value + section
                                        }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@StringRes
private fun HomeSection.titleResId(): Int =
    when (this) {
        HomeSection.MIXES_FOR_YOU -> R.string.home_mix_pages_title
        HomeSection.SPEED_DIAL -> R.string.speed_dial
        HomeSection.QUICK_PICKS -> R.string.quick_picks
        HomeSection.SPOTIFY_DAILY_DISCOVER -> R.string.your_daily_discover
        HomeSection.SPOTIFY_TRENDING -> R.string.trending_songs_for_you
        HomeSection.COMMUNITY -> R.string.filter_community_playlists
        HomeSection.ACCOUNT_PLAYLISTS -> R.string.your_youtube_playlists
        HomeSection.FORGOTTEN_FAVORITES -> R.string.forgotten_favorites
        HomeSection.SIMILAR_RECOMMENDATIONS -> R.string.similar_to
        HomeSection.CONTINUE_LISTEN -> R.string.keep_listening
        HomeSection.PINNED_PLAYLISTS -> R.string.home_section_pinned_playlists
        HomeSection.YOUTUBE_HOME_SECTIONS -> R.string.home_section_youtube_shelves
    }

@StringRes
private fun HomeSection.subtitleResId(): Int? =
    when (this) {
        HomeSection.MIXES_FOR_YOU -> R.string.home_section_mixes_subtitle
        HomeSection.SPEED_DIAL -> R.string.home_section_speed_dial_subtitle
        else -> null
    }
