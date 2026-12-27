package com.kago.core

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Mendeteksi media dari URL apa pun berdasarkan isi respons, bukan daftar situs.
 *
 * Request dikirim apa adanya: tidak ada cookie, Referer, atau kredensial yang ditiru.
 * 401/403 dilaporkan sebagai akses ditolak. Semua fungsi bersifat blocking.
 */
class MediaDetector(private val client: OkHttpClient) {

    @Throws(IOException::class)
    fun detect(url: HttpUrl): Detection {
        val head = fetch(url, 0, PREFIX_BYTES)
        when (head.code) {
            200, 206 -> Unit
            401, 403, 451 -> return Detection.AccessDenied(head.code)
            else -> return Detection.Unsupported("Server menjawab HTTP ${head.code}")
        }
        return when (val content = Sniffer.sniff(head.bytes, head.contentType)) {
            is Sniffer.Content.Media -> when (content.container) {
                Container.HLS -> hls(head)
                Container.DASH -> dash(head)
                else -> progressive(head, content.container)
            }
            Sniffer.Content.Html -> {
                val html = fullText(head, truncate = true).orEmpty()
                Detection.Page(
                    head.url.toString(),
                    PageExtractor.extract(html, head.url.toString()),
                )
            }
            Sniffer.Content.Other -> Detection.Unsupported(
                "Format tidak dikenali (${head.contentType ?: "tanpa Content-Type"})"
            )
        }
    }

    private fun progressive(head: Fetched, container: Container): Detection {
        val protection = when (container) {
            Container.MP4, Container.M4A ->
                Mp4Protection.inspect(head.total) { offset, length -> read(head, offset, length) }
            Container.WEBM -> Protection.UNKNOWN
            // Format audio polos ini tidak punya mekanisme enkripsi standar.
            else -> Protection.NONE
        }
        return media(head, container, protection, isLive = false)
    }

    private fun read(head: Fetched, offset: Long, length: Int): ByteArray? {
        val end = offset + length
        if (end <= head.bytes.size) return head.bytes.copyOfRange(offset.toInt(), end.toInt())
        if (head.range != RangeSupport.SUPPORTED) return null
        val part = runCatching { fetch(head.url, offset, length.toLong()) }.getOrNull()
        return part?.takeIf { it.rangeStart == offset }?.bytes
    }

    private fun hls(head: Fetched): Detection {
        val text = fullText(head) ?: return Detection.Unsupported("Playlist HLS terlalu besar")
        val root = HlsPlaylist.parse(head.url, text)
        var protection = if (root.isEncrypted) Protection.ENCRYPTED else Protection.NONE
        var live = root.isLive

        // Kunci umumnya ditulis di media playlist, jadi setiap varian harus diperiksa.
        if (root.isMaster && protection == Protection.NONE) {
            if (root.children.isEmpty() || root.children.size > MAX_HLS_CHILDREN) {
                protection = Protection.UNKNOWN
            }
            for (child in root.children.take(MAX_HLS_CHILDREN)) {
                val playlist = playlist(child)
                if (playlist == null) {
                    protection = Protection.UNKNOWN
                    continue
                }
                live = live || playlist.isLive
                if (playlist.isEncrypted) {
                    protection = Protection.ENCRYPTED
                    break
                }
            }
        }
        return media(head, Container.HLS, protection, live)
    }

    private fun playlist(url: HttpUrl): HlsPlaylist? = runCatching {
        val response = fetch(url, 0, PREFIX_BYTES)
        if (response.code != 200 && response.code != 206) return null
        if (Sniffer.sniff(response.bytes, null) != Sniffer.Content.Media(Container.HLS)) return null
        fullText(response)?.let { HlsPlaylist.parse(response.url, it) }
    }.getOrNull()

    private fun dash(head: Fetched): Detection {
        val manifest = fullText(head)?.let(DashManifest::parse)
            ?: return Detection.Unsupported("Manifest DASH tidak bisa dibaca")
        val protection = if (manifest.isEncrypted) Protection.ENCRYPTED else Protection.NONE
        return media(head, Container.DASH, protection, manifest.isLive)
    }

    private fun media(head: Fetched, container: Container, protection: Protection, isLive: Boolean) =
        Detection.Media(
            MediaInfo(
                url = head.url.toString(),
                container = container,
                title = FileNames.fromUrl(head.url),
                contentLength = head.total.takeUnless { container.isAdaptive },
                range = head.range,
                protection = protection,
                isLive = isLive,
            )
        )

    /** Isi lengkap sebagai teks. Null bila melewati batas, kecuali [truncate]. */
    private fun fullText(head: Fetched, truncate: Boolean = false): String? {
        if (head.isComplete) return head.bytes.toString(Charsets.UTF_8)
        val request = Request.Builder().url(head.url).build()
        return client.newCall(request).execute().use { response ->
            if (response.code != 200) return null
            val (bytes, complete) = response.readUpTo(MAX_TEXT_BYTES)
            if (complete || truncate) bytes.toString(Charsets.UTF_8) else null
        }
    }

    private fun fetch(url: HttpUrl, offset: Long, length: Long): Fetched {
        val request = Request.Builder().url(url)
            .header("Range", "bytes=$offset-${offset + length - 1}")
            .build()
        return client.newCall(request).execute().use { response ->
            val (bytes, bodyEnded) = response.readUpTo(length)
            val range = response.contentRange()
            val total = response.totalLength()
            Fetched(
                url = response.request.url,
                code = response.code,
                contentType = response.header("Content-Type"),
                bytes = bytes,
                total = total,
                range = if (range != null) RangeSupport.SUPPORTED else RangeSupport.NOT_SUPPORTED,
                rangeStart = range?.start ?: 0,
                isComplete = if (response.code == 206) {
                    total != null && bytes.size.toLong() == total
                } else {
                    bodyEnded
                },
            )
        }
    }

    private fun Response.readUpTo(limit: Long): Pair<ByteArray, Boolean> {
        val source = body?.source() ?: return ByteArray(0) to true
        val hasMore = source.request(limit + 1)
        return source.buffer.readByteArray(minOf(limit, source.buffer.size)) to !hasMore
    }

    private class Fetched(
        val url: HttpUrl,
        val code: Int,
        val contentType: String?,
        val bytes: ByteArray,
        val total: Long?,
        val range: RangeSupport,
        val rangeStart: Long,
        val isComplete: Boolean,
    )

    private companion object {
        const val PREFIX_BYTES = 64L * 1024
        const val MAX_TEXT_BYTES = 8L * 1024 * 1024
        const val MAX_HLS_CHILDREN = 40
    }
}
