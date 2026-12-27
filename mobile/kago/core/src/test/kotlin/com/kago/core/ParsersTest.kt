package com.kago.core

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    @Test fun `input reads url inside shared text`() {
        val result = InputUrl.parse("Lihat ini: https://a.example/v.mp4?x=1, bagus") as InputUrl.Http
        assertEquals("https://a.example/v.mp4?x=1", result.url.toString())
    }

    @Test fun `input accepts bare host and rejects noise`() {
        assertEquals("https://a.example/v", (InputUrl.parse("a.example/v") as InputUrl.Http).url.toString())
        assertTrue(InputUrl.parse("halo dunia") is InputUrl.Invalid)
        assertTrue(InputUrl.parse("") is InputUrl.Invalid)
    }

    @Test fun `input identifies blob url`() {
        assertEquals(
            InputUrl.Blob("https://a.example:8443"),
            InputUrl.parse("blob:https://a.example:8443/0b1c-22"),
        )
    }

    @Test fun `content range`() {
        assertEquals(ContentRange(0, 99, 1234), ContentRange.parse("bytes 0-99/1234"))
        assertEquals(ContentRange(5, 9, null), ContentRange.parse("bytes 5-9/*"))
        assertNull(ContentRange.parse("bytes 10-5/20"))
        assertNull(ContentRange.parse("bytes 0-20/20"))
        assertNull(ContentRange.parse(null))
    }

    @Test fun `hls master collects variants and renditions`() {
        val playlist = HlsPlaylist.parse(
            "https://a.example/x/master.m3u8".toHttpUrl(),
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="x, y",URI="audio/en.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="s",NAME="id",URI="sub/id.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO="a"
            low.m3u8

            #EXT-X-STREAM-INF:BANDWIDTH=2
            # komentar
            https://b.example/high.m3u8
            """.trimIndent(),
        )
        assertTrue(playlist.isMaster)
        assertFalse(playlist.isLive)
        assertEquals(
            listOf(
                "https://a.example/x/audio/en.m3u8",
                "https://a.example/x/low.m3u8",
                "https://b.example/high.m3u8",
            ),
            playlist.children.map { it.toString() },
        )
    }

    @Test fun `hls key method decides encryption`() {
        fun encrypted(key: String) = HlsPlaylist.parse(
            "https://a.example/".toHttpUrl(), "#EXTM3U\n$key\n#EXTINF:1,\na.ts\n#EXT-X-ENDLIST",
        ).isEncrypted
        assertFalse(encrypted("#EXT-X-KEY:METHOD=NONE"))
        assertTrue(encrypted("#EXT-X-KEY:METHOD=AES-128,URI=\"k?METHOD=NONE\""))
        assertTrue(encrypted("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\""))
    }

    @Test fun `dash protection live and doctype`() {
        assertFalse(DashManifest.parse("<MPD type=\"static\"><Period/></MPD>")!!.isEncrypted)
        assertTrue(DashManifest.parse("<MPD><Period><ContentProtection/></Period></MPD>")!!.isEncrypted)
        assertTrue(DashManifest.parse("<m:MPD xmlns:m=\"u\" type=\"dynamic\"/>")!!.isLive)
        assertNull(DashManifest.parse("<!DOCTYPE x><MPD/>"))
        assertNull(DashManifest.parse("<MPD>"))
    }

    @Test fun `page extracts declared media only`() {
        val found = PageExtractor.extract(
            """
            <html><head><meta property="og:video" content="/og.mp4"></head><body>
            <video src="blob:https://a.example/1"></video>
            <video><source src="v.webm"></video>
            <a href="/film.m3u8?t=1">x</a><a href="/about">y</a></body></html>
            """, "https://a.example/p/",
        )
        assertEquals(
            listOf("https://a.example/p/v.webm", "https://a.example/og.mp4", "https://a.example/film.m3u8?t=1"),
            found,
        )
    }

    @Test fun `file names are safe`() {
        assertEquals("film saya", FileNames.fromUrl("https://a.example/film%20saya.mp4".toHttpUrl()))
        assertEquals("a.example", FileNames.fromUrl("https://a.example/".toHttpUrl()))
        assertEquals("_etc_x", FileNames.sanitize("../etc/x"))
    }

    @Test fun `inspector redacts secrets and keeps manifests`() {
        val inspector = RequestInspector(capacity = 3)
        inspector.record("GET", "https://a.example/m.m3u8", mapOf("Cookie" to "id=1", "Accept" to "*/*"))
        repeat(10) { inspector.record("GET", "https://a.example/$it.ts", emptyMap()) }
        inspector.record("GET", "https://a.example/f", mapOf("sec-fetch-dest" to "video"))
        val snapshot = inspector.snapshot()
        assertEquals(3, snapshot.size)
        assertEquals(mapOf("Cookie" to "•••", "Accept" to "*/*"), snapshot.first().headers)
        assertEquals(
            listOf(RequestKind.MANIFEST, RequestKind.SEGMENT, RequestKind.MEDIA_FILE), snapshot.map { it.kind },
        )
    }
}
