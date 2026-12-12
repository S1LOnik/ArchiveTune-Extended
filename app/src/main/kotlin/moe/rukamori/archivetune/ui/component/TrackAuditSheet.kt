/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.acoustics.AuditBadge
import moe.rukamori.archivetune.acoustics.AuditBadgeFormatter
import moe.rukamori.archivetune.acoustics.AuditBadgeTone
import moe.rukamori.archivetune.acoustics.CoreSpectrogram
import moe.rukamori.archivetune.acoustics.SpectrogramRenderer
import moe.rukamori.archivetune.constants.DownloadSourceConfig
import moe.rukamori.archivetune.db.entities.TrackAuditEntity
import moe.rukamori.archivetune.di.TrackExportEntryPoint
import moe.rukamori.archivetune.downloads.DownloadProviderResolver
import moe.rukamori.archivetune.downloads.TrackExportResult
import moe.rukamori.archivetune.downloads.mediaStoreAudioUri
import moe.rukamori.archivetune.ui.utils.formatFileSize
import moe.rukamori.archivetune.utils.makeTimeString
import timber.log.Timber
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Reusable Track Details & Audio Quality Audit bottom sheet.
 * Can be opened from both the Player overflow menu and DownloadLibraryScreen.
 */
@Composable
fun TrackAuditBottomSheet(
    songId: String,
    songTitle: String? = null,
    artistText: String? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val entryPoint = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            TrackExportEntryPoint::class.java,
        )
    }
    val canonicalSongId = remember(songId) { DownloadSourceConfig.downloadIdToSongId(songId) }
    val auditFlow = remember(entryPoint, canonicalSongId) { entryPoint.database().trackAudit(canonicalSongId) }
    val songFlow = remember(entryPoint, canonicalSongId) { entryPoint.database().song(canonicalSongId) }
    val audit by auditFlow.collectAsStateWithLifecycle(initialValue = null)
    val song by songFlow.collectAsStateWithLifecycle(initialValue = null)
    val badge = remember(audit) { AuditBadgeFormatter.format(audit) }

    val resolvedTitle = songTitle ?: song?.song?.title ?: stringResource(R.string.track_audit_title)
    val resolvedArtist = artistText ?: song?.artists?.joinToString { it.name }?.ifBlank { null }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.track_audit_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = resolvedTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!resolvedArtist.isNullOrBlank()) {
                    Text(
                        text = resolvedArtist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (badge != null) {
                    Spacer(Modifier.height(4.dp))
                    AuditBadgePill(badge = badge)
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    painter = painterResource(R.drawable.close),
                    contentDescription = stringResource(R.string.close),
                )
            }
        }

        TrackAuditPanel(songId = canonicalSongId)
    }
}

/**
 * Standalone Audit tab / embedded panel showing File & Source metadata, Acoustic Audit verdict,
 * interactive 2D Magma Spectrogram (Full 0-Nyquist / Zoom 10-22 kHz), and Export / Re-audit actions.
 */
