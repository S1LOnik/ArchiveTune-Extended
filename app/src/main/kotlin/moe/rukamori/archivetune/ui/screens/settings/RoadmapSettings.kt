/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.DEFAULT_GITHUB_LYRICS_ENABLED
import moe.rukamori.archivetune.constants.GithubLyricsEnabledKey
import moe.rukamori.archivetune.constants.GithubLyricsRepositoryKey
import moe.rukamori.archivetune.constants.SmartDjPreAnalysisKey
import moe.rukamori.archivetune.lyrics.DEFAULT_LYRICS_REPOSITORY
import moe.rukamori.archivetune.lyrics.GitHubLyricsProvider
import moe.rukamori.archivetune.lyrics.validLyricsRepository
import moe.rukamori.archivetune.playback.automix.SmartDjAnalysisPhase
import moe.rukamori.archivetune.playback.automix.SmartDjPreAnalysis
import moe.rukamori.archivetune.ui.component.EditTextPreference
import moe.rukamori.archivetune.ui.component.PreferenceEntry
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.utils.rememberPreference
import javax.inject.Inject

@HiltViewModel
internal class RoadmapSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lyrics: GitHubLyricsProvider,
    smartDj: SmartDjPreAnalysis,
) : ViewModel() {
    val smartDjStatus = smartDj.status
    private val transferState = MutableStateFlow<Transfer?>(null)
    val transfer = transferState.asStateFlow()

    fun transfer(uri: Uri, importing: Boolean) {
        if (transferState.value?.busy == true) return
        transferState.value = Transfer(importing, busy = true)
        viewModelScope.launch {
            val count = try {
                withContext(Dispatchers.IO) {
                    if (importing) {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { lyrics.import(it) }
                    } else {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { lyrics.export(it) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            transferState.value = Transfer(importing, count = count)
        }
    }

    data class Transfer(val importing: Boolean, val busy: Boolean = false, val count: Int? = null)
}

@Composable
internal fun GithubLyricsPreferences(viewModel: RoadmapSettingsViewModel = hiltViewModel()) {
    val (enabled, setEnabled) = rememberPreference(GithubLyricsEnabledKey, defaultValue = DEFAULT_GITHUB_LYRICS_ENABLED)
    val (repository, setRepository) = rememberPreference(GithubLyricsRepositoryKey, defaultValue = DEFAULT_LYRICS_REPOSITORY)
    val transfer by viewModel.transfer.collectAsStateWithLifecycle()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.transfer(it, importing = true) }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        uri?.let { viewModel.transfer(it, importing = false) }
    }

    PreferenceGroup(title = stringResource(R.string.wave5_lyrics_group)) {
        item {
            SwitchPreference(
                title = { Text(stringResource(R.string.wave5_github_lyrics)) },
                description = stringResource(R.string.wave5_github_lyrics_description),
                checked = enabled,
                onCheckedChange = setEnabled,
            )
        }
        item {
            EditTextPreference(
                title = { Text(stringResource(R.string.wave5_github_repository)) },
                value = repository,
                onValueChange = { setRepository(it.trim()) },
                isInputValid = { validLyricsRepository(it.trim()) },
            )
        }
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.wave5_lyrics_import)) },
                description = lyricsTransferDescription(transfer?.takeIf { it.importing }),
                isEnabled = transfer?.busy != true,
                onClick = { open.launch(arrayOf("*/*")) },
            )
        }
        item {
            PreferenceEntry(
                title = { Text(stringResource(R.string.wave5_lyrics_export)) },
                description = lyricsTransferDescription(transfer?.takeUnless { it.importing }),
                isEnabled = transfer?.busy != true,
                onClick = { create.launch("archivetune-lyrics.jsonl") },
            )
        }
    }
}

@Composable
private fun lyricsTransferDescription(transfer: RoadmapSettingsViewModel.Transfer?): String = when {
    transfer == null -> stringResource(R.string.wave5_lyrics_jsonl)
    transfer.busy -> stringResource(if (transfer.importing) R.string.wave5_lyrics_importing else R.string.wave5_lyrics_exporting)
    transfer.count == null -> stringResource(if (transfer.importing) R.string.wave5_lyrics_import_failed else R.string.wave5_lyrics_export_failed)
    else -> stringResource(
        if (transfer.importing) R.string.wave5_lyrics_imported else R.string.wave5_lyrics_exported,
        transfer.count,
    )
}

@Composable
internal fun SmartDjPreAnalysisPreference(viewModel: RoadmapSettingsViewModel = hiltViewModel()) {
    val (enabled, setEnabled) = rememberPreference(SmartDjPreAnalysisKey, defaultValue = false)
    val status by viewModel.smartDjStatus.collectAsStateWithLifecycle()
    val description = when (if (enabled) status.phase else SmartDjAnalysisPhase.Off) {
        SmartDjAnalysisPhase.Off -> stringResource(R.string.wave5_smart_dj_description)
        SmartDjAnalysisPhase.Idle -> stringResource(R.string.wave5_smart_dj_idle)
        SmartDjAnalysisPhase.Waiting -> stringResource(R.string.wave5_smart_dj_waiting)
        SmartDjAnalysisPhase.Playback -> stringResource(R.string.wave5_smart_dj_playback)
        SmartDjAnalysisPhase.Battery -> stringResource(R.string.wave5_smart_dj_battery)
        SmartDjAnalysisPhase.Running -> stringResource(R.string.wave5_smart_dj_running, status.completed, status.total)
        SmartDjAnalysisPhase.Finished -> if (status.total == 0) {
            stringResource(R.string.wave5_smart_dj_current)
        } else {
            stringResource(R.string.wave5_smart_dj_finished, status.completed, status.total)
        }
    }
    SwitchPreference(
        title = { Text(stringResource(R.string.wave5_smart_dj)) },
        description = description,
        checked = enabled,
        onCheckedChange = setEnabled,
    )
}
