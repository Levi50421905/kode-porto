package com.kago.app

import android.content.Context
import androidx.media3.common.util.Clock
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.kago.core.FileNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface SaveState {
    /** [percent] null berarti masih menunggu atau belum bisa dihitung. */
    data class Running(val percent: Int?) : SaveState
    data class Failed(val message: String) : SaveState
}

/**
 * Memindahkan unduhan yang selesai dari data internal Media3 menjadi berkas biasa, secara otomatis.
 * HLS/DASH digabung menjadi satu MP4 lebih dulu. Data internal baru dihapus setelah berkas tercatat,
 * jadi proses yang mati di tengah jalan akan diulang saat aplikasi dibuka lagi.
 */
class Exporter(
    private val context: Context,
    private val source: CacheDataSource.Factory,
    private val outputs: OutputStore,
    private val history: HistoryStore,
    private val downloads: DownloadRepository,
    private val scope: CoroutineScope,
) {
    private val _states = MutableStateFlow<Map<String, SaveState>>(emptyMap())
    val states: StateFlow<Map<String, SaveState>> = _states.asStateFlow()

    private val jobs = HashMap<String, Job>()

    // Satu penyimpanan pada satu waktu supaya memori dan ruang sementara tidak melonjak.
    private val mutex = Mutex()

    init {
        scope.launch {
            downloads.items.collect { items ->
                items.filter { it.state == Download.STATE_COMPLETED && it.id !in _states.value }.forEach(::save)
            }
        }
    }

    /** Dipanggil otomatis; dipakai ulang sebagai "coba simpan lagi" setelah gagal. */
    fun save(item: DownloadItem) {
        if (_states.value[item.id] is SaveState.Running) return
        if (history.existing(item.id) != null) {
            downloads.remove(item.id)
            return
        }
        set(item.id, SaveState.Running(null))
        jobs[item.id] = scope.launch {
            try {
                val saved = mutex.withLock { store(item) }
                history.add(saved)
                downloads.remove(item.id)
                jobs.remove(item.id)
                _states.update { it - item.id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                set(item.id, SaveState.Failed(DownloadErrors.describe(e)))
            }
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        _states.update { it - id }
    }

    private fun set(id: String, state: SaveState) = _states.update { it + (id to state) }

    private suspend fun store(item: DownloadItem): SavedFile {
        val container = item.meta.container
        val mime = if (container.isAdaptive) "video/mp4" else container.mimeType
        val extension = if (container.isAdaptive) "mp4" else container.extension
        val name = "${FileNames.sanitize(item.meta.title).ifEmpty { "media" }}.$extension"

        var target: OutputStore.Target? = null
        try {
            write(item.request, container.isAdaptive, { set(item.id, SaveState.Running(it)) }) {
                // Berkas tujuan baru dibuat ketika datanya siap ditulis.
                outputs.create(name, mime).also { target = it }.open()
            }
            val done = checkNotNull(target)
            return withContext(Dispatchers.IO) {
                done.commit()
                val (finalName, size) = outputs.describe(done.uri) ?: throw IOException("Berkas hasil tidak ditemukan.")
                SavedFile(item.id, finalName, "${extension.uppercase()} · ${item.meta.quality}", mime, size, done.uri)
            }
        } catch (e: Exception) {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { target?.abort?.invoke() } }
            throw e
        }
    }

    private suspend fun write(
        request: DownloadRequest,
        adaptive: Boolean,
        onProgress: (Int) -> Unit,
        output: () -> OutputStream,
    ) {
        if (!adaptive) {
            withContext(Dispatchers.IO) {
                val spec = DataSpec.Builder().setUri(request.uri).setKey(request.customCacheKey).build()
                DataSourceInputStream(source.createDataSource(), spec).use { input ->
                    output().use { input.copyTo(it, BUFFER) }
                }
            }
            return
        }
        val temporary = withContext(Dispatchers.IO) { File.createTempFile(TEMPORARY, ".mp4", context.cacheDir) }
        try {
            mergeToMp4(request, temporary, onProgress)
            withContext(Dispatchers.IO) {
                temporary.inputStream().use { input -> output().use { input.copyTo(it, BUFFER) } }
            }
        } finally {
            temporary.delete()
        }
    }

    /** Codec yang didukung MP4 disalin tanpa encode ulang, jadi kualitasnya tidak berubah. */
    private suspend fun mergeToMp4(request: DownloadRequest, file: File, onProgress: (Int) -> Unit) =
        withContext(Dispatchers.Main) {
            coroutineScope {
                val loader = ExoPlayerAssetLoader.Factory(
                    context,
                    DefaultDecoderFactory.Builder(context).build(),
                    Clock.DEFAULT,
                    DefaultMediaSourceFactory(source),
                )
                val transformer = Transformer.Builder(context).setAssetLoaderFactory(loader).build()
                val progress = launch {
                    val holder = ProgressHolder()
                    while (true) {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress)
                        }
                        delay(500)
                    }
                }
                try {
                    transformer.export(request, file)
                } finally {
                    progress.cancel()
                }
            }
        }

    private suspend fun Transformer.export(request: DownloadRequest, file: File) =
        suspendCancellableCoroutine { continuation ->
            addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    continuation.resume(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    continuation.resumeWithException(
                        IOException("Gagal menggabungkan segmen: ${exportException.errorCodeName}")
                    )
                }
            })
            continuation.invokeOnCancellation { cancel() }
            start(EditedMediaItem.Builder(request.toMediaItem()).build(), file.path)
        }

    companion object {
        private const val BUFFER = 256 * 1024
        private const val TEMPORARY = "export"

        /** Sisa penggabungan dari proses yang mati. Panggil sebelum ada penyimpanan berjalan. */
        fun deleteLeftovers(context: Context) {
            context.cacheDir.listFiles { file -> file.name.startsWith(TEMPORARY) }?.forEach(File::delete)
        }
    }
}
