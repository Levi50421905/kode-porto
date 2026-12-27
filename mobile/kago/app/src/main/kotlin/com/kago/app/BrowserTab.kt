package com.kago.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kago.core.InputUrl
import com.kago.core.ObservedRequest
import com.kago.core.PageMedia

@Composable
fun ColumnScope.BrowserTab(viewModel: MainViewModel) {
    val controller = viewModel.browser
    val state by controller.state.collectAsStateWithLifecycle()
    val report by viewModel.inspector.report.collectAsStateWithLifecycle()

    BackHandler { if (!controller.back()) viewModel.tab.value = Tab.ADD }
    AddressBar(state, controller)
    state.progress?.let { LinearProgressIndicator({ it / 100f }, Modifier.fillMaxWidth()) }
    state.notice?.let { NoticeBar(it, state.url, controller) }
    Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
        key(state.generation) {
            AndroidView(
                factory = { controller.view(it) },
                modifier = Modifier.fillMaxSize(),
                onRelease = { controller.detach() },
            )
        }
        val error = state.error
        when {
            error != null -> Overlay(error) { Button({ controller.reload() }) { Text("Coba lagi") } }
            state.url.isEmpty() -> Overlay("Ketik alamat halaman, lalu putar videonya untuk mendeteksi media.")
        }
    }
    MediaPanel(report, viewModel::analyzeFromPage)
}

@Composable
private fun AddressBar(state: BrowserState, controller: BrowserController) {
    var address by rememberSaveable(state.url) { mutableStateOf(state.url) }
    var invalid by remember(address) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton({ controller.back() }, enabled = state.canGoBack) {
            Icon(painterResource(R.drawable.ic_back), "Kembali")
        }
        OutlinedTextField(
            address, { address = it }, Modifier.weight(1f),
            singleLine = true,
            isError = invalid,
            placeholder = { Text("Alamat halaman") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = {
                val parsed = InputUrl.parse(address)
                if (parsed is InputUrl.Http) {
                    focus.clearFocus()
                    controller.open(parsed.url.toString())
                } else {
                    invalid = true
                }
            }),
        )
        IconButton({ controller.reload() }, enabled = state.url.isNotEmpty()) {
            Icon(painterResource(R.drawable.ic_reload), "Muat ulang")
        }
    }
}

@Composable
private fun NoticeBar(notice: BrowserNotice, currentUrl: String, controller: BrowserController) {
    val activity = LocalActivity.current
    val text = when (notice) {
        is BrowserNotice.OpenSite -> {
            val host = notice.url.toUri().host ?: notice.url
            if (notice.newWindow) "Jendela baru ke $host ditahan." else "Pengalihan ke $host ditahan."
        }
        is BrowserNotice.OpenApp -> "${currentUrl.toUri().host ?: "Halaman ini"} ingin membuka aplikasi lain."
        is BrowserNotice.Info -> notice.text
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (notice !is BrowserNotice.Info && activity != null) {
                TextButton({ controller.acceptNotice(activity) }) { Text("Buka") }
            }
            TextButton({ controller.dismissNotice() }) { Text("Tutup") }
        }
    }
}

@Composable
private fun Overlay(text: String, action: @Composable () -> Unit = {}) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text)
            action()
        }
    }
}

@Composable
private fun MediaPanel(report: PageReport, onPick: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showLog by rememberSaveable { mutableStateOf(false) }
    val media = report.media
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (media.isEmpty()) "Belum ada media. Putar videonya dulu." else "${media.size} media terdeteksi",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(if (expanded) "Tutup" else "Lihat", color = MaterialTheme.colorScheme.primary)
            }
            if (expanded) {
                Column(
                    Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                ) {
                    media.forEach { MediaRow(it, onPick) }
                    val requests = report.signals.requests
                    TextButton({ showLog = !showLog }) {
                        Text(if (showLog) "Sembunyikan request" else "Lihat ${requests.size} request")
                    }
                    if (showLog) requests.asReversed().take(100).forEach { RequestRow(it) }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(media: PageMedia, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${media.format} · ${media.status.label}", style = MaterialTheme.typography.bodyMedium)
            Text(media.explanation, style = MaterialTheme.typography.bodySmall)
            media.url?.let {
                Text(
                    it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                )
            }
        }
        media.url?.let { url -> TextButton({ onPick(url) }) { Text("Pilih") } }
    }
}

@Composable
private fun RequestRow(request: ObservedRequest) {
    Text(
        "${request.kind} ${request.method} ${request.url}",
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
    )
    request.headers.forEach { (name, value) ->
        Text(
            "$name: $value", Modifier.padding(start = 12.dp), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
        )
    }
}