@Composable
fun TrackAuditPanel(
    songId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entryPoint = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            TrackExportEntryPoint::class.java,
        )
    }
    val trackExportManager = remember(entryPoint) { entryPoint.trackExportManager() }
    val database = remember(entryPoint) { entryPoint.database() }
    val canonicalSongId = remember(songId) { DownloadSourceConfig.downloadIdToSongId(songId) }
    val isLocalFile = remember(canonicalSongId) { mediaStoreAudioUri(canonicalSongId) != null }

    val auditFlow = remember(database, canonicalSongId) { database.trackAudit(canonicalSongId) }
    val audit by auditFlow.collectAsStateWithLifecycle(initialValue = null)

    var isAuditing by remember(canonicalSongId) { mutableStateOf(false) }
    var auditLoadFailed by remember(canonicalSongId) { mutableStateOf(false) }
    var isExporting by remember(canonicalSongId) { mutableStateOf(false) }
    var exportResult by remember(canonicalSongId) { mutableStateOf<TrackExportResult?>(null) }

    var zoomHighBand by remember(canonicalSongId) { mutableStateOf(false) }
    var auditReady by remember(canonicalSongId) { mutableStateOf(false) }
    val audioRevision = audit?.auditedAt
    val exportedUri = audit?.exportedUri
    var isSpectrogramLoading by remember(canonicalSongId, zoomHighBand, audioRevision, exportedUri) { mutableStateOf(true) }
    var spectrogram by remember(canonicalSongId, zoomHighBand, audioRevision, exportedUri) { mutableStateOf<CoreSpectrogram?>(null) }
    var spectrogramBitmap by remember(canonicalSongId, zoomHighBand, audioRevision, exportedUri) { mutableStateOf<ImageBitmap?>(null) }

    suspend fun refreshAudit(forceReaudit: Boolean) {
        isAuditing = true
        auditLoadFailed = false
        try {
            auditLoadFailed = trackExportManager.ensureAudited(canonicalSongId, forceReaudit) == null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Track audit failed")
            auditLoadFailed = true
        } finally {
            isAuditing = false
            auditReady = true
        }
    }

    LaunchedEffect(canonicalSongId) {
        refreshAudit(forceReaudit = false)
    }

    LaunchedEffect(canonicalSongId, zoomHighBand, audioRevision, exportedUri, auditReady) {
        if (!auditReady) return@LaunchedEffect
        isSpectrogramLoading = true
        try {
            val loadedSpec = trackExportManager.loadSpectrogram(
                songId = canonicalSongId,
                zoomHighBand = zoomHighBand,
                width = 520,
                height = 220,
            )
            spectrogramBitmap = withContext(Dispatchers.Default) {
                loadedSpec?.let(SpectrogramRenderer::toImageBitmap)
            }
            spectrogram = loadedSpec
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Spectrogram failed")
        } finally {
            isSpectrogramLoading = false
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (audit?.isDowngraded == true) {
            val currentAudit = audit!!
            val requestedLabel =
                currentAudit.targetQualityCeiling
                    ?.let { DownloadProviderResolver.ceilingLabel(DownloadProviderResolver.parseQualityCeiling(it)) }
                    ?: DownloadProviderResolver.ceilingLabel(moe.rukamori.archivetune.constants.TargetQualityCeiling.HI_RES_24)
            val actualFormat =
                listOfNotNull(
                    currentAudit.codec?.uppercase(Locale.US),
                    currentAudit.container?.uppercase(Locale.US),
                    currentAudit.bitrateKbps?.takeIf { it > 0 }?.let { "${it} kbps" },
                ).joinToString(" · ")
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.error),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.track_audit_downgrade_banner, requestedLabel, actualFormat),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        currentAudit.downgradeReason?.takeIf { it.isNotBlank() }?.let { reason ->
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!isLocalFile) {
                FilledTonalButton(
                    onClick = {
                        if (!isExporting) {
                            scope.launch {
                                isExporting = true
                                try {
                                    exportResult = trackExportManager.exportSongToUserFolder(canonicalSongId)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Timber.w(e, "Track export failed")
                                    exportResult = TrackExportResult(success = false)
                                } finally {
                                    isExporting = false
                                }
                            }
                        }
                    },
                    enabled = !isExporting && !isAuditing,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.snippet_folder),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (isExporting) R.string.track_audit_exporting else R.string.track_audit_export_now),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    if (!isAuditing) {
                        scope.launch {
                            refreshAudit(forceReaudit = true)
                        }
                    }
                },
                enabled = !isAuditing,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.track_audit_reaudit),
                    textAlign = TextAlign.Center,
                )
            }
        }

        exportResult?.let { result ->
            val msg =
                if (result.success) {
                    stringResource(
                        R.string.track_audit_exported_success,
                        result.exportedPath ?: result.exportedUri.orEmpty(),
                    )
                } else {
                    stringResource(
                        R.string.track_audit_export_failed,
                        result.error ?: stringResource(R.string.unknown),
                    )
                }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (result.success) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                contentColor = if (result.success) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }

        if (isAuditing && audit == null) {
            AuditStatusBanner(
                text = stringResource(R.string.track_audit_audit_loading),
                isLoading = true,
            )
        } else if (audit == null && auditLoadFailed) {
            AuditStatusBanner(
                text = stringResource(R.string.track_audit_audit_unavailable),
                isLoading = false,
            )
        }

        audit?.let { currentAudit ->
            FileAndSourceSectionCard(audit = currentAudit)
            AcousticAuditSectionCard(audit = currentAudit)
        }

        SpectrogramCard(
            spectrogram = spectrogram,
            spectrogramBitmap = spectrogramBitmap,
            zoomHighBand = zoomHighBand,
            isLoading = isSpectrogramLoading,
            onToggleZoom = { zoomHighBand = it },
        )
    }
}

