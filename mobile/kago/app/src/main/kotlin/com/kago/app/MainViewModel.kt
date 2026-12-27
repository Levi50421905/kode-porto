package com.kago.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kago.core.Detection
import com.kago.core.FileNames
import com.kago.core.InputUrl
import com.kago.core.MediaStatus
import com.kago.core.Protection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val label: String) { ADD("Tambah"), BROWSER("Browser"), DOWNLOADS("Unduhan") }

sealed interface AnalysisState {
    data object Idle : AnalysisState
    data object Loading : AnalysisState
    data class Ready(val plan: DownloadPlan, val title: String) : AnalysisState
    data class Page(val url: String, val candidates: List<String>) : AnalysisState
    data class Message(val text: String, val status: MediaStatus? = null) : AnalysisState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.graph
    private val _analysis = MutableStateFlow<AnalysisState>(AnalysisState.Idle)
    private val _exportFolder = MutableStateFlow(graph.settings.exportFolder)
    private var job: Job? = null

    val analysis: StateFlow<AnalysisState> = _analysis.asStateFlow()
    val exportFolder: StateFlow<Uri?> = _exportFolder.asStateFlow()
    val tab = MutableStateFlow(Tab.ADD)
    val input = MutableStateFlow("")
    val parallel = MutableStateFlow(graph.settings.parallelDownloads)
    val downloads = graph.downloads.items
    val waitingForNetwork = graph.downloads.waitingForNetwork
    val saves = graph.exporter.states
    val history = graph.history.files

    val inspector = PageInspector(application)
    val browser: BrowserController = BrowserController(application, inspector, onDownload = ::analyzeFromPage)

    /** Nama halaman biasanya lebih berguna daripada nama berkas seperti "master" atau "index". */
    fun analyzeFromPage(url: String) {
        analyze(url, browser.state.value.title)
    }

    fun analyze(text: String, title: String? = null) {
        job?.cancel()
        releasePlan()
        input.value = text
        tab.value = Tab.ADD
        val url = when (val parsed = InputUrl.parse(text)) {
            is InputUrl.Http -> parsed.url
            is InputUrl.Blob -> {
                show(
                    "URL blob: hanya berlaku di dalam halaman ${parsed.origin}. " +
                        "Buka halamannya di tab Browser untuk melihat media aslinya.",
                    MediaStatus.UNSUPPORTED,
                )
                return
            }
            is InputUrl.Invalid -> {
                show(parsed.reason)
                return
            }
        }
        _analysis.value = AnalysisState.Loading
        job = viewModelScope.launch {
            try {
                when (val result = withContext(Dispatchers.IO) { graph.detector.detect(url) }) {
                    is Detection.Media -> {
                        val info = result.info
                        val blocked = info.blockedReason
                        if (blocked == null) {
                            val name = title?.let(FileNames::sanitize)?.ifEmpty { null } ?: info.title
                            _analysis.value = AnalysisState.Ready(graph.planner.plan(info), name)
                        } else {
                            val drm = info.protection == Protection.ENCRYPTED
                            show(
                                "$blocked. Kago tidak mengunduh media ini.",
                                if (drm) MediaStatus.DRM else MediaStatus.UNSUPPORTED,
                            )
                        }
                    }
                    is Detection.Page -> _analysis.value = AnalysisState.Page(result.url, result.candidates)
                    is Detection.AccessDenied -> show(DownloadErrors.http(result.code), MediaStatus.UNSUPPORTED)
                    is Detection.Unsupported -> show(result.reason, MediaStatus.UNSUPPORTED)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("Gagal memeriksa. ${DownloadErrors.describe(e)}")
            }
        }
    }

    fun download(quality: Quality, title: String) {
        val plan = (_analysis.value as? AnalysisState.Ready)?.plan ?: return
        val saved = graph.history.existing(plan.info.url)
        val added = saved == null && graph.downloads.add(plan.request(quality, title.ifBlank { plan.info.title }))
        releasePlan()
        if (added) {
            _analysis.value = AnalysisState.Idle
            input.value = ""
            tab.value = Tab.DOWNLOADS
        } else {
            show(
                if (saved != null) "Media ini sudah tersimpan sebagai ${saved.name}. Hapus dari daftar di tab Unduhan untuk mengunduh ulang."
                else "Media ini sudah ada di daftar unduhan. Batalkan dulu bila ingin kualitas lain."
            )
        }
    }

    fun openBrowser(url: String) {
        browser.open(url)
        tab.value = Tab.BROWSER
    }

    fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { analyze(it) }
        }
    }

    fun setParallel(count: Int) {
        graph.settings.parallelDownloads = count
        parallel.value = graph.settings.parallelDownloads
        graph.downloads.setParallel(parallel.value)
    }

    fun pause(item: DownloadItem) = graph.downloads.pause(item.id)
    fun resume(item: DownloadItem) = graph.downloads.resume(item.id)
    fun retry(item: DownloadItem) = graph.downloads.retry(item)
    fun retrySave(item: DownloadItem) = graph.exporter.save(item)

    fun cancel(item: DownloadItem) {
        graph.exporter.cancel(item.id)
        graph.downloads.remove(item.id)
    }

    /** Hanya menghapus catatan; berkasnya milik pengguna dan tetap ada di penyimpanan. */
    fun forget(file: SavedFile) = graph.history.remove(file.id)

    /** Null berarti kembali ke Download/Kago. */
    fun setExportFolder(folder: Uri?) {
        if (folder != null) {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                folder, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        graph.settings.exportFolder = folder
        _exportFolder.value = folder
    }

    private fun show(text: String, status: MediaStatus? = null) {
        _analysis.value = AnalysisState.Message(text, status)
    }

    private fun releasePlan() {
        (_analysis.value as? AnalysisState.Ready)?.plan?.release()
    }

    override fun onCleared() {
        releasePlan()
        browser.destroy()
    }
}
