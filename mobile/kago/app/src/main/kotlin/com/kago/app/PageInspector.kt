package com.kago.app

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kago.core.PageMedia
import com.kago.core.PageMediaClassifier
import com.kago.core.PageSignals
import com.kago.core.PlayerElement
import com.kago.core.RequestInspector
import com.kago.core.RequestKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

data class PageReport(val signals: PageSignals = PageSignals()) {
    val media: List<PageMedia> = PageMediaClassifier.classify(signals)
}

/** Mengumpulkan sinyal media dari halaman: request jaringan dan laporan `player_probe.js`. */
class PageInspector(context: Context) {
    private val script = context.assets.open("player_probe.js").bufferedReader().use { it.readText() }
    private val requests = RequestInspector()
    private val _report = MutableStateFlow(PageReport())
    val report: StateFlow<PageReport> = _report.asStateFlow()

    fun attach(webView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return // Pengamatan request tetap berjalan tanpa skrip.
        val everywhere = setOf("*")
        WebViewCompat.addWebMessageListener(webView, "kagoBridge", everywhere) { _, message, _, _, _ ->
            message.data?.let(::onEvent)
        }
        WebViewCompat.addDocumentStartJavaScript(webView, script, everywhere)
    }

    /** Dipanggil dari background thread WebView, sebelum request dikirim. */
    fun onRequest(request: WebResourceRequest) {
        if (request.isForMainFrame) {
            requests.clear()
            _report.value = PageReport()
        }
        val observed = requests.record(request.method, request.url.toString(), request.requestHeaders)
        if (request.isForMainFrame || observed.kind != RequestKind.OTHER) {
            change { it.copy(requests = requests.snapshot()) }
        }
    }

    private fun change(block: (PageSignals) -> PageSignals) = _report.update { PageReport(block(it.signals)) }

    /** Pesan berasal dari halaman yang tidak dipercaya: ukuran dan jumlahnya dibatasi. */
    private fun onEvent(raw: String) {
        if (raw.length > MAX_MESSAGE) return
        val event = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val mime = event.optString("mime").take(120)
        val url = event.optString("url")
        change { signals ->
            when (event.optString("type")) {
                "media-source" -> signals.copy(usesMediaSource = true)
                "source-buffer" -> signals.copy(
                    usesMediaSource = true,
                    codecs = if (signals.codecs.size < MAX_ITEMS) signals.codecs + mime else signals.codecs,
                )
                "blob-file" ->
                    if (signals.blobFiles.size < MAX_ITEMS) signals.copy(blobFiles = signals.blobFiles + mime) else signals
                "encrypted" -> signals.copy(encrypted = true)
                "manifest" ->
                    if (signals.manifestResponses.size < MAX_ITEMS) {
                        signals.copy(manifestResponses = signals.manifestResponses + (url to mime))
                    } else signals
                "element" -> {
                    val element = PlayerElement(
                        tag = event.optString("tag"),
                        src = url,
                        mime = mime,
                        seconds = event.optInt("seconds"),
                        height = event.optInt("height"),
                    )
                    // Laporan loadedmetadata menggantikan loadstart untuk sumber yang sama.
                    val others = signals.elements.filterNot { it.src == url }
                    signals.copy(elements = others.takeLast(MAX_ITEMS - 1) + element)
                }
                else -> signals
            }
        }
    }

    private companion object {
        const val MAX_MESSAGE = 8_000
        const val MAX_ITEMS = 20
    }
}
