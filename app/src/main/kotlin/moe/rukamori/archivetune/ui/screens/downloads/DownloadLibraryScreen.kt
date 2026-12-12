/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.screens.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import moe.rukamori.archivetune.downloads.AuditScanPhase
import moe.rukamori.archivetune.downloads.AuditScanState
import moe.rukamori.archivetune.downloads.BatchAuditCounts
import moe.rukamori.archivetune.downloads.BatchAuditVerdict
import moe.rukamori.archivetune.downloads.BatchTrackAuditResult
import moe.rukamori.archivetune.downloads.DownloadAuditFilter
import moe.rukamori.archivetune.downloads.OfflineLibraryBatchAuditSummary
import moe.rukamori.archivetune.downloads.upgradeable
import moe.rukamori.archivetune.downloads.filterAudits
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.ShowAuditBadgesKey
import moe.rukamori.archivetune.downloads.DownloadEntryUiModel
import moe.rukamori.archivetune.downloads.DownloadMediaType
import moe.rukamori.archivetune.downloads.DownloadSectionUiModel
import moe.rukamori.archivetune.extensions.toMediaItem
import moe.rukamori.archivetune.playback.queues.ListQueue
import moe.rukamori.archivetune.ui.component.AuditBadgePill
import moe.rukamori.archivetune.ui.component.EmptyPlaceholder
import moe.rukamori.archivetune.ui.component.TrackAuditBottomSheet
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.ui.utils.formatFileSize
import moe.rukamori.archivetune.utils.makeTimeString
import moe.rukamori.archivetune.utils.rememberPreference
import moe.rukamori.archivetune.viewmodels.DownloadLibraryEvent
import moe.rukamori.archivetune.viewmodels.DownloadRemovalConfirmation
import moe.rukamori.archivetune.viewmodels.DownloadLibraryScreenState
import moe.rukamori.archivetune.viewmodels.DownloadLibraryTab
import moe.rukamori.archivetune.viewmodels.DownloadLibraryViewModel
import moe.rukamori.archivetune.viewmodels.OfflineBatchAuditUiState

@Composable
fun DownloadLibraryScreen(
    navController: NavController,
    viewModel: DownloadLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.screenState.collectAsStateWithLifecycle()
    val auditScan by viewModel.auditScan.collectAsStateWithLifecycle()
    val offlineBatchAuditState by viewModel.offlineBatchAuditState.collectAsStateWithLifecycle()
    val playerConnection = LocalPlayerConnection.current
    val snackbarHostState = remember { SnackbarHostState() }
    val (showAuditBadges) = rememberPreference(ShowAuditBadgesKey, defaultValue = true)
    var inspectedSongId by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectedTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectedArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var canUpgrade by rememberSaveable { mutableStateOf(false) }
    val onInspectEntry: (DownloadEntryUiModel) -> Unit = { entry ->
        inspectedSongId = entry.songIds.firstOrNull() ?: entry.playbackMetadata?.id ?: entry.id
        canUpgrade = entry.audit?.upgradeable() == true
        inspectedTitle = entry.title
        inspectedArtist = entry.supportingText
    }

    LaunchedEffect(viewModel, playerConnection) {
        viewModel.events.collect { event ->
            when (event) {
                is DownloadLibraryEvent.Message -> {
                    snackbarHostState.showSnackbar(navController.context.getString(event.messageRes))
                }

                is DownloadLibraryEvent.Navigate -> {
                    navController.navigate(event.route)
                }

                is DownloadLibraryEvent.PlaySong -> {
                    playerConnection?.playQueue(
                        ListQueue(
                            title = event.metadata.title,
                            items = event.queue.map { metadata -> metadata.toMediaItem() },
                            startIndex = event.startIndex,
                        ),
                    )
                }
            }
        }
    }

    DownloadLibraryScreenContent(
        state = state,
        auditScan = auditScan,
        offlineBatchAuditState = offlineBatchAuditState,
        onUpgrade = { viewModel.upgradeDownloads() },
        onScan = viewModel::scanAllDownloads,
        onCancelScan = viewModel::cancelAudit,
        onAuditOfflineLibrary = viewModel::auditOfflineLibrary,
        onCancelOfflineBatchAudit = viewModel::cancelOfflineBatchAudit,
        onShowOfflineBatchSummary = viewModel::openOfflineBatchAuditSummary,
        snackbarHostState = snackbarHostState,
        showAuditBadges = showAuditBadges,
        onBack = navController::navigateUp,
        onBackToMain = navController::backToMain,
        onActivateSearch = viewModel::activateSearch,
        onCloseSearch = viewModel::closeSearch,
        onSubmitSearch = viewModel::submitSearch,
        onQueryChange = viewModel::updateQuery,
        onClearQuery = viewModel::clearQuery,
        onTabSelected = viewModel::selectTab,
        onOpenEntry = viewModel::open,
        onInspectEntry = onInspectEntry,
        onPauseEntry = viewModel::pause,
        onResumeEntry = viewModel::resume,
        onRemoveEntry = viewModel::remove,
        onRequestRemoveEntry = viewModel::requestRemove,
        onPauseSection = viewModel::pause,
        onResumeSection = viewModel::resume,
        onRemoveSection = viewModel::remove,
        onRequestRemoveSection = viewModel::requestRemove,
        onConfirmRemove = viewModel::confirmRemove,
        onDismissRemoveConfirmation = viewModel::dismissRemoveConfirmation,
    )

    val activeInspectedSongId = inspectedSongId
    if (activeInspectedSongId != null) {
        val auditSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { inspectedSongId = null },
            sheetState = auditSheetState,
        ) {
            if (canUpgrade) {
                TextButton(enabled = auditScan.phase != AuditScanPhase.Running, onClick = {
                    viewModel.upgradeDownloads(activeInspectedSongId)
                    inspectedSongId = null
                }) { Text("Upgrade to Hi-Res") }
            }
            TrackAuditBottomSheet(
                songId = activeInspectedSongId,
                songTitle = inspectedTitle,
                artistText = inspectedArtist,
                onDismiss = { inspectedSongId = null },
            )
        }
    }

    val batchSummary = offlineBatchAuditState.summary
    if (offlineBatchAuditState.showSummarySheet && batchSummary != null) {
        OfflineLibraryBatchAuditSummarySheet(
            summary = batchSummary,
            onInspectTrack = { track ->
                viewModel.dismissOfflineBatchAuditSummary()
                canUpgrade = false
                inspectedSongId = track.songId
                inspectedTitle = track.title
                inspectedArtist = track.artist.ifBlank { null }
            },
            onDismiss = viewModel::dismissOfflineBatchAuditSummary,
        )
    }
}

