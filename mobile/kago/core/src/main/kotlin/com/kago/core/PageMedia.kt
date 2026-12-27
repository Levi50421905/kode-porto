package com.kago.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class MediaStatus(val label: String) {
    FOUND("Media ditemukan"),
    NEEDS_PROCESSING("Perlu diproses"),
    UNIDENTIFIED("Belum dapat diidentifikasi"),
    DRM("Terindikasi DRM"),
    UNSUPPORTED("Tidak didukung"),
}

/** Elemen `<video>`/`<audio>` seperti yang dilaporkan halaman. */
data class PlayerElement(
    val tag: String,
    val src: String,
    val mime: String,
    val seconds: Int?,
    val height: Int?,
)

data class PageSignals(
    val requests: List<ObservedRequest> = emptyList(),
    val elements: List<PlayerElement> = emptyList(),
    /** URL yang responsnya ber-Content-Type manifest, walau tanpa ekstensi. */
    val manifestResponses: Map<String, String> = emptyMap(),
    val usesMediaSource: Boolean = false,
    val codecs: Set<String> = emptySet(),
    val blobFiles: Set<String> = emptySet(),
    val encrypted: Boolean = false,
)

/** [url] null berarti media terdeteksi tetapi tidak punya alamat yang bisa diperiksa. */
data class PageMedia(
    val url: String?,
    val format: String,
    val status: MediaStatus,
    val explanation: String,
)

/** Menyimpulkan media dari sinyal halaman. Hasilnya petunjuk; [MediaDetector] yang memastikan. */
object PageMediaClassifier {
    private val EXTENSIONS = mapOf(
        "m3u8" to "HLS", "mpd" to "DASH", "mp4" to "MP4", "m4v" to "MP4", "webm" to "WebM",
        "mp3" to "MP3", "m4a" to "M4A", "aac" to "AAC", "ogg" to "OGG", "oga" to "OGG",
        "opus" to "Opus", "flac" to "FLAC", "wav" to "WAV",
    )
    private val MANIFESTS = setOf("HLS", "DASH")

    fun classify(signals: PageSignals): List<PageMedia> {
        val found = LinkedHashMap<String, PageMedia>()
        fun add(url: String, format: String, detail: String = "") {
            if (url.toHttpUrlOrNull() == null || found[url]?.format in MANIFESTS) return
            val manifest = format in MANIFESTS
            found[url] = PageMedia(
                url = url,
                format = format,
                status = if (manifest) MediaStatus.NEEDS_PROCESSING else MediaStatus.FOUND,
                explanation = if (manifest) "Stream bersegmen; pilih kualitas lalu digabung menjadi MP4"
                else detail.ifEmpty { "Berkas langsung" },
            )
        }

        signals.manifestResponses.forEach { (url, mime) -> add(url, fromMime(mime) ?: "HLS") }
        signals.requests.filter { it.method == "GET" }.sortedBy { it.kind }.forEach {
            if (it.kind == RequestKind.MANIFEST || it.kind == RequestKind.MEDIA_FILE) {
                add(it.url, fromUrl(it.url) ?: "Media")
            }
        }
        signals.elements.forEach {
            add(it.src, fromUrl(it.src) ?: fromMime(it.mime) ?: if (it.tag == "audio") "Audio" else "Video", detail(it))
        }

        val result = found.values.sortedByDescending { it.format in MANIFESTS }.toMutableList()
        if (signals.usesMediaSource && result.none { it.format in MANIFESTS }) {
            val codecs = signals.codecs.joinToString().ifEmpty { "codec tidak diketahui" }
            result += PageMedia(
                null, "MediaSource", MediaStatus.UNIDENTIFIED,
                "Pemutar menyusun video di memori ($codecs) dan manifest-nya tidak terlihat",
            )
        }
        signals.blobFiles.forEach {
            result += PageMedia(
                null, "Blob $it", MediaStatus.UNSUPPORTED,
                "Berkas dibuat di memori halaman dan tidak punya URL unduhan",
            )
        }
        if (signals.encrypted) {
            result.add(
                0,
                PageMedia(
                    null, "EME", MediaStatus.DRM,
                    "Pemutar meminta kunci dekripsi. Media terenkripsi tidak akan diunduh",
                ),
            )
        }
        return result
    }

    fun fromUrl(url: String): String? = url.toHttpUrlOrNull()?.pathSegments?.last()
        ?.substringAfterLast('.', "")?.lowercase()?.let(EXTENSIONS::get)

    fun fromMime(mime: String): String? = when (val type = mime.substringBefore(';').trim().lowercase()) {
        "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl" -> "HLS"
        "application/dash+xml" -> "DASH"
        "audio/mpeg", "audio/mp3" -> "MP3"
        "audio/mp4", "audio/x-m4a" -> "M4A"
        "video/mp4", "video/webm", "audio/webm", "audio/ogg", "audio/aac", "audio/flac", "audio/wav" ->
            type.substringAfter('/').uppercase()
        else -> null
    }

    private fun detail(element: PlayerElement): String = listOfNotNull(
        element.height?.takeIf { it > 0 }?.let { "${it}p" },
        element.seconds?.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60, it % 60) },
    ).joinToString(" · ")
}
