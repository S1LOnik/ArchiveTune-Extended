package moe.rukamori.archivetune.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import moe.rukamori.archivetune.LocalDatabase
import moe.rukamori.archivetune.stats.*
import moe.rukamori.archivetune.utils.ComposeToImage
import java.util.Locale

private val weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val months = "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split(" ")
private fun Long.hoursText() = String.format(Locale.US, "%.2f hours", this / 3600000.0)

@Composable
internal fun WrappedCard() {
    val db = LocalDatabase.current
    val flow = remember(db) { db.wrappedPlays().map(::aggregate).flowOn(Dispatchers.Default) }
    val data by flow.collectAsStateWithLifecycle(null)
    val stats = data ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ArchiveTune Wrapped", style = MaterialTheme.typography.headlineSmall)
            Text("All time · ${stats.totalMs.hoursText()}", style = MaterialTheme.typography.titleLarge)
            var group by remember { mutableIntStateOf(0) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Hour", "Day", "Month").forEachIndexed { index, label ->
                    FilterChip(group == index, { group = index }, { Text(label) })
                }
            }
            val values = listOf(stats.hours, stats.weekdays, stats.months)[group]
            val labels = when (group) {
                0 -> List(24) { "$it:00" }
                1 -> weekdays
                else -> months
            }
            val peak = values.max()
            Row(Modifier.fillMaxWidth().height(80.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom) {
                values.forEach { value ->
                    Box(Modifier.weight(1f).fillMaxHeight((value.toFloat() / peak.coerceAtLeast(1)).coerceAtLeast(.02f))
                        .background(if (value == peak) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            RoundedCornerShape(6.dp)))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                labels.forEachIndexed { i, label ->
                    if (group == 1 || i % (labels.size / 6) == 0 || i == labels.lastIndex)
                        Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
            Text("Peak · ${labels[values.indexOf(peak)]} · ${peak.hoursText()}")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((title, names) in listOf("Top artists" to stats.artists, "Top tracks" to stats.tracks)) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        names.forEachIndexed { i, name ->
                            Text("${i+1}. $name", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Button(enabled = !exporting, onClick = {
                exporting = true
                scope.launch {
                    try {
                        val uri = withContext(Dispatchers.IO) {
                            ComposeToImage.saveBitmapAsFile(context, stats.poster(), "ArchiveTune-Wrapped")
                        }
                        val share = Intent(Intent.ACTION_SEND).setType("image/png")
                            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(share, "Share poster"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Toast.makeText(context, "Poster export failed", Toast.LENGTH_SHORT).show()
                    } finally {
                        exporting = false
                    }
                }
            }) { Text("Export Poster (PNG)") }
            HistoryActions()
        }
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Composable
internal fun HistoryActions() {
    val db = LocalDatabase.current
    val resolver = LocalContext.current.contentResolver
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun perform(block: suspend () -> String) {
        busy = true
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "History operation failed. Check the file and try again."
            } finally {
                busy = false
            }
            Toast.makeText(context, result, Toast.LENGTH_LONG).show()
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) perform {
            val backup = db.backupHistory()
            checkNotNull(resolver.openOutputStream(uri)).use { Json.encodeToStream(backup, it) }
            "Saved ${backup.plays.size} listens"
        }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) perform {
            val backup = checkNotNull(resolver.openInputStream(uri)).use { Json.decodeFromStream<HistoryBackup>(it) }
            "Restored ${db.restoreHistory(backup)} new listens"
        }
    }
    Column {
        Text("Listening history · JSON", style = MaterialTheme.typography.labelLarge)
        Row {
            TextButton({ save.launch("archivetune-history.json") }, enabled = !busy) { Text("Back up") }
            TextButton({ open.launch(arrayOf("application/json", "text/plain")) }, enabled = !busy) { Text("Restore") }
        }
        if (busy) LinearProgressIndicator()
    }
}

private fun Wrapped.poster(): Bitmap {
    val bitmap = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 1080f, 1350f, 0xff41246b.toInt(), 0xff10152f.toInt(), Shader.TileMode.CLAMP)
    canvas.drawPaint(paint)
    paint.shader = null
    fun label(value: String, y: Int, size: Int, accent: Boolean = false) {
        paint.color = if (accent) 0xff90ffdb.toInt() else android.graphics.Color.WHITE
        paint.textSize = size.toFloat()
        paint.isFakeBoldText = accent
        val length = paint.breakText(value, true, 880f, null)
        canvas.drawText(if (length == value.length) value else value.take(length) + "…", 80f, y.toFloat(), paint)
    }
    label("ArchiveTune Wrapped", 135, 76, true)
    label("ALL TIME   /   LISTENING TIME", 230, 34)
    label(totalMs.hoursText(), 345, 96, true)
    val peak = hours.max().coerceAtLeast(1)
    hours.forEachIndexed { i, value ->
        val x = 80f + 38 * i
        canvas.drawRoundRect(x, 570f - 155f * value / peak - 5, x + 29, 570f, 12f, 12f, paint)
    }
    label("MIDNIGHT                              NOON                              23:00", 620, 26)
    fun ranking(title: String, names: List<String>, y: Int) {
        label(title, y, 42, true)
        names.forEachIndexed { i, name -> label("0${i+1}     $name", y + 68 * (i+1), 46) }
    }
    ranking("TOP ARTISTS", artists, 720)
    ranking("TOP TRACKS", tracks, 1040)
    return bitmap
}
