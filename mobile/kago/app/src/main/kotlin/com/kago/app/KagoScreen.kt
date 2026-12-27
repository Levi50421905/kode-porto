package com.kago.app

import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab as MaterialTab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.offline.Download
import com.kago.core.InputUrl
import com.kago.core.MediaInfo
import com.kago.core.Protection
import com.kago.core.RangeSupport

@Composable
fun KagoScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    val tab by viewModel.tab.collectAsStateWithLifecycle()

    MaterialTheme(colors) {
        Scaffold { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                PrimaryTabRow(tab.ordinal) {
                    Tab.entries.forEach { entry ->
                        MaterialTab(
                            selected = entry == tab,
                            onClick = { viewModel.tab.value = entry },
                            text = { Text(entry.label) },
                        )
                    }
                }
                when (tab) {
                    Tab.ADD -> AddTab(viewModel)
                    Tab.INSPECT -> InspectTab(viewModel)
                    Tab.DOWNLOADS -> DownloadsTab(viewModel)
                }
            }
        }
    }
}

@Composable
private fun AddTab(viewModel: MainViewModel) {
    val input by viewModel.input.collectAsStateWithLifecycle()
    val analysis by viewModel.analysis.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = { viewModel.input.value = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("URL halaman atau media") },
            maxLines = 4,
        )
        Button({ viewModel.analyze(input) }, enabled = input.isNotBlank()) { Text("Periksa") }

        when (val state = analysis) {
            AnalysisState.Idle -> Text("Tempel tautan, atau pakai menu Bagikan dari browser ke Kago.")
            AnalysisState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            is AnalysisState.Message -> Text(state.text)
            is AnalysisState.Page -> PageResult(state, viewModel)
            is AnalysisState.Ready -> PlanResult(state.plan, viewModel::download)
        }
    }
}

@Composable
private fun PageResult(page: AnalysisState.Page, viewModel: MainViewModel) {
    if (page.candidates.isEmpty()) {
        Text("Halaman ini tidak mendeklarasikan media di HTML-nya. Pemutar mungkin dijalankan JavaScript.")
    } else {
        Text("Media yang dideklarasikan halaman", style = MaterialTheme.typography.titleMedium)
        page.candidates.forEach { Candidate(it) { viewModel.analyze(it) } }
    }
    OutlinedButton({ viewModel.openInspector(page.url) }) { Text("Buka di Inspeksi") }
}

@Composable
private fun PlanResult(plan: DownloadPlan, onDownload: (Quality) -> Unit) {
    var selected by remember(plan) { mutableStateOf(plan.qualities.first()) }
    var permitted by remember(plan) { mutableStateOf(false) }

    Text(plan.info.title, style = MaterialTheme.typography.titleMedium)
    Text(describe(plan.info), style = MaterialTheme.typography.bodySmall)
    plan.qualities.forEach { quality ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(quality == selected, role = Role.RadioButton) { selected = quality },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(quality == selected, null)
            Text(quality.label, Modifier.padding(start = 12.dp))
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(permitted, role = Role.Checkbox) { permitted = it },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(permitted, null)
        Text("Saya berhak atau diizinkan mengunduh media ini", Modifier.padding(start = 12.dp))
    }
    Button({ onDownload(selected) }, enabled = permitted) { Text("Unduh") }
}

@Composable
private fun describe(info: MediaInfo): String {
    val context = LocalContext.current
    return listOfNotNull(
        info.container.name,
        info.contentLength?.let { Formatter.formatFileSize(context, it) },
        if (info.container.isAdaptive) null
        else if (info.range == RangeSupport.SUPPORTED) "bisa dilanjutkan bila terputus"
        else "server tidak mendukung Range, unduhan terputus akan mengulang transfer",
        if (info.protection == Protection.UNKNOWN) "proteksi tidak bisa dipastikan" else null,
    ).joinToString(" · ")
}

@Composable
private fun Candidate(url: String, onCheck: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            url, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.MiddleEllipsis,
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onCheck) { Text("Periksa") }
    }
}

