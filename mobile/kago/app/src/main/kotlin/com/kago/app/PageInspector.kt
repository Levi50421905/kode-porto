package com.kago.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kago.core.ObservedRequest
import com.kago.core.RequestInspector
import com.kago.core.RequestKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

data class PageReport(
    val url: String = "",
    /** Pemutar memakai MediaSource, jadi `blob:` di halaman ini bukan berkas. */
    val usesMediaSource: Boolean = false,
    /** Video utuh yang dibuat di memori halaman; tidak punya URL jaringan sendiri. */
    val blobFiles: Set<String> = emptySet(),
    val codecs: Set<String> = emptySet(),
    val encrypted: Boolean = false,
    val requests: List<ObservedRequest> = emptyList(),
    val candidates: List<String> = emptyList(),
)

/** Mengamati halaman di WebView: request jaringan, MediaSource, Blob, dan sinyal enkripsi. */
class PageInspector(context: Context) {
    private val script = context.assets.open("player_probe.js").bufferedReader().use { it.readText() }
    private val requests = RequestInspector()
    private val _report = MutableStateFlow(PageReport())
    val report: StateFlow<PageReport> = _report.asStateFlow()

    @SuppressLint("SetJavaScriptEnabled")
    fun attach(webView: WebView, onDownload: (String) -> Unit) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            val everywhere = setOf("*")
            WebViewCompat.addWebMessageListener(webView, "kagoBridge", everywhere) { _, message, _, _, _ ->
                message.data?.let(::onEvent)
            }
            WebViewCompat.addDocumentStartJavaScript(webView, script, everywhere)
        }
        webView.webViewClient = Client()
        webView.setDownloadListener { url, _, _, _, _ -> onDownload(url) }
    }

    /** Pesan berasal dari halaman yang tidak dipercaya: dibatasi ukurannya dan hanya ditampilkan. */
    private fun onEvent(raw: String) {
        if (raw.length > 1_000) return
        val event = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val mime = event.optString("mime").take(120)
        _report.update {
            when (event.optString("type")) {
                "media-source" -> it.copy(usesMediaSource = true)
                "source-buffer" -> it.copy(usesMediaSource = true, codecs = it.codecs.plusLimited(mime))
                "blob-file" -> it.copy(blobFiles = it.blobFiles.plusLimited(mime))
                "encrypted" -> it.copy(encrypted = true)
                else -> it
            }
        }
    }

    private fun Set<String>.plusLimited(value: String) = if (size < 10) this + value else this

    private inner class Client : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            _report.update { it.copy(url = url) }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.url.scheme !in setOf("http", "https")

        // Dipanggil dari background thread, sebelum request dikirim.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (request.isForMainFrame) {
                requests.clear()
                _report.value = PageReport(url = url)
            }
            val observed = requests.record(request.method, url, request.requestHeaders)
            if (request.isForMainFrame || observed.kind != RequestKind.OTHER) {
                _report.update { it.copy(requests = requests.snapshot(), candidates = requests.candidates()) }
            }
            return null
        }
    }
}
