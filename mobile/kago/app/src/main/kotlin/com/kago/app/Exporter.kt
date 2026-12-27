package com.kago.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.media3.common.util.Clock
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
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

sealed interface ExportState {
    /** [percent] null berarti masih menunggu atau belum bisa dihitung. */
    data class Running(val percent: Int?) : ExportState
    data object Done : ExportState
    data class Failed(val message: String) : ExportState
}

/** Menyalin hasil unduhan ke folder SAF. HLS/DASH digabung menjadi satu MP4 lebih dulu. */
class Exporter(
    private val context: Context,
    private val source: CacheDataSource.Factory,
    private val scope: CoroutineScope,
) {
    private val _states = MutableStateFlow<Map<String, ExportState>>(emptyMap())
    val states: StateFlow<Map<String, ExportState>> = _states.asStateFlow()

    // Satu ekspor pada satu waktu supaya memori dan ruang sementara tidak melonjak.
    private val mutex = Mutex()

    fun start(item: DownloadItem, folder: Uri) {
        if (_states.value[item.id] is ExportState.Running) return
        set(item.id, ExportState.Running(null))
        scope.launch {
            val result = try {
                mutex.withLock { exportToFolder(item, folder) }
                ExportState.Done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ExportState.Failed(e.message ?: e.javaClass.simpleName)
            }
            set(item.id, result)
        }
    }

    fun forget(id: String) = _states.update { it - id }

    private fun set(id: String, state: ExportState) = _states.update { it + (id to state) }

    private suspend fun exportToFolder(item: DownloadItem, folder: Uri) {
        val container = item.meta.container
        val mime = if (container.isAdaptive) "video/mp4" else container.mimeType
        val extension = if (container.isAdaptive) "mp4" else container.extension
        val name = "${FileNames.sanitize(item.meta.title).ifEmpty { "video" }}.$extension"

        val resolver = context.contentResolver
        val target = withContext(Dispatchers.IO) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(
                folder, DocumentsContract.getTreeDocumentId(folder),
            )
            DocumentsContract.createDocument(resolver, parent, mime, name)
        } ?: throw IOException("Folder tujuan menolak berkas baru")

        try {
            write(item.request, container.isAdaptive, { set(item.id, ExportState.Running(it)) }) {
                resolver.openOutputStream(target, "w") ?: throw IOException("Berkas tujuan tidak bisa dibuka")
            }
        } catch (e: Exception) {
            // Jangan tinggalkan berkas setengah jadi.
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
    }

    suspend fun write(
        request: DownloadRequest,
        adaptive: Boolean,
        onProgress: (Int) -> Unit = {},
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
        val temporary = withContext(Dispatchers.IO) { File.createTempFile("export", ".mp4", context.cacheDir) }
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
                        IOException("Gagal menggabungkan: ${exportException.errorCodeName}", exportException)
                    )
                }
            })
            continuation.invokeOnCancellation { cancel() }
            start(EditedMediaItem.Builder(request.toMediaItem()).build(), file.path)
        }

    private companion object {
        const val BUFFER = 256 * 1024
    }
}