@Composable
private fun DownloadLibraryScreenContent(
    state: DownloadLibraryScreenState,
    auditScan: AuditScanState,
    offlineBatchAuditState: OfflineBatchAuditUiState,
    onUpgrade: () -> Unit,
    onScan: () -> Unit,
    onCancelScan: () -> Unit,
    onAuditOfflineLibrary: () -> Unit,
    onCancelOfflineBatchAudit: () -> Unit,
    onShowOfflineBatchSummary: () -> Unit,
    snackbarHostState: SnackbarHostState,
    showAuditBadges: Boolean,
    onBack: () -> Unit,
    onBackToMain: () -> Unit,
    onActivateSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSubmitSearch: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onTabSelected: (DownloadLibraryTab) -> Unit,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onInspectEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
    onConfirmRemove: () -> Unit,
    onDismissRemoveConfirmation: () -> Unit,
) {
    val selectedTab = state.selectedTab()
    var auditFilter by rememberSaveable { mutableStateOf(DownloadAuditFilter.All) }
    val query = state.query()
    val isSearchActive = state.isSearchActive()
    val tabs = remember { DownloadLibraryTab.entries }
    val pagerState = rememberPagerState(initialPage = tabs.indexOf(selectedTab), pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    BackHandler(enabled = isSearchActive, onBack = onCloseSearch)

    LaunchedEffect(selectedTab) {
        val targetPage = tabs.indexOf(selectedTab)
        if (pagerState.currentPage != targetPage) pagerState.animateScrollToPage(targetPage)
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page -> onTabSelected(tabs[page]) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AnimatedContent(
                targetState = isSearchActive,
                transitionSpec = {
                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                        fadeOut(spring(stiffness = Spring.StiffnessMediumLow))
                },
                label = "downloadLibraryTopBar",
            ) { searching ->
                if (searching) {
                    SearchBar(
                        inputField = {
                            SearchBarDefaults.InputField(
                                query = query,
                                onQueryChange = onQueryChange,
                                onSearch = { onSubmitSearch() },
                                expanded = false,
                                onExpandedChange = {},
                                placeholder = { Text(stringResource(R.string.search_downloads)) },
                                leadingIcon = {
                                    IconButton(onClick = onCloseSearch) {
                                        Icon(
                                            painter = painterResource(R.drawable.arrow_back),
                                            contentDescription = stringResource(R.string.back_button_desc),
                                        )
                                    }
                                },
                                trailingIcon =
                                    if (query.isNotEmpty()) {
                                        {
                                            IconButton(onClick = onClearQuery) {
                                                Icon(
                                                    painter = painterResource(R.drawable.close),
                                                    contentDescription = stringResource(R.string.close),
                                                )
                                            }
                                        }
                                    } else {
                                        null
                                    },
                            )
                        },
                        expanded = false,
                        onExpandedChange = {},
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(top = 8.dp, bottom = 4.dp),
                    ) {}
                } else {
                    Column {
                        MediumFlexibleTopAppBar(
                            title = {
                                Text(
                                    text = stringResource(R.string.downloads),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            navigationIcon = {
                                moe.rukamori.archivetune.ui.component.IconButton(
                                    onClick = onBack,
                                    onLongClick = onBackToMain,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.arrow_back),
                                        contentDescription = null,
                                    )
                                }
                            },
                            actions = {
                                IconButton(onClick = onActivateSearch) {
                                    Icon(
                                        painter = painterResource(R.drawable.search),
                                        contentDescription = stringResource(R.string.search),
                                    )
                                }
                            },
                            colors =
                                TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    scrolledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                ),
                            scrollBehavior = scrollBehavior,
                        )
                        DownloadTabs(
                            tabs = tabs,
                            pagerState = pagerState,
                            onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                        )
                        if (tabs[pagerState.currentPage] == DownloadLibraryTab.DOWNLOADED) {
                            TextButton(enabled = auditScan.phase != AuditScanPhase.Running, onClick = onUpgrade) {
                                Text("Upgrade Fake/Lossy to Hi-Res")
                            }
                            DownloadAuditControls(
                                filter = auditFilter,
                                onFilter = { auditFilter = it },
                                scan = auditScan,
                                offlineBatchAuditState = offlineBatchAuditState,
                                onScan = onScan,
                                onCancel = onCancelScan,
                                onAuditOfflineLibrary = onAuditOfflineLibrary,
                                onCancelOfflineBatchAudit = onCancelOfflineBatchAudit,
                                onShowOfflineBatchSummary = onShowOfflineBatchSummary,
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0.dp),
    ) { innerPadding ->
        when (state) {
            is DownloadLibraryScreenState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    ContainedLoadingIndicator()
                }
            }

            is DownloadLibraryScreenState.Error -> {
                EmptyPlaceholder(
                    icon = R.drawable.error,
                    text = stringResource(state.messageRes),
                    modifier = Modifier.padding(innerPadding),
                )
            }

            is DownloadLibraryScreenState.Empty -> {
                DownloadPager(
                    pagerState = pagerState,
                    query = query,
                    auditFilter = auditFilter,
                    downloadedSections = emptyList(),
                    progressSections = emptyList(),
                    contentPadding = innerPadding,
                    showAuditBadges = showAuditBadges,
                    onOpenEntry = onOpenEntry,
                    onInspectEntry = onInspectEntry,
                    onPauseEntry = onPauseEntry,
                    onResumeEntry = onResumeEntry,
                    onRemoveEntry = onRemoveEntry,
                    onRequestRemoveEntry = onRequestRemoveEntry,
                    onPauseSection = onPauseSection,
                    onResumeSection = onResumeSection,
                    onRemoveSection = onRemoveSection,
                    onRequestRemoveSection = onRequestRemoveSection,
                )
            }

            is DownloadLibraryScreenState.Success -> {
                DownloadPager(
                    pagerState = pagerState,
                    query = query,
                    auditFilter = auditFilter,
                    downloadedSections = remember(state.library.downloadedSections, auditFilter) {
                        state.library.downloadedSections.filterAudits(auditFilter)
                    },
                    progressSections = state.library.progressSections,
                    contentPadding = innerPadding,
                    showAuditBadges = showAuditBadges,
                    onOpenEntry = onOpenEntry,
                    onInspectEntry = onInspectEntry,
                    onPauseEntry = onPauseEntry,
                    onResumeEntry = onResumeEntry,
                    onRemoveEntry = onRemoveEntry,
                    onRequestRemoveEntry = onRequestRemoveEntry,
                    onPauseSection = onPauseSection,
                    onResumeSection = onResumeSection,
                    onRemoveSection = onRemoveSection,
                    onRequestRemoveSection = onRequestRemoveSection,
                )
            }
        }
    }

    val pendingRemoval = state.pendingRemoval
    if (pendingRemoval != null) {
        AlertDialog(
            onDismissRequest = onDismissRemoveConfirmation,
            title = { Text(stringResource(R.string.remove_download)) },
            text = { Text(stringResource(pendingRemoval.confirmationMessageRes())) },
            confirmButton = {
                TextButton(onClick = onConfirmRemove) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRemoveConfirmation) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun DownloadTabs(
    tabs: List<DownloadLibraryTab>,
    pagerState: PagerState,
    onSelect: (Int) -> Unit,
) {
    PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = pagerState.currentPage == index,
                onClick = { onSelect(index) },
                icon = {
                    Icon(
                        painter =
                            painterResource(
                                if (tab == DownloadLibraryTab.DOWNLOADED) {
                                    R.drawable.offline
                                } else {
                                    R.drawable.download
                                },
                            ),
                        contentDescription = null,
                    )
                },
                text = {
                    Text(
                        text =
                            stringResource(
                                if (tab == DownloadLibraryTab.DOWNLOADED) {
                                    R.string.filter_downloaded
                                } else {
                                    R.string.download_in_progress
                                },
                            ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun DownloadPager(
    pagerState: PagerState,
    query: String,
    auditFilter: DownloadAuditFilter,
    downloadedSections: List<DownloadSectionUiModel>,
    progressSections: List<DownloadSectionUiModel>,
    contentPadding: PaddingValues,
    showAuditBadges: Boolean,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onInspectEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
) {
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        verticalAlignment = Alignment.Top,
    ) { page ->
        val inProgress = page == DownloadLibraryTab.PROGRESS.ordinal
        DownloadSections(
            sections = if (inProgress) progressSections else downloadedSections,
            inProgress = inProgress,
            filtered = query.isNotBlank() || (!inProgress && auditFilter != DownloadAuditFilter.All),
            contentPadding = contentPadding,
            showAuditBadges = showAuditBadges,
            onOpenEntry = onOpenEntry,
            onInspectEntry = onInspectEntry,
            onPauseEntry = onPauseEntry,
            onResumeEntry = onResumeEntry,
            onRemoveEntry = onRemoveEntry,
            onRequestRemoveEntry = onRequestRemoveEntry,
            onPauseSection = onPauseSection,
            onResumeSection = onResumeSection,
            onRemoveSection = onRemoveSection,
            onRequestRemoveSection = onRequestRemoveSection,
        )
    }
}

@Composable
private fun DownloadSections(
    sections: List<DownloadSectionUiModel>,
    inProgress: Boolean,
    filtered: Boolean,
    contentPadding: PaddingValues,
    showAuditBadges: Boolean,
    onOpenEntry: (DownloadEntryUiModel) -> Unit,
    onInspectEntry: (DownloadEntryUiModel) -> Unit,
    onPauseEntry: (DownloadEntryUiModel) -> Unit,
    onResumeEntry: (DownloadEntryUiModel) -> Unit,
    onRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onRequestRemoveEntry: (DownloadEntryUiModel) -> Unit,
    onPauseSection: (DownloadSectionUiModel) -> Unit,
    onResumeSection: (DownloadSectionUiModel) -> Unit,
    onRemoveSection: (DownloadSectionUiModel) -> Unit,
    onRequestRemoveSection: (DownloadSectionUiModel) -> Unit,
) {
    var expandedItemIds by remember { mutableStateOf(emptySet<String>()) }
    if (sections.isEmpty()) {
        EmptyPlaceholder(
            icon =
                if (filtered) {
                    R.drawable.search
                } else if (inProgress) {
                    R.drawable.download
                } else {
                    R.drawable.offline
                },
            text =
                stringResource(
                    if (filtered) {
                        R.string.no_matching_downloads
                    } else if (inProgress) {
                        R.string.no_downloads_in_progress
                    } else {
                        R.string.no_downloads
                    },
                ),
            modifier = Modifier.padding(contentPadding),
        )
        return
    }

    val layoutDirection = LocalLayoutDirection.current
    val playerPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding =
            PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection) + 16.dp,
                top = contentPadding.calculateTopPadding() + 16.dp,
                end = contentPadding.calculateEndPadding(layoutDirection) + 16.dp,
                bottom = playerPadding.calculateBottomPadding() + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        sections.forEach { section ->
            item(
                key = "header:${section.mediaType}",
                contentType = CONTENT_TYPE_SECTION_HEADER,
            ) {
                val pauseAction = remember(section, onPauseSection) { { onPauseSection(section) } }
                val resumeAction = remember(section, onResumeSection) { { onResumeSection(section) } }
                val removeAction =
                    remember(section, inProgress, onRemoveSection, onRequestRemoveSection) {
                        {
                            if (inProgress) {
                                onRemoveSection(section)
                            } else {
                                onRequestRemoveSection(section)
                            }
                        }
                    }
                DownloadSectionHeader(
                    section = section,
                    inProgress = inProgress,
                    onPause = pauseAction,
                    onResume = resumeAction,
                    onRemove = removeAction,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                )
            }
            items(
                items = section.entries,
                key = DownloadEntryUiModel::id,
                contentType = { CONTENT_TYPE_DOWNLOAD_ENTRY },
            ) { entry ->
                val openAction = remember(entry, onOpenEntry) { { onOpenEntry(entry) } }
                val pauseAction = remember(entry, onPauseEntry) { { onPauseEntry(entry) } }
                val resumeAction = remember(entry, onResumeEntry) { { onResumeEntry(entry) } }
                val removeAction =
                    remember(entry, inProgress, onRemoveEntry, onRequestRemoveEntry) {
                        {
                            if (inProgress) {
                                onRemoveEntry(entry)
                            } else {
                                onRequestRemoveEntry(entry)
                            }
                        }
                    }
                val isExpanded = entry.id in expandedItemIds
                val toggleExpand = {
                    expandedItemIds = if (isExpanded) {
                        expandedItemIds - entry.id
                    } else {
                        expandedItemIds + entry.id
                    }
                }
                DownloadEntry(
                    entry = entry,
                    inProgress = inProgress,
                    showAuditBadges = showAuditBadges,
                    onOpen = openAction,
                    onInspect = remember(entry, onInspectEntry) { { onInspectEntry(entry) } },
                    onPause = pauseAction,
                    onResume = resumeAction,
                    onRemove = removeAction,
                    isExpanded = isExpanded,
                    onExpandToggle = toggleExpand,
                    onInspectChild = onInspectEntry,
                    onRemoveChild = if (inProgress) onRemoveEntry else onRequestRemoveEntry,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 840.dp).animateItem(),
                )
            }
            item(
                key = "spacer:${section.mediaType}",
                contentType = CONTENT_TYPE_SECTION_SPACER,
            ) {
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun DownloadSectionHeader(
    section: DownloadSectionUiModel,
    inProgress: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = stringResource(section.mediaType.titleRes()),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            supportingContent = {
                Text(
                    text =
                        if (inProgress) {
                            stringResource(
                                R.string.download_progress_summary,
                                section.percent,
                                formatFileSize(section.speedBytesPerSecond),
                            )
                        } else {
                            section.countText()
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingContent = {
                Surface(
                    modifier = Modifier.size(52.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.primary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(section.mediaType.iconRes()),
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            },
            trailingContent = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (inProgress) {
                        PrimaryFilledIconButton(
                            icon = if (section.paused) R.drawable.play else R.drawable.pause,
                            contentDescription =
                                stringResource(
                                    if (section.paused) R.string.resume_download else R.string.pause_download,
                                ),
                            onClick = if (section.paused) onResume else onPause,
                        )
                    }
                    PrimaryFilledIconButton(
                        icon = if (inProgress) R.drawable.close else R.drawable.delete,
                        contentDescription =
                            stringResource(if (inProgress) android.R.string.cancel else R.string.remove_download),
                        onClick = onRemove,
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        )
    }
}

@Composable
private fun DownloadEntry(
    entry: DownloadEntryUiModel,
    inProgress: Boolean,
    showAuditBadges: Boolean,
    onOpen: () -> Unit,
    onInspect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    isExpanded: Boolean = false,
    onExpandToggle: () -> Unit = {},
    onInspectChild: (DownloadEntryUiModel) -> Unit = {},
    onRemoveChild: (DownloadEntryUiModel) -> Unit = {},
) {
    Card(
        onClick = if (inProgress || entry.children.isEmpty()) onOpen else onExpandToggle,
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entry.supportingText?.let { supportingText ->
                        Text(
                            text = supportingText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (inProgress) {
                        if (entry.failed) {
                            Text(
                                text = stringResource(R.string.download_failed_state),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.download_progress_percent, entry.percent),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                text = stringResource(R.string.download_speed, formatFileSize(entry.speedBytesPerSecond)),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        LinearWavyProgressIndicator(
                            progress = { entry.progress },
                            modifier = Modifier.fillMaxWidth(),
                            amplitude = { if (entry.paused) 0f else 1f },
                        )
                    } else if (entry.destinationRoute != null || entry.totalCount > 1) {
                        Text(
                            text = pluralStringResource(R.plurals.n_song, entry.totalCount, entry.totalCount),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else if (showAuditBadges && entry.children.isEmpty()) {
                        entry.auditBadge?.let { badge ->
                            AuditBadgePill(
                                badge = badge,
                                onClick = onInspect,
                            )
                        }
                    }
                }
            },
            leadingContent = {
                AsyncImage(
                    model = entry.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = painterResource(entry.placeholderIcon()),
                    error = painterResource(entry.placeholderIcon()),
                    modifier = Modifier.size(64.dp).clip(MaterialTheme.shapes.medium),
                )
            },
            trailingContent = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!inProgress) {
                        if (entry.children.isNotEmpty()) {
                            IconButton(onClick = onExpandToggle) {
                                Icon(
                                    painter = painterResource(
                                        if (isExpanded) R.drawable.expand_less else R.drawable.expand_more
                                    ),
                                    contentDescription = null,
                                )
                            }
                        } else {
                            IconButton(onClick = onInspect) {
                                Icon(
                                    painter = painterResource(R.drawable.graphic_eq),
                                    contentDescription = stringResource(R.string.track_audit_inspect_action),
                                )
                            }
                        }
                        entry.durationSeconds?.let { durationSeconds ->
                            Surface(
                                shape = MaterialTheme.shapes.extraLarge,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Text(
                                    text = makeTimeString(durationSeconds * 1_000L),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    } else {
                        PrimaryFilledIconButton(
                            icon = if (entry.paused) R.drawable.play else R.drawable.pause,
                            contentDescription =
                                stringResource(
                                    if (entry.paused) R.string.resume_download else R.string.pause_download,
                                ),
                            onClick = if (entry.paused) onResume else onPause,
                        )
                    }
                    PrimaryFilledIconButton(
                        icon = if (inProgress) R.drawable.close else R.drawable.delete,
                        contentDescription =
                            stringResource(if (inProgress) android.R.string.cancel else R.string.remove_download),
                        onClick = onRemove,
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        )
        if (isExpanded && entry.children.isNotEmpty()) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                entry.children.forEach { child ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = child.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = if (child.supportingText != null || (showAuditBadges && child.auditBadge != null)) {
                            {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    child.supportingText?.let { supportingText ->
                                        Text(
                                            text = supportingText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (showAuditBadges) {
                                        child.auditBadge?.let { badge ->
                                            AuditBadgePill(
                                                badge = badge,
                                                onClick = { onInspectChild(child) },
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            null
                        },
                        leadingContent = {
                            AsyncImage(
                                model = child.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).clip(MaterialTheme.shapes.small),
                            )
                        },
                        trailingContent = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                child.durationSeconds?.let { durationSeconds ->
                                    Text(
                                        text = makeTimeString(durationSeconds * 1_000L),
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(end = 4.dp),
                                    )
                                }
                                if (!inProgress) {
                                    IconButton(onClick = { onInspectChild(child) }) {
                                        Icon(
                                            painter = painterResource(R.drawable.graphic_eq),
                                            contentDescription = stringResource(R.string.track_audit_inspect_action),
                                        )
                                    }
                                }
                                PrimaryFilledIconButton(
                                    icon = R.drawable.delete,
                                    contentDescription = stringResource(R.string.remove_download),
                                    onClick = { onRemoveChild(child) },
                                )
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryFilledIconButton(
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
) {
    FilledIconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        colors =
            IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun DownloadSectionUiModel.countText(): String =
    when (mediaType) {
        DownloadMediaType.PLAYLIST -> pluralStringResource(R.plurals.n_playlist, entries.size, entries.size)
        DownloadMediaType.ALBUM -> pluralStringResource(R.plurals.n_album, entries.size, entries.size)
        DownloadMediaType.SONG -> pluralStringResource(R.plurals.n_song, entries.size, entries.size)
    }

private fun DownloadMediaType.titleRes(): Int =
    when (this) {
        DownloadMediaType.PLAYLIST -> R.string.playlists
        DownloadMediaType.ALBUM -> R.string.albums
        DownloadMediaType.SONG -> R.string.songs
    }

private fun DownloadMediaType.iconRes(): Int =
    when (this) {
        DownloadMediaType.PLAYLIST -> R.drawable.queue_music
        DownloadMediaType.ALBUM -> R.drawable.album
        DownloadMediaType.SONG -> R.drawable.music_note
    }

private fun DownloadEntryUiModel.placeholderIcon(): Int =
    when {
        destinationRoute?.startsWith("album/") == true -> R.drawable.album
        destinationRoute != null -> R.drawable.queue_music
        else -> R.drawable.music_note
    }

private fun DownloadLibraryScreenState.selectedTab(): DownloadLibraryTab =
    when (this) {
        is DownloadLibraryScreenState.Loading -> selectedTab
        is DownloadLibraryScreenState.Success -> selectedTab
        is DownloadLibraryScreenState.Empty -> selectedTab
        is DownloadLibraryScreenState.Error -> selectedTab
    }

private fun DownloadLibraryScreenState.query(): String =
    when (this) {
        is DownloadLibraryScreenState.Loading -> query
        is DownloadLibraryScreenState.Success -> query
        is DownloadLibraryScreenState.Empty -> query
        is DownloadLibraryScreenState.Error -> query
    }

private fun DownloadLibraryScreenState.isSearchActive(): Boolean =
    when (this) {
        is DownloadLibraryScreenState.Loading -> isSearchActive
        is DownloadLibraryScreenState.Success -> isSearchActive
        is DownloadLibraryScreenState.Empty -> isSearchActive
        is DownloadLibraryScreenState.Error -> isSearchActive
    }

private fun DownloadRemovalConfirmation.confirmationMessageRes(): Int =
    when (this) {
        is DownloadRemovalConfirmation.Entry -> R.string.remove_download_confirm
        is DownloadRemovalConfirmation.Section -> R.string.remove_download_section_confirm
    }

private const val CONTENT_TYPE_SECTION_HEADER = "download_section_header"
private const val CONTENT_TYPE_DOWNLOAD_ENTRY = "download_entry"
private const val CONTENT_TYPE_SECTION_SPACER = "download_section_spacer"

@Composable
private fun DownloadAuditControls(
    filter: DownloadAuditFilter,
    onFilter: (DownloadAuditFilter) -> Unit,
    scan: AuditScanState,
    offlineBatchAuditState: OfflineBatchAuditUiState,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onAuditOfflineLibrary: () -> Unit,
    onCancelOfflineBatchAudit: () -> Unit,
    onShowOfflineBatchSummary: () -> Unit,
) {
    val running = scan.phase == AuditScanPhase.Running
    val batchRunning = offlineBatchAuditState.running
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DownloadAuditFilter.entries.forEach { option ->
                val label = when (option) {
                    DownloadAuditFilter.All -> R.string.wave5_audit_all
                    DownloadAuditFilter.Verified -> R.string.wave5_audit_verified
                    DownloadAuditFilter.Suspected -> R.string.wave5_audit_suspected
                    DownloadAuditFilter.Lossy -> return@forEach
                }
                FilterChip(selected = option == filter, onClick = { onFilter(option) }, label = { Text(stringResource(label)) })
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val label = when (scan.phase) {
                AuditScanPhase.Idle -> null
                AuditScanPhase.Running -> R.string.wave5_audit_progress
                AuditScanPhase.Finished -> R.string.wave5_audit_finished
                AuditScanPhase.Cancelled -> R.string.wave5_audit_cancelled
            }
            if (label != null) {
                Surface(
                    modifier = Modifier.weight(1f, fill = false),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        if (scan.upgrading) "Hi-Res · ${scan.phase} · ${scan.completed - scan.failed}/${scan.total} upgraded · ${scan.failed} skipped"
                        else stringResource(label, scan.completed, scan.total, scan.failed),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            TextButton(onClick = if (running) onCancel else onScan) {
                Text(stringResource(if (running) R.string.wave5_audit_cancel else R.string.wave5_audit_scan))
            }
        }
        if (running && scan.total > 0) {
            LinearProgressIndicator(progress = { scan.completed.toFloat() / scan.total }, modifier = Modifier.fillMaxWidth())
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(
                enabled = !running,
                onClick = if (batchRunning) onCancelOfflineBatchAudit else onAuditOfflineLibrary,
            ) {
                Text(
                    stringResource(
                        if (batchRunning) R.string.wave13_batch_audit_cancel else R.string.wave13_batch_audit_action,
                    ),
                )
            }
            if (batchRunning && offlineBatchAuditState.progress.total > 0) {
                Surface(
                    modifier = Modifier.weight(1f, fill = false),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = stringResource(
                            R.string.wave13_batch_audit_progress,
                            offlineBatchAuditState.progress.completed,
                            offlineBatchAuditState.progress.total,
                        ),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            } else {
                val summary = offlineBatchAuditState.summary
                if (summary != null) {
                    TextButton(onClick = onShowOfflineBatchSummary) {
                        Text(
                            stringResource(
                                R.string.wave13_batch_audit_summary_btn,
                                summary.counts.flaggedCount,
                            ),
                        )
                    }
                }
            }
        }
        if (batchRunning && offlineBatchAuditState.progress.total > 0) {
            LinearProgressIndicator(
                progress = {
                    offlineBatchAuditState.progress.completed.toFloat() / offlineBatchAuditState.progress.total
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun OfflineLibraryBatchAuditSummarySheet(
    summary: OfflineLibraryBatchAuditSummary,
    onInspectTrack: (BatchTrackAuditResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.wave13_batch_audit_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (summary.counts.total == 0) {
                Text(
                    text = stringResource(R.string.wave13_batch_audit_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.wave13_batch_audit_sheet_subtitle,
                        summary.counts.total,
                        summary.counts.flaggedCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                BatchAuditCountsGrid(counts = summary.counts)
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.wave13_batch_audit_flagged_header, summary.flaggedTracks.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (summary.flaggedTracks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.wave13_batch_audit_no_flagged),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = summary.flaggedTracks,
                            key = { "${it.downloadId}:${it.songId}" },
                        ) { track ->
                            FlaggedBatchTrackCard(
                                track = track,
                                onClick = { onInspectTrack(track) },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.wave13_batch_audit_close))
                }
            }
        }
    }
}

@Composable
private fun BatchAuditCountsGrid(counts: BatchAuditCounts) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BatchCountStatCard(
                label = stringResource(R.string.wave13_batch_audit_genuine_hires),
                count = counts.genuineHiRes,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            BatchCountStatCard(
                label = stringResource(R.string.wave13_batch_audit_genuine_cd),
                count = counts.genuineCd,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BatchCountStatCard(
                label = stringResource(R.string.wave13_batch_audit_high_quality_lossy),
                count = counts.highQualityLossy,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            BatchCountStatCard(
                label = stringResource(R.string.wave13_batch_audit_upscaled_lossy),
                count = counts.upscaledLossy,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BatchCountStatCard(
                label = stringResource(R.string.wave13_batch_audit_transcoded),
                count = counts.transcoded,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            BatchCountStatCard(
                label = stringResource(R.string.wave13_batch_audit_errors),
                count = counts.errors,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BatchCountStatCard(
    label: String,
    count: Int,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun FlaggedBatchTrackCard(
    track: BatchTrackAuditResult,
    onClick: () -> Unit,
) {
    val verdictLabel = when (track.verdict) {
        BatchAuditVerdict.UPSCALED_LOSSY -> stringResource(R.string.wave13_batch_audit_upscaled_lossy)
        BatchAuditVerdict.TRANSCODED -> stringResource(R.string.wave13_batch_audit_transcoded)
        BatchAuditVerdict.ERROR -> stringResource(R.string.wave13_batch_audit_errors)
        BatchAuditVerdict.GENUINE_HI_RES -> stringResource(R.string.wave13_batch_audit_genuine_hires)
        BatchAuditVerdict.GENUINE_CD -> stringResource(R.string.wave13_batch_audit_genuine_cd)
        BatchAuditVerdict.HIGH_QUALITY_LOSSY -> stringResource(R.string.wave13_batch_audit_high_quality_lossy)
    }
    val detailText = track.errorMessage
        ?: track.reason
        ?: listOfNotNull(
            track.codec?.takeIf { it.isNotBlank() },
            track.sampleRate.takeIf { it > 0 }?.let { "$it Hz" },
            track.cutoffHz.takeIf { it > 0f }?.let { "cutoff ${it.toInt()} Hz" },
        ).joinToString(" · ")

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Text(
                        text = verdictLabel,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            if (track.artist.isNotBlank()) {
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (detailText.isNotBlank()) {
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
