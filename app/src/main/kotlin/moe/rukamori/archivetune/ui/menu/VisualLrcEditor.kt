package moe.rukamori.archivetune.ui.menu

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.lyrics.*
import moe.rukamori.archivetune.models.MediaMetadata

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisualLrcEditor(
    song: MediaMetadata,
    raw: String,
    dismiss: () -> Unit,
    save: (String) -> Unit,
) {
    val context = LocalContext.current
    val connection = LocalPlayerConnection.current
    val scope = rememberCoroutineScope()
    val lines = rememberSaveable(song.id, saver = listSaver(
        save = { draft: androidx.compose.runtime.snapshots.SnapshotStateList<LrcLine> ->
            draft.flatMap { listOf(it.time, it.text) }
        },
        restore = { values -> values.chunked(2).map { LrcLine(it[0] as Long, it[1] as String) }.toMutableStateList() },
    )) { lrcDraft(raw).toMutableStateList() }
    var export by rememberSaveable { mutableStateOf("") }
    val writer = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching { checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(export.encodeToByteArray()) } }.isSuccess
            }
            Toast.makeText(context, if (success) "Lyrics exported" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).imePadding().padding(horizontal = 16.dp)) {
            Text("Visual LRC Editor", style = MaterialTheme.typography.headlineSmall)
            Text(song.title, maxLines = 1, style = MaterialTheme.typography.titleMedium)
            Text("Save replaces local lyrics with timed lines only. Word timing and translations are removed. Blank lines are skipped.",
                style = MaterialTheme.typography.bodySmall)
            val enabled = lines.any { it.text.isNotBlank() }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(enabled = enabled, onClick = {
                    export = lines.toLrc()
                    writer.launch("lyrics.lrc")
                }) { Text("Export .lrc") }
                TextButton(enabled = enabled, onClick = {
                    val record = LyricsDbRecord(track = identity(song, song.isrc), lrc = lines.toLrc())
                    try {
                        export = LyricsDbJson.encode(record) + "\n"
                        writer.launch("lyrics.jsonl")
                    } catch (_: IllegalArgumentException) {
                        Toast.makeText(context, "Check track metadata and line times before contributing.", Toast.LENGTH_LONG).show()
                    }
                }) { Text("PR .jsonl") }
                Button(enabled = enabled, onClick = { save(lines.toLrc()) }) { Text("Save") }
            }
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(lines) { index, line ->
                    OutlinedTextField(
                        value = line.text, onValueChange = { lines[index] = line.copy(text = it) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(line.timestamp) },
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton(onClick = { lines[index] = line.nudge(-100) }) { Text("−100 ms") }
                        TextButton(onClick = { lines[index] = line.nudge(100) }) { Text("+100 ms") }
                        TextButton(onClick = {
                            connection?.player?.let { lines[index] = line.copy(time = it.currentPosition.coerceAtLeast(0)) }
                        }, enabled = connection != null) { Text("Set now") }
                        TextButton(onClick = { lines.add(index + 1, LrcLine(line.time, "")) }) { Text("+ Line") }
                    }
                }
            }
        }
    }
}
