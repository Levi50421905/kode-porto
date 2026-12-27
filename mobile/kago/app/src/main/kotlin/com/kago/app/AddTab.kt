package com.kago.app

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kago.core.MediaInfo
import com.kago.core.Protection
import com.kago.core.RangeSupport

@Composable
fun AddTab(viewModel: MainViewModel) {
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
            is AnalysisState.Message -> {
                state.status?.let { Text(it.label, style = MaterialTheme.typography.titleMedium) }
                Text(state.text)
            }
            is AnalysisState.Page -> PageResult(state, viewModel)
            is AnalysisState.Ready -> PlanResult(state, viewModel::download)
        }
    }
}

@Composable
private fun PageResult(page: AnalysisState.Page, viewModel: MainViewModel) {
    if (page.candidates.isEmpty()) {
        Text("Halaman ini tidak mencantumkan media di HTML-nya. Buka di Browser lalu putar videonya.")
    } else {
        Text("Media yang dicantumkan halaman", style = MaterialTheme.typography.titleMedium)
        page.candidates.forEach { url ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    url, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton({ viewModel.analyze(url) }) { Text("Pilih") }
            }
        }
    }
    OutlinedButton({ viewModel.openBrowser(page.url) }) { Text("Buka di Browser") }
}

@Composable
private fun PlanResult(state: AnalysisState.Ready, onDownload: (Quality, String) -> Unit) {
    val plan = state.plan
    var selected by remember(plan) { mutableStateOf(plan.qualities.first()) }
    var permitted by remember(plan) { mutableStateOf(false) }
    var name by remember(plan) { mutableStateOf(state.title) }

    Text(describe(plan.info), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Nama berkas") })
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
    Button({ onDownload(selected, name) }, enabled = permitted) { Text("Unduh") }
}

@Composable
private fun describe(info: MediaInfo): String {
    val context = LocalContext.current
    return listOfNotNull(
        info.container.name,
        info.contentLength?.let { Formatter.formatFileSize(context, it) },
        when {
            info.container.isAdaptive -> "digabung menjadi MP4"
            info.range == RangeSupport.SUPPORTED -> "bisa dilanjutkan bila terputus"
            else -> "server tidak mendukung Range, unduhan terputus akan mengulang transfer"
        },
        "proteksi tidak bisa dipastikan".takeIf { info.protection == Protection.UNKNOWN },
        "koneksi HTTP tanpa enkripsi".takeIf { info.url.startsWith("http://") },
    ).joinToString(" · ")
}
