package com.kago.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kago.core.Detection
import com.kago.core.InputUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.UnknownHostException
import java.net.UnknownServiceException

enum class Tab(val label: String) { ADD("Tambah"), INSPECT("Inspeksi"), DOWNLOADS("Unduhan") }

sealed interface AnalysisState {
    data object Idle : AnalysisState
    data object Loading : AnalysisState
    data class Ready(val plan: DownloadPlan) : AnalysisState
    data class Page(val url: String, val candidates: List<String>) : AnalysisState
    data class Message(val text: String) : AnalysisState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.graph
    private val _analysis = MutableStateFlow<AnalysisState>(AnalysisState.Idle)
    private var job: Job? = null

    val analysis: StateFlow<AnalysisState> = _analysis.asStateFlow()
    val tab = MutableStateFlow(Tab.ADD)
    val input = MutableStateFlow("")
    val inspectUrl = MutableStateFlow("")
    val parallel = MutableStateFlow(graph.settings.parallelDownloads)
    val downloads = graph.downloads.items
    val exports = graph.exporter.states
    val inspector = PageInspector(application)

    fun analyze(text: String) {
        job?.cancel()
        releasePlan()
        input.value = text
        tab.value = Tab.ADD
        val url = when (val parsed = InputUrl.parse(text)) {
            is InputUrl.Http -> parsed.url
            is InputUrl.Blob -> {
                show("URL blob: hanya berlaku di dalam halaman ${parsed.origin}. Buka halamannya lewat tab Inspeksi.")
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
                        val blocked = result.info.blockedReason
                        if (blocked != null) {
                            show("$blocked. Kago tidak mengunduh media ini.")
                        } else {
                            _analysis.value = AnalysisState.Ready(graph.planner.plan(result.info))
                        }
                    }
                    is Detection.Page -> _analysis.value = AnalysisState.Page(result.url, result.candidates)
                    is Detection.AccessDenied ->
                        show("Akses ditolak server (HTTP ${result.code}). Kago tidak melewati pembatasan akses.")
                    is Detection.Unsupported -> show(result.reason)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownServiceException) {
                show("Koneksi http:// tanpa enkripsi diblokir Android. Coba alamat https://.")
            } catch (e: UnknownHostException) {
                show("Server tidak ditemukan. Periksa alamat dan koneksi internet.")
            } catch (e: Exception) {
                show("Gagal memeriksa: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun download(quality: Quality) {
        val plan = (_analysis.value as? AnalysisState.Ready)?.plan ?: return
        val added = graph.downloads.add(plan.request(quality))
        releasePlan()
        if (added) {
            _analysis.value = AnalysisState.Idle
            input.value = ""
            tab.value = Tab.DOWNLOADS
        } else {
            show("URL ini sudah ada di daftar unduhan. Hapus dulu bila ingin kualitas lain.")
        }
    }

    fun openInspector(url: String) {
        inspectUrl.value = url
        tab.value = Tab.INSPECT
    }

    fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::analyze)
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

    fun remove(item: DownloadItem) {
        graph.downloads.remove(item.id)
        graph.exporter.forget(item.id)
    }

    /** Folder tersimpan, atau null bila belum dipilih atau izinnya sudah dicabut. */
    fun exportFolder(): Uri? = graph.settings.exportFolder?.takeIf { folder ->
        getApplication<Application>().contentResolver.persistedUriPermissions
            .any { it.uri == folder && it.isWritePermission }
    }

    fun setExportFolder(folder: Uri) {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
            folder, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        graph.settings.exportFolder = folder
    }

    fun export(item: DownloadItem, folder: Uri) = graph.exporter.start(item, folder)

    private fun show(text: String) {
        _analysis.value = AnalysisState.Message(text)
    }

    private fun releasePlan() {
        (_analysis.value as? AnalysisState.Ready)?.plan?.release()
    }

    override fun onCleared() = releasePlan()
}
