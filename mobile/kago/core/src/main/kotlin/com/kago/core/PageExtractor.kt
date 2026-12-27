package com.kago.core

import org.jsoup.Jsoup

/** Mengambil media yang dideklarasikan halaman di markup standar. Tidak menjalankan JavaScript. */
object PageExtractor {
    private val MEDIA_LINK = Regex("""\.(mp4|m4v|webm|m3u8|mpd|mp3|m4a|aac|ogg|oga|opus|flac|wav)(?:[?#].*)?$""", RegexOption.IGNORE_CASE)
    private const val MAX_CANDIDATES = 50

    fun extract(html: String, baseUrl: String): List<String> {
        val document = Jsoup.parse(html, baseUrl)
        val urls = LinkedHashSet<String>()

        document.select("video[src], video source[src], audio[src], audio source[src]").mapTo(urls) { it.absUrl("src") }
        document.select(
            "meta[property=og:video], meta[property=og:video:url], " +
                "meta[property=og:video:secure_url], meta[name=twitter:player:stream]"
        ).mapTo(urls) { it.absUrl("content") }
        document.select("a[href], link[as=video][href]")
            .map { it.absUrl("href") }
            .filterTo(urls) { MEDIA_LINK.containsMatchIn(it) }

        return urls.filter { it.startsWith("http://") || it.startsWith("https://") }
            .take(MAX_CANDIDATES)
    }
}
