package com.kago.core

/** Mengenali format dari byte awal, karena ekstensi dan Content-Type sering salah. */
object Sniffer {
    enum class Content { MP4, WEBM, HLS, DASH, HTML, OTHER }

    private val EBML = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    private val MPD_ROOT = Regex("""<(?:[\w.-]+:)?MPD[\s>]""")
    private val HTML_ROOT = Regex("""<(?:!doctype\s+html|html|head|body)[\s>]""", RegexOption.IGNORE_CASE)

    fun sniff(bytes: ByteArray, contentType: String?): Content {
        if (bytes.size >= 8 && String(bytes, 4, 4, Charsets.US_ASCII) in setOf("ftyp", "moov")) {
            return Content.MP4
        }
        if (bytes.size >= 4 && bytes.copyOf(4).contentEquals(EBML)) {
            val header = String(bytes, 0, minOf(bytes.size, 128), Charsets.ISO_8859_1)
            return if ("webm" in header) Content.WEBM else Content.OTHER
        }
        val text = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
            .removePrefix("\uFEFF").trimStart()
        return when {
            text.startsWith("#EXTM3U") -> Content.HLS
            MPD_ROOT.containsMatchIn(text) -> Content.DASH
            HTML_ROOT.containsMatchIn(text) -> Content.HTML
            contentType?.contains("html", ignoreCase = true) == true -> Content.HTML
            else -> Content.OTHER
        }
    }
}
