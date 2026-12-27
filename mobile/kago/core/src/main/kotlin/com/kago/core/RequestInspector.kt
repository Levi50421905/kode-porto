package com.kago.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class RequestKind { MANIFEST, MEDIA_FILE, SEGMENT, OTHER }

data class ObservedRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val kind: RequestKind,
)

/**
 * Catatan request yang dibuat halaman, dengan nilai header rahasia disamarkan sebelum disimpan.
 * Aman dipanggil dari thread mana pun (WebView memanggil dari background thread).
 */
class RequestInspector(private val capacity: Int = 300) {
    private val entries = LinkedHashMap<String, ObservedRequest>()

    @Synchronized
    fun record(method: String, url: String, headers: Map<String, String>): ObservedRequest {
        val request = ObservedRequest(method, url, redact(headers), classify(url, headers))
        val key = "$method $url"
        entries.remove(key)
        entries[key] = request
        if (entries.size > capacity) {
            // Buang request biasa lebih dulu agar manifest di awal pemutaran tidak hilang.
            val victim = entries.entries.firstOrNull {
                it.value.kind == RequestKind.OTHER || it.value.kind == RequestKind.SEGMENT
            }?.key ?: entries.keys.first()
            entries.remove(victim)
        }
        return request
    }

    @Synchronized
    fun snapshot(): List<ObservedRequest> = entries.values.toList()

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        private val PLAYER = setOf("video", "audio")
        private val SECRET = setOf("cookie", "authorization", "proxy-authorization")
        private val SECRET_PART = Regex("token|secret|api-?key|csrf|session", RegexOption.IGNORE_CASE)

        fun redact(headers: Map<String, String>): Map<String, String> =
            headers.mapValues { (name, value) ->
                if (name.lowercase() in SECRET || SECRET_PART.containsMatchIn(name)) "•••" else value
            }

        fun classify(url: String, headers: Map<String, String>): RequestKind {
            val path = url.toHttpUrlOrNull()?.encodedPath ?: return RequestKind.OTHER
            val destination = headers.entries
                .firstOrNull { it.key.equals("Sec-Fetch-Dest", ignoreCase = true) }?.value
            return when (path.substringAfterLast('/').substringAfterLast('.', "").lowercase()) {
                "m3u8", "mpd" -> RequestKind.MANIFEST
                "mp4", "m4v", "webm", "mp3", "ogg", "oga", "opus", "flac", "wav" -> RequestKind.MEDIA_FILE
                "ts", "m4s", "cmfv", "cmfa" -> RequestKind.SEGMENT
                // Bisa berkas audio utuh, bisa juga potongan HLS/DASH; tujuan request membedakannya.
                "m4a", "aac" -> if (destination in PLAYER) RequestKind.MEDIA_FILE else RequestKind.SEGMENT
                else -> if (destination in PLAYER) RequestKind.MEDIA_FILE else RequestKind.OTHER
            }
        }
    }
}
