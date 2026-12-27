package com.kago.core

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer

class MediaDetectorTest {
    private val server = MockWebServer()
    private val files = HashMap<String, ByteArray>()
    private val codes = HashMap<String, Int>()
    private var honorRange = true
    private val detector = MediaDetector(OkHttpClient())

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                codes[path]?.let { code ->
                    val response = MockResponse().setResponseCode(code)
                    return if (code == 302) response.setHeader("Location", "/target/film.mp4") else response
                }
                val data = files[path] ?: return MockResponse().setResponseCode(404)
                val range = request.getHeader("Range")?.removePrefix("bytes=")?.split("-")
                if (!honorRange || range == null) return MockResponse().setBody(Buffer().write(data))
                val from = range[0].toInt()
                val to = minOf(range[1].toInt(), data.size - 1)
                if (from >= data.size) return MockResponse().setResponseCode(416)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $from-$to/${data.size}")
                    .setBody(Buffer().write(data, from, to - from + 1))
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun detect(path: String) = detector.detect(server.url(path))
    private fun media(path: String) = (detect(path) as Detection.Media).info
    private fun text(path: String, body: String) { files[path] = body.toByteArray() }

    private fun box(type: String, vararg body: ByteArray): ByteArray {
        val size = 8 + body.sumOf { it.size }
        val buffer = ByteBuffer.allocate(size).putInt(size).put(type.toByteArray())
        body.forEach(buffer::put)
        return buffer.array()
    }

    private fun mp4(sampleEntry: String): ByteArray {
        val stsd = box("stsd", ByteArray(8), box(sampleEntry, ByteArray(20)))
        val moov = box("moov", box("mvhd", ByteArray(8)),
            box("trak", box("mdia", box("minf", box("stbl", stsd)))))
        // moov di akhir, setelah mdat yang lebih besar dari prefix 64 KB.
        return box("ftyp", ByteArray(8)) + box("mdat", ByteArray(200_000)) + moov
    }

    @Test fun `mp4 without extension with trailing moov`() {
        files["/stream"] = mp4("avc1")
        val info = media("/stream")
        assertEquals(Container.MP4, info.container)
        assertEquals(files["/stream"]!!.size.toLong(), info.contentLength)
        assertEquals(RangeSupport.SUPPORTED, info.range)
        assertEquals(Protection.NONE, info.protection)
        assertNull(info.blockedReason)
    }

    @Test fun `encrypted mp4 is blocked`() {
        files["/e.mp4"] = mp4("encv")
        assertEquals(Protection.ENCRYPTED, media("/e.mp4").protection)
        assertNotNull(media("/e.mp4").blockedReason)
    }

    @Test fun `server ignoring range is reported`() {
        honorRange = false
        files["/f.mp4"] = mp4("avc1")
        val info = media("/f.mp4")
        assertEquals(RangeSupport.NOT_SUPPORTED, info.range)
        assertEquals(files["/f.mp4"]!!.size.toLong(), info.contentLength)
        assertEquals(Protection.UNKNOWN, info.protection)
    }

    @Test fun `redirect uses final url`() {
        codes["/go"] = 302
        files["/target/film.mp4"] = mp4("avc1")
        assertEquals(server.url("/target/film.mp4").toString(), media("/go").url)
    }

    @Test fun `webm by magic bytes`() {
        files["/x"] = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + "....webm....".toByteArray()
        assertEquals(Container.WEBM, media("/x").container)
    }

    @Test fun `hls encryption hidden in second variant is found`() {
        text("/m.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2\nb.m3u8")
        text("/a.m3u8", "#EXTM3U\n#EXTINF:1,\n1.ts\n#EXT-X-ENDLIST")
        text("/b.m3u8", "#EXTM3U\n#EXTINF:1,\n1.ts\n#EXT-X-ENDLIST")
        assertEquals(Protection.NONE, media("/m.m3u8").protection)
        assertNull(media("/m.m3u8").blockedReason)

        text("/b.m3u8", "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:1,\n1.ts\n#EXT-X-ENDLIST")
        assertEquals(Protection.ENCRYPTED, media("/m.m3u8").protection)

        codes["/b.m3u8"] = 403
        assertEquals(Protection.UNKNOWN, media("/m.m3u8").protection)
        assertNotNull(media("/m.m3u8").blockedReason)
    }

    @Test fun `long playlist is read past the prefix`() {
        text("/l.m3u8", "#EXTM3U\n" + "#EXTINF:1,\nseg.ts\n".repeat(8000) + "#EXT-X-ENDLIST")
        assertTrue(files["/l.m3u8"]!!.size > 65536)
        assertEquals(false, media("/l.m3u8").isLive)
    }

    @Test fun `live hls and protected dash are blocked`() {
        text("/live.m3u8", "#EXTM3U\n#EXTINF:1,\n1.ts")
        text("/d.mpd", "<?xml version=\"1.0\"?><MPD><Period><ContentProtection/></Period></MPD>")
        assertTrue(media("/live.m3u8").isLive)
        assertNotNull(media("/live.m3u8").blockedReason)
        assertNotNull(media("/d.mpd").blockedReason)
    }

    @Test fun `html page denied and unknown`() {
        text("/p", "<!doctype html><html><video src=\"/v.mp4\"></video></html>")
        codes["/no"] = 403
        text("/t", "halo")
        assertEquals(listOf(server.url("/v.mp4").toString()), (detect("/p") as Detection.Page).candidates)
        assertEquals(Detection.AccessDenied(403), detect("/no"))
        assertTrue(detect("/t") is Detection.Unsupported)
        assertTrue(detect("/hilang") is Detection.Unsupported)
    }

    @Test fun `requests carry no cookie or referer`() {
        files["/a.mp4"] = mp4("avc1")
        detect("/a.mp4")
        val request = server.takeRequest()
        assertNull(request.getHeader("Cookie"))
        assertNull(request.getHeader("Referer"))
    }
}
