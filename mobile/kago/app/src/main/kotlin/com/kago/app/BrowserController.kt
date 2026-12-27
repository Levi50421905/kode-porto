package com.kago.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.kago.core.NavigationDecision
import com.kago.core.NavigationPolicy
import com.kago.core.RedirectLoopGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Pemberitahuan di atas halaman; menggantikan dialog supaya tidak memutus tontonan. */
sealed interface BrowserNotice {
    data class OpenSite(val url: String, val newWindow: Boolean) : BrowserNotice
    data class OpenApp(val uri: String) : BrowserNotice
    data class Info(val text: String) : BrowserNotice
}

data class BrowserState(
    val url: String = "",
    val title: String = "",
    /** 0–99 selama memuat, null bila selesai. */
    val progress: Int? = null,
    val canGoBack: Boolean = false,
    val error: String? = null,
    val notice: BrowserNotice? = null,
    val fullscreen: View? = null,
    /** Bertambah setiap WebView dibuat ulang setelah renderer mati. */
    val generation: Int = 0,
)

/**
 * Memiliki satu WebView yang hidup selama ViewModel, jadi berpindah tab atau memutar layar tidak
 * memuat ulang halaman. Semua fungsi publik dipanggil dari main thread.
 */
class BrowserController(
    private val application: Application,
    private val inspector: PageInspector,
    private val onDownload: (String) -> Unit,
) {
    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state.asStateFlow()

    private val loops = RedirectLoopGuard()

    /** Pengalihan otomatis ditolak sampai pengguna sendiri bernavigasi lagi. */
    private var looping = false
    private var webView: WebView? = null
    private var popup: WebView? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    /** WebView siap ditempel ke layar milik [activity]. */
    fun view(activity: Context): WebView {
        val view = webView ?: create().also { webView = it }
        (view.context as MutableContextWrapper).baseContext = activity
        (view.parent as? ViewGroup)?.removeView(view)
        view.onResume()
        return view
    }

    fun detach() {
        hideFullscreen()
        webView?.let {
            it.onPause()
            (it.parent as? ViewGroup)?.removeView(it)
            (it.context as MutableContextWrapper).baseContext = application
        }
    }

    fun destroy() {
        closePopup()
        webView?.destroy()
        webView = null
    }

    fun open(url: String) {
        allowRedirects()
        _state.update { it.copy(url = url, error = null, notice = null) }
        (webView ?: create().also { webView = it }).loadUrl(url)
    }

    fun reload() {
        val url = _state.value.url
        if (url.isNotEmpty()) open(url)
    }

    /** False bila tidak ada riwayat untuk dimundurkan. */
    fun back(): Boolean {
        if (_state.value.fullscreen != null) {
            hideFullscreen()
            return true
        }
        val view = webView?.takeIf { it.canGoBack() } ?: return false
        allowRedirects()
        _state.update { it.copy(error = null, notice = null) }
        view.goBack()
        return true
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun acceptNotice(activity: Activity) {
        val notice = _state.value.notice
        dismissNotice()
        when (notice) {
            is BrowserNotice.OpenSite -> open(notice.url)
            is BrowserNotice.OpenApp -> openApp(activity, notice.uri)
            is BrowserNotice.Info, null -> Unit
        }
    }

    private fun allowRedirects() {
        looping = false
        loops.reset()
    }

    private fun openApp(activity: Activity, uri: String) {
        try {
            // Halaman tidak boleh menentukan komponen; hanya activity yang siap dibuka dari browser.
            val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                component = null
                selector = null
                flags = 0
            }
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            notify(BrowserNotice.Info("Tidak ada aplikasi untuk membuka tautan ini."))
        } catch (_: java.net.URISyntaxException) {
            notify(BrowserNotice.Info("Tautan aplikasi tidak valid."))
        } catch (_: SecurityException) {
            notify(BrowserNotice.Info("Aplikasi tujuan menolak dibuka."))
        }
    }

    private fun notify(notice: BrowserNotice) = _state.update { it.copy(notice = notice) }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): WebView = WebView(MutableContextWrapper(application)).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        )
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            // Tanpa ini Android memuat window.open dan target=_blank di WebView yang sama,
            // sehingga iklan popup menggantikan halaman utama.
            setSupportMultipleWindows(true)
            // window.open tanpa ketukan pengguna ditolak oleh WebView sendiri.
            javaScriptCanOpenWindowsAutomatically = false
        }
        inspector.attach(this)
        webViewClient = Client()
        webChromeClient = Chrome()
        setDownloadListener { url, _, _, _, _ -> onDownload(url) }
    }

    private fun tappedLink(view: WebView): String? = view.hitTestResult
        .takeIf {
            it.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                it.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        }?.extra

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val target = request.url.toString()
            if (!request.isForMainFrame) return request.url.scheme !in WEB_SCHEMES
            if (request.hasGesture()) {
                allowRedirects()
            } else if (looping) {
                notify(BrowserNotice.Info("Halaman terus mengalihkan dirinya, jadi pengalihan dihentikan."))
                return true
            }
            val decision = NavigationPolicy.mainFrame(
                current = view.url,
                target = target,
                hasGesture = request.hasGesture(),
                isServerRedirect = request.isRedirect,
                // Tautan bergambar melaporkan alamat gambarnya, jadi tautan itu akan ditanyakan.
                tappedLink = tappedLink(view),
            )
            when (decision) {
                NavigationDecision.ALLOW -> return false
                NavigationDecision.ASK -> notify(BrowserNotice.OpenSite(target, newWindow = false))
                NavigationDecision.ASK_EXTERNAL_APP -> notify(BrowserNotice.OpenApp(target))
                NavigationDecision.IGNORE -> Unit
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            inspector.onRequest(request)
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // Halaman ini sudah termuat dan skripnya berjalan, jadi yang dihentikan adalah
            // navigasi berikutnya di shouldOverrideUrlLoading.
            if (loops.onPageStarted()) looping = true
            _state.update { it.copy(url = url, title = "", progress = 0, error = null) }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) =
            _state.update { it.copy(url = url, canGoBack = view.canGoBack()) }

        override fun onPageFinished(view: WebView, url: String) =
            _state.update { it.copy(progress = null, canGoBack = view.canGoBack()) }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) fail(request.url.toString(), describe(error.errorCode))
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            // Sertifikat iklan atau gambar yang rusak tidak perlu menutupi halaman.
            if (error.url == _state.value.url || error.url == view.url) {
                fail(error.url, "Sertifikat keamanan situs ini tidak valid, jadi koneksi dihentikan.")
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            if (view === webView) {
                webView = null
                fullscreenCallback = null
                _state.update {
                    it.copy(
                        generation = it.generation + 1,
                        progress = null,
                        canGoBack = false,
                        fullscreen = null,
                        error = "Halaman berhenti bekerja, kemungkinan karena memori penuh.",
                    )
                }
            }
            return true
        }
    }

    private fun fail(url: String, message: String) =
        _state.update { it.copy(url = url, error = message, progress = null) }

    private fun describe(code: Int): String = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP -> "Situs tidak ditemukan. Periksa alamat dan koneksi internet."
        WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_IO -> "Tidak bisa terhubung ke situs."
        WebViewClient.ERROR_TIMEOUT -> "Situs terlalu lama merespons."
        WebViewClient.ERROR_REDIRECT_LOOP -> "Situs mengalihkan tanpa henti."
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> "Koneksi aman ke situs gagal dibuat."
        WebViewClient.ERROR_UNSAFE_RESOURCE -> "Situs ini ditandai berbahaya oleh Safe Browsing."
        else -> "Halaman gagal dimuat (kode $code)."
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) =
            _state.update { it.copy(progress = newProgress.takeIf { value -> value < 100 }) }

        override fun onReceivedTitle(view: WebView, title: String?) =
            _state.update { it.copy(title = title.orEmpty()) }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message,
        ): Boolean {
            if (!isUserGesture) return false
            // Android tidak memberi tahu alamat jendela baru di sini. WebView sementara ini hanya
            // menangkap alamat pertamanya; isinya tidak pernah dimuat atau ditampilkan.
            closePopup()
            val catcher = WebView(application)
            popup = catcher
            catcher.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(child: WebView, request: WebResourceRequest): Boolean {
                    onNewWindow(child, request.url.toString())
                    return true
                }

                override fun onPageStarted(child: WebView, url: String, favicon: Bitmap?) {
                    if (url == "about:blank") return
                    child.stopLoading()
                    onNewWindow(child, url)
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = catcher
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            fullscreenCallback = callback
            _state.update { it.copy(fullscreen = view) }
        }

        override fun onHideCustomView() {
            fullscreenCallback = null
            _state.update { it.copy(fullscreen = null) }
        }
    }

    private fun onNewWindow(child: WebView, target: String) {
        if (child !== popup) return
        popup = null
        child.post { child.destroy() }
        when (NavigationPolicy.newWindow(webView?.url, target)) {
            NavigationDecision.ALLOW -> open(target)
            NavigationDecision.ASK -> notify(BrowserNotice.OpenSite(target, newWindow = true))
            NavigationDecision.ASK_EXTERNAL_APP -> notify(BrowserNotice.OpenApp(target))
            NavigationDecision.IGNORE -> Unit
        }
    }

    private fun closePopup() {
        popup?.destroy()
        popup = null
    }

    private fun hideFullscreen() {
        val callback = fullscreenCallback ?: return
        fullscreenCallback = null
        _state.update { it.copy(fullscreen = null) }
        callback.onCustomViewHidden()
    }

    private companion object {
        val WEB_SCHEMES = setOf("http", "https", "about", "data", "blob")
    }
}
