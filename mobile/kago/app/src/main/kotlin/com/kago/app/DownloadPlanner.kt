package com.kago.app

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import com.kago.core.Container
import com.kago.core.MediaInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Pilihan kualitas. [override] null berarti media hanya punya satu versi. */
class Quality(
    val label: String,
    val height: Int,
    val bitrate: Int,
    internal val override: TrackSelectionOverride?,
)

/** Data kecil yang disimpan bersama unduhan di database Media3. */
data class DownloadMeta(val title: String, val quality: String, val container: Container) {
    fun encode(): ByteArray = JSONObject()
        .put("title", title).put("quality", quality).put("container", container.name)
        .toString().toByteArray()

    companion object {
        fun decode(data: ByteArray): DownloadMeta = runCatching {
            val json = JSONObject(String(data))
            DownloadMeta(
                json.getString("title"),
                json.getString("quality"),
                Container.valueOf(json.getString("container")),
            )
        }.getOrDefault(DownloadMeta("video", "", Container.MP4))
    }
}

/** Rencana unduhan yang siap dipilih kualitasnya. Panggil [release] setelah selesai. */
class DownloadPlan internal constructor(
    val info: MediaInfo,
    val qualities: List<Quality>,
    private val helper: DownloadHelper?,
) {
    fun request(quality: Quality, title: String = info.title): DownloadRequest {
        val data = DownloadMeta(title, quality.label, info.container).encode()
        if (helper == null) {
            return DownloadRequest.Builder(info.url, info.url.toUri())
                .setMimeType(info.container.mimeType)
                .setData(data)
                .build()
        }
        quality.override?.let { override ->
            val parameters = DownloadHelper.DEFAULT_TRACK_SELECTOR_PARAMETERS.buildUpon()
                .setOverrideForType(override)
                .build()
            for (period in 0 until helper.periodCount) {
                helper.clearTrackSelections(period)
                helper.addTrackSelection(period, parameters)
            }
        }
        return helper.getDownloadRequest(info.url, data)
    }

    fun release() {
        helper?.release()
    }
}

class DownloadPlanner(private val context: Context, private val source: DataSource.Factory) {

    suspend fun plan(info: MediaInfo): DownloadPlan {
        info.blockedReason?.let { throw IOException(it) }
        if (!info.container.isAdaptive) {
            return DownloadPlan(info, listOf(Quality("Asli", 0, 0, null)), null)
        }
        return withContext(Dispatchers.Main) {
            val helper = prepare(info)
            DownloadPlan(info, qualities(helper), helper)
        }
    }

    private suspend fun prepare(info: MediaInfo): DownloadHelper =
        suspendCancellableCoroutine { continuation ->
            val item = MediaItem.Builder().setUri(info.url).setMimeType(info.container.mimeType).build()
            val helper = DownloadHelper.Factory()
                .setDataSourceFactory(source)
                .setRenderersFactory(DefaultRenderersFactory(context))
                .create(item)
            continuation.invokeOnCancellation { helper.release() }
            helper.prepare(object : DownloadHelper.Callback {
                override fun onPrepared(helper: DownloadHelper, tracksInfoAvailable: Boolean) {
                    continuation.resume(helper)
                }

                override fun onPrepareError(helper: DownloadHelper, e: IOException) {
                    helper.release()
                    continuation.resumeWithException(e)
                }
            })
        }

    private fun qualities(helper: DownloadHelper): List<Quality> {
        val found = if (helper.periodCount == 0) emptyList() else helper.getTracks(0).groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { group ->
                (0 until group.length).map { index ->
                    val format = group.getTrackFormat(index)
                    Quality(
                        label = label(format.height, format.bitrate, group.isTrackSupported(index)),
                        height = format.height,
                        bitrate = format.bitrate,
                        override = TrackSelectionOverride(group.mediaTrackGroup, index),
                    )
                }
            }
            .sortedWith(compareByDescending(Quality::height).thenByDescending(Quality::bitrate))
        return found.ifEmpty { listOf(Quality("Otomatis", 0, 0, null)) }
    }

    private fun label(height: Int, bitrate: Int, supported: Boolean) = buildString {
        append(if (height > 0) "${height}p" else "Resolusi tidak diketahui")
        if (bitrate > 0) append(" · %.1f Mbps".format(bitrate / 1_000_000f))
        if (!supported) append(" · mungkin tidak bisa diputar di HP ini")
    }
}
