package com.kago.core

import okhttp3.HttpUrl

/** Bagian playlist HLS yang dibutuhkan untuk menilai enkripsi, status live, dan playlist turunan. */
class HlsPlaylist private constructor(
    val isMaster: Boolean,
    val isEncrypted: Boolean,
    val isLive: Boolean,
    val children: List<HttpUrl>,
) {
    companion object {
        private val ATTRIBUTE = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

        fun parse(base: HttpUrl, text: String): HlsPlaylist {
            val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }
            val children = LinkedHashSet<HttpUrl>()
            var encrypted = false

            lines.forEachIndexed { index, line ->
                when {
                    line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-SESSION-KEY:") ->
                        if (attributes(line)["METHOD"] != "NONE") encrypted = true

                    line.startsWith("#EXT-X-STREAM-INF:") ->
                        lines.drop(index + 1).firstOrNull { !it.startsWith("#") }
                            ?.let(base::resolve)?.let(children::add)

                    line.startsWith("#EXT-X-MEDIA:") ->
                        // Subtitle tidak ikut diunduh, jadi tidak boleh menggagalkan pemeriksaan.
                        attributes(line).takeIf { it["TYPE"] != "SUBTITLES" }
                            ?.get("URI")?.let(base::resolve)?.let(children::add)
                }
            }
            return HlsPlaylist(
                isMaster = isMaster,
                isEncrypted = encrypted,
                isLive = !isMaster && "#EXT-X-ENDLIST" !in lines,
                children = children.toList(),
            )
        }

        private fun attributes(line: String): Map<String, String> =
            ATTRIBUTE.findAll(line.substringAfter(':'))
                .associate { it.groupValues[1] to it.groupValues[2].trim('"') }
    }
}
