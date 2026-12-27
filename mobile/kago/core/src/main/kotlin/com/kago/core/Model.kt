package com.kago.core

enum class Container(val mimeType: String, val extension: String) {
    MP4("video/mp4", "mp4"),
    WEBM("video/webm", "webm"),
    HLS("application/x-mpegURL", "m3u8"),
    DASH("application/dash+xml", "mpd"),
    M4A("audio/mp4", "m4a"),
    MP3("audio/mpeg", "mp3"),
    AAC("audio/aac", "aac"),
    OGG("audio/ogg", "ogg"),
    FLAC("audio/flac", "flac"),
    WAV("audio/x-wav", "wav");

    val isAdaptive: Boolean get() = this == HLS || this == DASH
}

enum class Protection {
    /** Semua bagian yang relevan sudah diperiksa dan tidak ada tanda enkripsi. */
    NONE,

    /** Terenkripsi atau ber-DRM. Kago tidak mengunduhnya. */
    ENCRYPTED,

    /** Pemeriksaan tidak bisa dituntaskan. */
    UNKNOWN,
}

data class MediaInfo(
    val url: String,
    val container: Container,
    val title: String,
    val contentLength: Long?,
    val range: RangeSupport,
    val protection: Protection,
    val isLive: Boolean,
) {
    /** Null berarti boleh diunduh; selain itu berisi alasan penolakan. */
    val blockedReason: String?
        get() = when {
            protection == Protection.ENCRYPTED -> "Media terenkripsi atau ber-DRM"
            isLive -> "Siaran langsung belum didukung"
            container.isAdaptive && protection == Protection.UNKNOWN ->
                "Status proteksi manifest tidak bisa dipastikan"
            else -> null
        }
}

sealed interface Detection {
    data class Media(val info: MediaInfo) : Detection

    /** Halaman web. [candidates] diambil dari markup; bisa kosong bila pemutar dijalankan JavaScript. */
    data class Page(val url: String, val candidates: List<String>) : Detection

    data class AccessDenied(val code: Int) : Detection

    data class Unsupported(val reason: String) : Detection
}
