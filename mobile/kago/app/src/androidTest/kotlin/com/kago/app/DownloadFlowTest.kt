package com.kago.app

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.exoplayer.offline.Download
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kago.core.Container
import com.kago.core.Detection
import com.kago.core.Protection
import com.kago.core.RangeSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.atomic.AtomicInteger

/** Alur nyata di perangkat: deteksi → pilih kualitas → unduh → ekspor, dengan server lokal. */
@RunWith(AndroidJUnit4::class)
class DownloadFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val graph = instrumentation.targetContext.graph
    private val failuresLeft = AtomicInteger(0)
    private val server = MockWebServer()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.requestUrl!!.pathSegments.last()
                if (name.endsWith(".ts") && failuresLeft.getAndUpdate { maxOf(0, it - 1) } > 0) {
                    return MockResponse().setResponseCode(503)
                }
                val data = try {
                    asset(name)
                } catch (_: FileNotFoundException) {
                    return MockResponse().setResponseCode(404)
                }
                val range = request.getHeader("Range")?.removePrefix("bytes=")?.split("-")
                    ?: return MockResponse().setBody(Buffer().write(data))
                val from = range[0].toInt()
                if (from >= data.size) return MockResponse().setResponseCode(416)
                val to = minOf(range[1].toIntOrNull() ?: Int.MAX_VALUE, data.size - 1)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $from-$to/${data.size}")
                    .setBody(Buffer().write(data, from, to - from + 1))
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun asset(name: String) = instrumentation.context.assets.open(name).use { it.readBytes() }

    private suspend fun plan(path: String): DownloadPlan {
        val result = withContext(Dispatchers.IO) { graph.detector.detect(server.url(path)) }
        return graph.planner.plan((result as Detection.Media).info)
    }

    private suspend fun download(plan: DownloadPlan, quality: Quality): DownloadItem {
        val request = withContext(Dispatchers.Main) {
            plan.request(quality).also {
                assertTrue(graph.downloads.add(it))
                plan.release()
            }
        }
        return withTimeout(60_000) {
            graph.downloads.items.first { list ->
                list.any { it.id == request.id && it.state in setOf(Download.STATE_COMPLETED, Download.STATE_FAILED) }
            }.first { it.id == request.id }
        }
    }

    private fun output() = File.createTempFile("test", ".mp4", instrumentation.targetContext.cacheDir)

    @Test fun progressiveIsCopiedExactly() = runBlocking<Unit> {
        val plan = plan("/clip.mp4")
        assertEquals(RangeSupport.SUPPORTED, plan.info.range)
        assertEquals(Protection.NONE, plan.info.protection)
        val item = download(plan, plan.qualities.single())
        assertEquals(Download.STATE_COMPLETED, item.state)

        val file = output()
        graph.exporter.write(item.request, adaptive = false) { file.outputStream() }
        assertArrayEquals(asset("clip.mp4"), file.readBytes())
    }

    @Test fun hlsQualityIsDownloadedRetriedAndMergedOffline() = runBlocking<Unit> {
        failuresLeft.set(2)
        val plan = plan("/master.m3u8")
        assertEquals(Container.HLS, plan.info.container)
        assertEquals(listOf(360, 180), plan.qualities.map { it.height })
        val item = download(plan, plan.qualities.last())
        assertEquals(Download.STATE_COMPLETED, item.state)

        val requested = generateSequence { server.takeRequest(0, java.util.concurrent.TimeUnit.SECONDS) }
            .map { it.requestUrl!!.pathSegments.last() }.toList()
        assertTrue(requested.any { it == "180_2.ts" })

        // Server dimatikan: ekspor harus sepenuhnya memakai data yang sudah diunduh.
        server.shutdown()
        val file = output()
        withTimeout(60_000) { graph.exporter.write(item.request, adaptive = true) { file.outputStream() } }

        val extractor = MediaExtractor().apply { setDataSource(file.path) }
        val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
        val video = formats.single { it.getString(MediaFormat.KEY_MIME) == "video/avc" }
        assertEquals(180, video.getInteger(MediaFormat.KEY_HEIGHT))
        assertTrue(video.getLong(MediaFormat.KEY_DURATION) in 5_500_000L..6_500_000L)
        assertEquals(1, formats.count { it.getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm" })
        extractor.release()
    }
}
