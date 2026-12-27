package com.kago.app

import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import androidx.media3.exoplayer.offline.Download
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kago.core.Container
import com.kago.core.Detection
import com.kago.core.Protection
import com.kago.core.RangeSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Alur nyata: deteksi → pilih kualitas → unduh → tersimpan otomatis di Download/Kago. */
@RunWith(AndroidJUnit4::class)
class DownloadFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val graph = context.graph
    private val server = TestServer()

    @Before fun start() = server.start()

    @After fun stop() {
        runBlocking(Dispatchers.Main) {
            graph.downloads.items.value.forEach { graph.downloads.remove(it.id) }
            graph.history.files.value.forEach {
                context.contentResolver.delete(it.uri, null, null)
                graph.history.remove(it.id)
            }
        }
        server.stop()
    }

    private suspend fun plan(path: String): DownloadPlan {
        val result = withContext(Dispatchers.IO) { graph.detector.detect(server.url(path).toHttpUrl()) }
        return graph.planner.plan((result as Detection.Media).info)
    }

    private suspend fun enqueue(plan: DownloadPlan, quality: Quality = plan.qualities.first(), title: String = "Uji") =
        withContext(Dispatchers.Main) {
            val request = plan.request(quality, title)
            assertTrue(graph.downloads.add(request))
            plan.release()
            request.id
        }

    private suspend fun saved(id: String) = withTimeout(60_000) {
        graph.history.files.first { files -> files.any { it.id == id } }.first { it.id == id }
    }

    private suspend fun item(id: String, condition: (DownloadItem) -> Boolean) = withTimeout(60_000) {
        graph.downloads.items.first { items -> items.any { it.id == id && condition(it) } }.first { it.id == id }
    }

    private fun bytes(file: SavedFile) =
        context.contentResolver.openInputStream(file.uri)!!.use { it.readBytes() }

    private fun assertVideo(file: SavedFile, height: Int) {
        val extractor = MediaExtractor().apply { setDataSource(context, file.uri, null) }
        val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
        val video = formats.single { it.getString(MediaFormat.KEY_MIME) == "video/avc" }
        assertEquals(height, video.getInteger(MediaFormat.KEY_HEIGHT))
        assertTrue(video.getLong(MediaFormat.KEY_DURATION) in 5_500_000L..6_500_000L)
        assertEquals(1, formats.count { it.getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm" })
        extractor.release()
    }

    @Test fun mp4IsSavedExactlyWithoutOverwriting() = runBlocking<Unit> {
        val plan = plan("/clip.mp4")
        assertEquals(RangeSupport.SUPPORTED, plan.info.range)
        assertEquals(Protection.NONE, plan.info.protection)
        val first = saved(enqueue(plan, title = "Klip / uji"))
        assertEquals("Klip _ uji.mp4", first.name)
        assertArrayEquals(server.asset("clip.mp4"), bytes(first))
        assertNotNull(graph.history.existing(first.id))

        val second = saved(enqueue(plan("/clip.mp4?salinan=1"), title = "Klip / uji"))
        assertFalse(first.name == second.name)
        assertArrayEquals(server.asset("clip.mp4"), bytes(first))

        // Data internal dibuang setelah tersimpan, supaya ruang tidak terpakai dua kali.
        withTimeout(20_000) { graph.downloads.items.first { it.isEmpty() } }
    }

    @Test fun mp3IsSavedExactly() = runBlocking<Unit> {
        val plan = plan("/tone.mp3")
        assertEquals(Container.MP3, plan.info.container)
        val file = saved(enqueue(plan))
        assertEquals("audio/mpeg", file.mime)
        assertArrayEquals(server.asset("tone.mp3"), bytes(file))
    }

    @Test fun hlsQualityIsRetriedAndMerged() = runBlocking<Unit> {
        val plan = plan("/master.m3u8")
        assertEquals(listOf(360, 180), plan.qualities.map { it.height })
        server.failSegments.set(2)
        assertVideo(saved(enqueue(plan, plan.qualities.last())), 180)
        assertEquals(0, server.failSegments.get())
        assertTrue(server.requests.none { it.path == "/360_1.ts" })
    }

    @Test fun dashIsMerged() = runBlocking<Unit> {
        val plan = plan("/manifest.mpd")
        assertEquals(Container.DASH, plan.info.container)
        assertEquals(listOf(360, 180), plan.qualities.map { it.height })
        assertVideo(saved(enqueue(plan)), 360)
    }

    @Test fun pauseAndResumeContinueFromSavedBytes() = runBlocking<Unit> {
        val plan = plan("/clip.mp4")
        server.bytesPerSecond = 20_000
        val id = enqueue(plan)
        item(id) { it.bytes > 10_000 }
        withContext(Dispatchers.Main) { graph.downloads.pause(id) }
        item(id) { it.state == Download.STATE_STOPPED }
        server.requests.clear()
        server.bytesPerSecond = null
        withContext(Dispatchers.Main) { graph.downloads.resume(id) }
        assertArrayEquals(server.asset("clip.mp4"), bytes(saved(id)))
        val ranges = server.requests.mapNotNull { it.getHeader("Range") }
        assertTrue("Range setelah lanjut: $ranges", ranges.any { it.removePrefix("bytes=").substringBefore('-').toInt() > 0 })
    }

    @Test fun cancelRemovesEverything() = runBlocking<Unit> {
        val plan = plan("/clip.mp4")
        server.bytesPerSecond = 20_000
        val id = enqueue(plan)
        item(id) { it.bytes > 0 }
        withContext(Dispatchers.Main) {
            graph.exporter.cancel(id)
            graph.downloads.remove(id)
        }
        withTimeout(20_000) { graph.downloads.items.first { it.isEmpty() } }
        assertNull(graph.history.existing(id))
    }

    @Test fun failureExplainsItselfAndCanBeRetried() = runBlocking<Unit> {
        val plan = plan("/clip.mp4")
        server.status = 404
        val id = enqueue(plan)
        val failed = item(id) { it.state == Download.STATE_FAILED }
        assertTrue(failed.error, failed.error!!.contains("404"))
        server.status = null
        withContext(Dispatchers.Main) { graph.downloads.retry(failed) }
        assertArrayEquals(server.asset("clip.mp4"), bytes(saved(id)))
    }

    @Test fun lostConnectionWaitsThenContinues() = runBlocking<Unit> {
        val plan = plan("/clip.mp4")
        try {
            shell("svc wifi disable")
            shell("svc data disable")
            withTimeout(30_000) { while (graph.downloadManager.notMetRequirements == 0) delay(100) }
            val id = enqueue(plan)
            withTimeout(30_000) { graph.downloads.waitingForNetwork.first { it } }
            delay(1_500)
            assertEquals(Download.STATE_QUEUED, graph.downloads.items.value.single { it.id == id }.state)
            shell("svc wifi enable")
            shell("svc data enable")
            assertArrayEquals(server.asset("clip.mp4"), bytes(saved(id)))
            assertFalse(graph.downloads.waitingForNetwork.value)
        } finally {
            shell("svc wifi enable")
            shell("svc data enable")
        }
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }
    }
}
