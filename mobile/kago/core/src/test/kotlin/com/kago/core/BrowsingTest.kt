package com.kago.core

import com.kago.core.NavigationDecision.ALLOW
import com.kago.core.NavigationDecision.ASK
import com.kago.core.NavigationDecision.ASK_EXTERNAL_APP
import com.kago.core.NavigationDecision.IGNORE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowsingTest {
    private val page = "https://www.situs.co.id/nonton"

    private fun main(target: String, gesture: Boolean = false, redirect: Boolean = false, link: String? = null) =
        NavigationPolicy.mainFrame(page, target, gesture, redirect, link)

    @Test fun `same site and redirects are allowed`() {
        assertEquals(ALLOW, main("https://cdn.situs.co.id/x"))
        assertEquals(ALLOW, main("https://iklan.example/", redirect = true))
        assertEquals(ALLOW, NavigationPolicy.mainFrame(null, "https://a.example/", false, false, null))
    }

    @Test fun `public suffix is not treated as the same site`() {
        assertEquals(ASK, main("https://lain.co.id/"))
    }

    @Test fun `cross site needs a tapped link`() {
        val target = "https://lain.example/"
        assertEquals(ALLOW, main(target, gesture = true, link = "https://lain.example"))
        assertEquals(ASK, main(target, gesture = true, link = null))
        assertEquals(ASK, main(target, gesture = true, link = "https://www.situs.co.id/2"))
        assertEquals(ASK, main(target, link = target))
    }

    @Test fun `new window`() {
        assertEquals(ALLOW, NavigationPolicy.newWindow(page, "https://www.situs.co.id/2"))
        assertEquals(ASK, NavigationPolicy.newWindow(page, "https://iklan.example/"))
        assertEquals(IGNORE, NavigationPolicy.newWindow(page, "about:blank"))
    }

    @Test fun `external schemes`() {
        assertEquals(ASK_EXTERNAL_APP, main("mailto:a@b.example", gesture = true))
        assertEquals(IGNORE, main("market://details?id=x"))
        assertEquals(IGNORE, main("file:///sdcard/x", gesture = true))
        assertEquals(IGNORE, main("javascript:alert(1)", gesture = true))
    }

    @Test fun `loop guard trips only on rapid loads`() {
        var now = 0L
        val guard = RedirectLoopGuard(limit = 3, windowMillis = 1000) { now }
        repeat(3) { assertFalse(guard.onPageStarted()) }
        assertTrue(guard.onPageStarted())
        guard.reset()
        repeat(10) { now += 600; assertFalse(guard.onPageStarted()) }
    }

    private fun request(url: String, kind: RequestKind) = ObservedRequest("GET", url, emptyMap(), kind)

    @Test fun `media statuses are separated`() {
        val media = PageMediaClassifier.classify(
            PageSignals(
                requests = listOf(
                    request("https://a.example/f.mp4", RequestKind.MEDIA_FILE),
                    request("https://a.example/s1.ts", RequestKind.SEGMENT),
                    request("https://a.example/m.mpd", RequestKind.MANIFEST),
                ),
                elements = listOf(
                    PlayerElement("audio", "https://a.example/lagu", "audio/mpeg", 65, null),
                    PlayerElement("video", "blob:https://a.example/1", "", null, null),
                ),
                manifestResponses = mapOf("https://a.example/play?id=1" to "application/x-mpegURL; charset=utf-8"),
                usesMediaSource = true,
                blobFiles = setOf("video/mp4"),
                encrypted = true,
            ),
        )
        assertEquals(
            listOf(
                "EME" to MediaStatus.DRM,
                "HLS" to MediaStatus.NEEDS_PROCESSING,
                "DASH" to MediaStatus.NEEDS_PROCESSING,
                "MP4" to MediaStatus.FOUND,
                "MP3" to MediaStatus.FOUND,
                "Blob video/mp4" to MediaStatus.UNSUPPORTED,
            ),
            media.map { it.format to it.status },
        )
        assertEquals("1:05", media.first { it.format == "MP3" }.explanation)
    }

    @Test fun `media source without manifest has no url`() {
        val media = PageMediaClassifier.classify(PageSignals(usesMediaSource = true)).single()
        assertEquals(MediaStatus.UNIDENTIFIED, media.status)
        assertNull(media.url)
        assertTrue(PageMediaClassifier.classify(PageSignals()).isEmpty())
    }

    @Test fun `audio is sniffed from bytes`() {
        fun sniff(vararg bytes: Int) = Sniffer.sniff(ByteArray(bytes.size) { bytes[it].toByte() } + ByteArray(8), null)
        fun sniff(text: String) = Sniffer.sniff(text.toByteArray(Charsets.ISO_8859_1), null)
        fun media(container: Container) = Sniffer.Content.Media(container)
        assertEquals(media(Container.MP3), sniff("ID3\u0004..."))
        assertEquals(media(Container.MP3), sniff(0xFF, 0xFB, 0x90, 0x64))
        assertEquals(media(Container.AAC), sniff(0xFF, 0xF1, 0x50, 0x80))
        assertEquals(media(Container.OGG), sniff("OggS...."))
        assertEquals(media(Container.FLAC), sniff("fLaC...."))
        assertEquals(media(Container.WAV), sniff("RIFF....WAVE"))
        assertEquals(media(Container.M4A), sniff("....ftypM4A "))
        // Teks UTF-16 diawali FF FE dan tidak boleh dikira MP3.
        assertEquals(Sniffer.Content.Other, sniff(0xFF, 0xFE, 0x3C, 0x00))
    }
}
