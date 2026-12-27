package com.kago.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download

@Composable
fun DownloadsTab(viewModel: MainViewModel) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val saves by viewModel.saves.collectAsStateWithLifecycle()
    val waiting by viewModel.waitingForNetwork.collectAsStateWithLifecycle()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { DownloadSettings(viewModel) }
        if (waiting && downloads.any { it.state == Download.STATE_QUEUED }) {
            item { Text("Menunggu koneksi internet. Unduhan lanjut otomatis setelah tersambung.") }
        }
        if (downloads.isEmpty() && history.isEmpty()) item { Text("Belum ada unduhan.") }
        items(downloads, key = { "d:${it.id}" }) { DownloadCard(it, saves[it.id], viewModel) }
        if (history.isNotEmpty()) {
            item { Text("Tersimpan", style = MaterialTheme.typography.titleMedium) }
            items(history, key = { "h:${it.id}" }) { SavedCard(it) { viewModel.forget(it) } }
        }
    }
}

@Composable
private fun DownloadSettings(viewModel: MainViewModel) {
    val parallel by viewModel.parallel.collectAsStateWithLifecycle()
    val folder by viewModel.exportFolder.collectAsStateWithLifecycle()
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) viewModel.setExportFolder(it)
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Unduhan bersamaan: $parallel", Modifier.weight(1f))
            TextButton({ viewModel.setParallel(parallel - 1) }, enabled = parallel > 1) { Text("Kurangi") }
            TextButton({ viewModel.setParallel(parallel + 1) }, enabled = parallel < 5) { Text("Tambah") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Simpan ke: ${folderName(folder)}", Modifier.weight(1f))
            if (folder != null) TextButton({ viewModel.setExportFolder(null) }) { Text("Reset") }
            TextButton({ pickFolder.launch(null) }) { Text("Ganti") }
        }
    }
}

private fun folderName(folder: Uri?): String =
    folder?.let { DocumentsContract.getTreeDocumentId(it).substringAfter(':').ifEmpty { "Folder pilihan" } }
        ?: "Download/Kago"

@Composable
private fun DownloadCard(item: DownloadItem, save: SaveState?, viewModel: MainViewModel) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.meta.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Text(
                listOf(item.meta.container.name, item.meta.quality, Formatter.formatFileSize(context, item.bytes))
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            val percent = when (save) {
                is SaveState.Running -> save.percent?.toFloat()
                else -> item.percent
            }
            val active = save is SaveState.Running || item.state == Download.STATE_DOWNLOADING
            Text(
                (if (save is SaveState.Running) "Menyimpan" else stateLabel(item.state)) +
                    if (active && percent != null) " ${percent.toInt()}%" else ""
            )
            if (active) {
                if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
            }
            (item.error ?: (save as? SaveState.Failed)?.message)?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Row {
                when (item.state) {
                    Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING ->
                        TextButton({ viewModel.pause(item) }) { Text("Jeda") }
                    Download.STATE_STOPPED -> TextButton({ viewModel.resume(item) }) { Text("Lanjutkan") }
                    Download.STATE_FAILED -> TextButton({ viewModel.retry(item) }) { Text("Coba lagi") }
                    Download.STATE_COMPLETED ->
                        if (save is SaveState.Failed) {
                            TextButton({ viewModel.retrySave(item) }) { Text("Coba simpan lagi") }
                        }
                }
                TextButton({ viewModel.cancel(item) }) { Text("Batalkan") }
            }
        }
    }
}

@Composable
private fun SavedCard(file: SavedFile, onForget: () -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(file.name, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Text(
                "${file.detail} · ${Formatter.formatFileSize(context, file.size)}",
                style = MaterialTheme.typography.bodySmall,
            )
            Row {
                TextButton({ open(context, file) }) { Text("Buka") }
                TextButton(onForget) { Text("Hapus dari daftar") }
            }
        }
    }
}

private fun open(context: Context, file: SavedFile) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "Tidak ada aplikasi untuk memutar berkas ini", Toast.LENGTH_LONG).show()
    }
}

private fun stateLabel(state: Int): String = when (state) {
    Download.STATE_QUEUED -> "Mengantre"
    Download.STATE_STOPPED -> "Dijeda"
    Download.STATE_DOWNLOADING -> "Mengunduh"
    Download.STATE_COMPLETED -> "Selesai diunduh"
    Download.STATE_FAILED -> "Gagal"
    Download.STATE_REMOVING -> "Menghapus"
    Download.STATE_RESTARTING -> "Mengulang"
    else -> "Tidak diketahui"
}
