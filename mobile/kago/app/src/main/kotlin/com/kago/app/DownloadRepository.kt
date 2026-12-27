package com.kago.app

import android.content.Context
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DownloadItem(
    val request: DownloadRequest,
    val meta: DownloadMeta,
    val state: Int,
    /** 0–100, atau null bila ukuran total belum diketahui. */
    val percent: Float?,
    val bytes: Long,
    val startedAt: Long,
    /** Penyebab kegagalan terakhir, bila [state] gagal. */
    val error: String?,
) {
    val id: String get() = request.id
}

class DownloadRepository(
    private val context: Context,
    private val manager: DownloadManager,
    private val scope: CoroutineScope,
) {
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val _waitingForNetwork = MutableStateFlow(manager.isWaitingForRequirements)
    val waitingForNetwork: StateFlow<Boolean> = _waitingForNetwork.asStateFlow()

    /** Media3 hanya menyerahkan penyebabnya sekali lewat event, jadi disimpan di sini. */
    private val errors = HashMap<String, String>()

    init {
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = reload()

            override fun onDownloadChanged(
                downloadManager: DownloadManager,
                download: Download,
                finalException: Exception?,
            ) {
                if (download.state == Download.STATE_FAILED) {
                    errors[download.request.id] = DownloadErrors.describe(finalException)
                }
                update(download)
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                errors.remove(download.request.id)
                _items.value = _items.value.filterNot { it.id == download.request.id }
            }

            override fun onWaitingForRequirementsChanged(downloadManager: DownloadManager, waiting: Boolean) {
                _waitingForNetwork.value = waiting
            }
        })
        if (manager.isInitialized) reload()
        // Media3 tidak mengirim event progres, jadi nilainya dibaca berkala saat ada unduhan aktif.
        scope.launch {
            while (true) {
                manager.currentDownloads.filter { it.state == Download.STATE_DOWNLOADING }.forEach(::update)
                delay(500)
            }
        }
    }

    private fun reload() {
        scope.launch {
            val stored = withContext(Dispatchers.IO) {
                manager.downloadIndex.getDownloads().use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.download.toItem()) }
                }
            }
            // Event yang datang selama pembacaan lebih baru daripada isi database.
            val live = _items.value.associateBy { it.id }
            _items.value = (stored.filterNot { it.id in live } + live.values)
                .sortedByDescending { it.startedAt }
        }
    }

    private fun update(download: Download) {
        val item = download.toItem()
        _items.value = (_items.value.filterNot { it.id == item.id } + item)
            .sortedByDescending { it.startedAt }
    }

    /** False bila URL yang sama sudah ada di daftar. */
    fun add(request: DownloadRequest): Boolean {
        if (_items.value.any { it.id == request.id }) return false
        send(request)
        return true
    }

    fun retry(item: DownloadItem) = send(item.request)

    private fun send(request: DownloadRequest) =
        DownloadService.sendAddDownload(context, KagoDownloadService::class.java, request, false)

    fun pause(id: String) = stopReason(id, PAUSED_BY_USER)

    fun resume(id: String) = stopReason(id, Download.STOP_REASON_NONE)

    private fun stopReason(id: String, reason: Int) =
        DownloadService.sendSetStopReason(context, KagoDownloadService::class.java, id, reason, false)

    /** Langsung ke manager: juga dipanggil di latar belakang, saat service tidak boleh dimulai. */
    fun remove(id: String) = manager.removeDownload(id)

    /** Melanjutkan antrean yang terhenti karena proses dimatikan. Panggil saat aplikasi terlihat. */
    fun resumeQueue() = DownloadService.start(context, KagoDownloadService::class.java)

    fun setParallel(count: Int) {
        manager.maxParallelDownloads = count
    }

    private fun Download.toItem() = DownloadItem(
        request = request,
        meta = DownloadMeta.decode(request.data),
        state = state,
        percent = percentDownloaded.takeIf { it >= 0 },
        bytes = bytesDownloaded,
        startedAt = startTimeMs,
        error = if (state == Download.STATE_FAILED) {
            errors[request.id] ?: "Unduhan gagal pada sesi sebelumnya. Coba lagi."
        } else {
            null
        },
    )

    private companion object {
        const val PAUSED_BY_USER = 1
    }
}