@Composable
fun AuditBadgePill(
    badge: AuditBadge,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val (bgColor, fgColor) =
        when (badge.tone) {
            AuditBadgeTone.VERIFIED ->
                MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
            AuditBadgeTone.WARNING ->
                Color(0xFFFFF3CD) to Color(0xFF664D03)
            AuditBadgeTone.LOSSY ->
                MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
            AuditBadgeTone.DOWNGRADED ->
                MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
            AuditBadgeTone.UNKNOWN ->
                MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(8.dp),
            color = bgColor,
            contentColor = fgColor,
            modifier = modifier,
        ) {
            Text(
                text = badge.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    } else {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = bgColor,
            contentColor = fgColor,
            modifier = modifier,
        ) {
            Text(
                text = badge.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun AuditStatusBanner(
    text: String,
    isLoading: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    painter = painterResource(R.drawable.info),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FileAndSourceSectionCard(audit: TrackAuditEntity) {
    val unknownText = stringResource(R.string.unknown)
    val noneText = stringResource(R.string.track_audit_none)
    val containerLabel = formatContainerDisplay(audit.container) ?: unknownText
    val codecLabel = audit.codec?.uppercase(Locale.US) ?: unknownText
    val pcmFormat =
        listOfNotNull(
            audit.bitDepth?.takeIf { it > 0 }?.let { "${it}-bit" },
            AuditBadgeFormatter.formatSampleRateKhz(audit.sampleRate).takeIf { it.isNotBlank() }?.let { "$it kHz" },
        ).joinToString(" / ").ifBlank { unknownText }
    val bitrateLabel = audit.bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" } ?: unknownText
    val fileSizeLabel = audit.fileSizeBytes?.takeIf { it > 0L }?.let { formatFileSize(it) } ?: unknownText
    val localUri = mediaStoreAudioUri(audit.songId)
    val pathLabel =
        audit.exportedPath?.takeIf { it.isNotBlank() }
            ?: audit.exportedUri?.takeIf { it.isNotBlank() }
            ?: localUri?.toString()
            ?: stringResource(R.string.track_audit_path_app_cache)
    val providerLabel =
        if (localUri != null) stringResource(R.string.player_menu_source_local)
        else audit.sourceProvider?.let(::formatProviderDisplay) ?: unknownText
    val ceilingLabel =
        if (localUri != null) noneText
        else audit.targetQualityCeiling
            ?.let { DownloadProviderResolver.ceilingLabel(DownloadProviderResolver.parseQualityCeiling(it)) }
            ?: unknownText
    val integrityLabel =
        audit.integrityStatus?.takeIf { it.isNotBlank() }
            ?: when (audit.isFlacVerified) {
                true -> "Verified"
                false -> "Check failed"
                null -> unknownText
            }
    val lufsAndRg =
        buildList {
            audit.lufs?.let { add(String.format(Locale.US, "%.2f LUFS", it)) }
            audit.replayGainTrackGain?.takeIf { it.isNotBlank() }?.let { add("RG $it") }
        }.joinToString(" · ").ifBlank { noneText }
    val truePeakLabel =
        audit.truePeakDb?.let { String.format(Locale.US, "%.2f dBTP", it) } ?: noneText
    val coverArtLabel =
        if (audit.hasCoverArt && (audit.coverArtWidth ?: 0) > 0 && (audit.coverArtHeight ?: 0) > 0) {
            "${audit.coverArtWidth} × ${audit.coverArtHeight} px"
        } else if (audit.hasCoverArt) {
            "Embedded"
        } else {
            noneText
        }
    val lyricsLabel =
        when {
            audit.hasSyncedLyrics && audit.hasPlainLyrics -> stringResource(R.string.track_audit_lyrics_synced_plain)
            audit.hasSyncedLyrics -> stringResource(R.string.track_audit_lyrics_synced)
            audit.hasPlainLyrics -> stringResource(R.string.track_audit_lyrics_plain)
            else -> noneText
        }
    val isrcLabel = audit.isrc?.takeIf { it.isNotBlank() } ?: noneText

    val rows =
        listOf(
            stringResource(R.string.track_audit_container) to containerLabel,
            stringResource(R.string.track_audit_codec) to codecLabel,
            stringResource(R.string.track_audit_pcm_format) to pcmFormat,
            stringResource(R.string.track_audit_bitrate) to bitrateLabel,
            stringResource(R.string.track_audit_file_size) to fileSizeLabel,
            stringResource(R.string.track_audit_path) to pathLabel,
            stringResource(R.string.track_audit_source_provider) to providerLabel,
            stringResource(R.string.track_audit_quality_ceiling) to ceilingLabel,
            stringResource(R.string.track_audit_integrity) to integrityLabel,
            stringResource(R.string.track_audit_loudness_lufs) to lufsAndRg,
            stringResource(R.string.track_audit_true_peak) to truePeakLabel,
            stringResource(R.string.track_audit_cover_art) to coverArtLabel,
            stringResource(R.string.track_audit_lyrics_status) to lyricsLabel,
            stringResource(R.string.track_audit_isrc) to isrcLabel,
        )

    AuditKeyValueCard(
        title = stringResource(R.string.track_audit_file_source_section),
        rows = rows,
    )
}

@Composable
private fun AcousticAuditSectionCard(audit: TrackAuditEntity) {
    val unknownText = stringResource(R.string.unknown)
    val badge = remember(audit) { AuditBadgeFormatter.format(audit) }
    val verdictLabel =
        when (audit.verdict?.uppercase(Locale.US)) {
            "TRUE_LOSSLESS" -> stringResource(R.string.track_audit_verdict_true_lossless)
            "UPSCALED_LOSSY" -> stringResource(R.string.track_audit_verdict_upscaled_lossy)
            "SUSPECTED_TRANSCODE" -> stringResource(R.string.track_audit_verdict_suspected_transcode)
            "HIGH_QUALITY_LOSSY" -> stringResource(R.string.track_audit_verdict_high_quality_lossy)
            else -> audit.verdict ?: unknownText
        }
    val cutoffLabel =
        audit.cutoffHz?.let { hz ->
            String.format(Locale.US, "%.1f kHz (%.0f Hz)", hz / 1000.0, hz)
        } ?: unknownText
    val rollOffLabel =
        audit.rollOffHz?.let { hz ->
            String.format(Locale.US, "%.1f kHz (%.0f Hz)", hz / 1000.0, hz)
        } ?: unknownText
    val nyquistLabel =
        audit.nyquistHz?.let { hz ->
            String.format(Locale.US, "%.1f kHz (%.0f Hz)", hz / 1000.0, hz)
        } ?: unknownText
    val highBandLabel =
        audit.highBandEnergyRatio?.let { ratio ->
            String.format(Locale.US, "%.4f (%.2f%%)", ratio, ratio * 100.0)
        } ?: unknownText
    val confidenceLabel =
        audit.confidence?.let { conf -> "${(conf * 100.0).roundToInt()}%" } ?: unknownText

    val rows =
        buildList {
            add(stringResource(R.string.track_audit_verdict) to verdictLabel)
            add(stringResource(R.string.track_audit_cutoff_hz) to cutoffLabel)
            add(stringResource(R.string.track_audit_rolloff_hz) to rollOffLabel)
            add(stringResource(R.string.track_audit_nyquist_hz) to nyquistLabel)
            add(stringResource(R.string.track_audit_high_band_ratio) to highBandLabel)
            add(stringResource(R.string.track_audit_confidence) to confidenceLabel)
            audit.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                add(stringResource(R.string.track_audit_reason) to reason)
            }
        }

    AuditKeyValueCard(
        title = stringResource(R.string.track_audit_acoustic_section),
        headerTrailing = {
            if (badge != null) {
                AuditBadgePill(badge = badge)
            }
        },
        rows = rows,
    )
}

@Composable
private fun AuditKeyValueCard(
    title: String,
    rows: List<Pair<String, String>>,
    headerTrailing: (@Composable () -> Unit)? = null,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                headerTrailing?.invoke()
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            rows.forEach { (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(0.42f),
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.58f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SpectrogramCard(
    spectrogram: CoreSpectrogram?,
    spectrogramBitmap: ImageBitmap?,
    zoomHighBand: Boolean,
    isLoading: Boolean,
    onToggleZoom: (Boolean) -> Unit,
) {
    val colorbarBitmap = remember {
        val pixels = SpectrogramRenderer.colorbarArgbPixels(256)
        Bitmap.createBitmap(pixels, 1, 256, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val ticks = remember(spectrogram?.minFreqHz, spectrogram?.maxFreqHz, zoomHighBand) {
        val minF = spectrogram?.minFreqHz ?: if (zoomHighBand) 10_000f else 0f
        val maxF = spectrogram?.maxFreqHz ?: 22_050f
        SpectrogramRenderer.frequencyTicks(minF, maxF, tickCount = 5)
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.track_audit_spectrogram_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = !zoomHighBand,
                    onClick = { onToggleZoom(false) },
                    label = {
                        Text(
                            text = stringResource(R.string.track_audit_spectrogram_full),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
                FilterChip(
                    selected = zoomHighBand,
                    onClick = { onToggleZoom(true) },
                    label = {
                        Text(
                            text = stringResource(R.string.track_audit_spectrogram_zoom),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }

            if (isLoading && spectrogramBitmap == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.track_audit_spectrogram_loading),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
            } else if (spectrogramBitmap == null || spectrogram == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.track_audit_spectrogram_unavailable),
                        modifier = Modifier.padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Left Y-axis kHz tick column
                    Column(
                        modifier = Modifier
                            .width(52.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End,
                    ) {
                        ticks.forEach { (_, label) ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }

                    // 2D Magma Spectrogram Canvas with subtle tick lines
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawImage(
                                image = spectrogramBitmap,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(spectrogramBitmap.width, spectrogramBitmap.height),
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            )
                            val gridColor = Color.White.copy(alpha = 0.16f)
                            drawLine(
                                color = gridColor,
                                start = Offset(size.width / 2f, 0f),
                                end = Offset(size.width / 2f, size.height),
                                strokeWidth = 1f,
                            )
                            ticks.forEach { (fractionFromTop, _) ->
                                val y = fractionFromTop * size.height
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1f,
                                )
                            }
                        }
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                    }

                    // Right dB colorbar scale
                    Column(
                        modifier = Modifier.fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${spectrogram.maxDb.roundToInt()} dB",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Canvas(
                            modifier = Modifier
                                .width(10.dp)
                                .weight(1f)
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        ) {
                            drawImage(
                                image = colorbarBitmap,
                                srcOffset = IntOffset.Zero,
                                srcSize = IntSize(colorbarBitmap.width, colorbarBitmap.height),
                                dstOffset = IntOffset.Zero,
                                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            )
                        }
                        Text(
                            text = "${spectrogram.minDb.roundToInt()} dB",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Bottom time axis footer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 58.dp, end = 44.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "0:00",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = makeTimeString(spectrogram.durationMs / 2L),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = makeTimeString(spectrogram.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatContainerDisplay(raw: String?): String? {
    val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val lower = clean.lowercase(Locale.US)
    return when {
        lower.contains("native") || lower == "flac" -> "Native FLAC"
        lower.contains("fmp4") || lower.contains("dash") -> "fMP4 / DASH"
        lower == "mp4" || lower == "m4a" -> "M4A / MP4"
        lower == "ogg" || lower == "opus" || lower == "webm" -> clean.uppercase(Locale.US)
        else -> clean
    }
}

private fun formatProviderDisplay(raw: String): String =
    when (raw.trim().uppercase(Locale.US)) {
        "QOBUZ" -> "Qobuz"
        "QOBUZ_BACKUP" -> "Qobuz (Backup)"
        "TIDAL" -> "Tidal"
        "DEEZER" -> "Deezer"
        "YOUTUBE_MUSIC" -> "YouTube Music"
        "JIOSAAVN" -> "JioSaavn"
        "SOUNDCLOUD" -> "SoundCloud"
        else -> raw
    }