@Composable
private fun ColumnScope.InspectTab(viewModel: MainViewModel) {
    val url by viewModel.inspectUrl.collectAsStateWithLifecycle()
    val report by viewModel.inspector.report.collectAsStateWithLifecycle()
    var address by rememberSaveable(url) { mutableStateOf(url) }
    var showLog by rememberSaveable { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    BackHandler(enabled = webView != null) {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else viewModel.tab.value = Tab.ADD
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            address, { address = it }, Modifier.weight(1f),
            singleLine = true, label = { Text("Alamat halaman") },
        )
        Button({
            (InputUrl.parse(address) as? InputUrl.Http)?.let {
                val target = it.url.toString()
                viewModel.inspectUrl.value = target
                webView?.loadUrl(target)
            }
        }) { Text("Buka") }
    }
    AndroidView(
        factory = { context ->
            WebView(context).also { view ->
                viewModel.inspector.attach(view, viewModel::analyze)
                if (url.isNotEmpty()) view.loadUrl(url)
                webView = view
            }
        },
        modifier = Modifier.fillMaxWidth().weight(1f),
        onRelease = {
            webView = null
            it.destroy()
        },
    )
    Column(
        Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(summary(report), style = MaterialTheme.typography.bodyMedium)
        report.candidates.forEach { Candidate(it) { viewModel.analyze(it) } }
        if (report.requests.isNotEmpty()) {
            TextButton({ showLog = !showLog }) {
                Text(if (showLog) "Sembunyikan request" else "Lihat ${report.requests.size} request")
            }
        }
        if (showLog) {
            report.requests.asReversed().forEach { request ->
                Text(
                    "${request.kind} ${request.method} ${request.url}",
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                )
                request.headers.forEach { (name, value) ->
                    Text(
                        "$name: $value", Modifier.padding(start = 12.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun summary(report: PageReport): String = listOfNotNull(
    "Halaman memakai DRM/enkripsi; media terenkripsi tidak akan diunduh.".takeIf { report.encrypted },
    "Pemutar memakai MediaSource; sumber aslinya ada di manifest.".takeIf { report.usesMediaSource },
    "Codec: ${report.codecs.joinToString()}".takeIf { report.codecs.isNotEmpty() },
    "Ada video Blob yang dibuat di memori halaman; belum bisa disimpan.".takeIf { report.blobFiles.isNotEmpty() },
    "Belum ada media terdeteksi. Putar videonya dulu.".takeIf { report.candidates.isEmpty() },
).joinToString("\n")

@Composable
private fun DownloadsTab(viewModel: MainViewModel) {
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val exports by viewModel.exports.collectAsStateWithLifecycle()
    val parallel by viewModel.parallel.collectAsStateWithLifecycle()
    var waitingId by rememberSaveable { mutableStateOf<String?>(null) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder: Uri? ->
        if (folder != null) {
            viewModel.setExportFolder(folder)
            downloads.firstOrNull { it.id == waitingId }?.let { viewModel.export(it, folder) }
        }
        waitingId = null
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unduhan bersamaan: $parallel", Modifier.weight(1f))
                TextButton({ viewModel.setParallel(parallel - 1) }, enabled = parallel > 1) { Text("Kurangi") }
                TextButton({ viewModel.setParallel(parallel + 1) }, enabled = parallel < 5) { Text("Tambah") }
            }
            TextButton({ pickFolder.launch(null) }) { Text("Ganti folder simpan") }
        }
        if (downloads.isEmpty()) item { Text("Belum ada unduhan.") }
        items(downloads, key = { it.id }) { item ->
            DownloadCard(item, exports[item.id], viewModel) {
                val folder = viewModel.exportFolder()
                if (folder != null) {
                    viewModel.export(item, folder)
                } else {
                    waitingId = item.id
                    pickFolder.launch(null)
                }
            }
        }
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    export: ExportState?,
    viewModel: MainViewModel,
    onExport: () -> Unit,
) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.meta.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Text(
                listOfNotNull(
                    item.meta.quality,
                    stateLabel(item.state),
                    item.percent?.let { "${it.toInt()}%" }.takeIf { item.state != Download.STATE_COMPLETED },
                    Formatter.formatFileSize(context, item.bytes),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
            if (item.state == Download.STATE_DOWNLOADING) {
                val percent = item.percent
                if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
            }
            when (export) {
                is ExportState.Running -> Text("Menyimpan ${export.percent?.let { "$it%" } ?: "…"}")
                ExportState.Done -> Text("Tersimpan di folder pilihan")
                is ExportState.Failed -> Text(export.message, color = MaterialTheme.colorScheme.error)
                null -> Unit
            }
            Row {
                when (item.state) {
                    Download.STATE_QUEUED, Download.STATE_DOWNLOADING, Download.STATE_RESTARTING ->
                        TextButton({ viewModel.pause(item) }) { Text("Jeda") }
                    Download.STATE_STOPPED -> TextButton({ viewModel.resume(item) }) { Text("Lanjutkan") }
                    Download.STATE_FAILED -> TextButton({ viewModel.retry(item) }) { Text("Coba lagi") }
                    Download.STATE_COMPLETED ->
                        TextButton(onExport, enabled = export !is ExportState.Running) { Text("Simpan ke folder") }
                }
                TextButton({ viewModel.remove(item) }, enabled = export !is ExportState.Running) { Text("Hapus") }
            }
        }
    }
}

private fun stateLabel(state: Int): String = when (state) {
    Download.STATE_QUEUED -> "Mengantre"
    Download.STATE_STOPPED -> "Dijeda"
    Download.STATE_DOWNLOADING -> "Mengunduh"
    Download.STATE_COMPLETED -> "Selesai"
    Download.STATE_FAILED -> "Gagal"
    Download.STATE_REMOVING -> "Menghapus"
    Download.STATE_RESTARTING -> "Mengulang"
    else -> "Tidak diketahui"
}
