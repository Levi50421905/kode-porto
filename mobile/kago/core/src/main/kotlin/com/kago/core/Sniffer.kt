package com.kago.core

/** Mengenali format dari byte awal, karena ekstensi dan Content-Type sering salah. */
object Sniffer {
    sealed interface Content {
        data class Media(val container: Container) : Content
        data object Html : Content
        data object Other : Content
    }

    private val EBML = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
    private val MPD_ROOT = Regex("""<(?:[\w.-]+:)?MPD[\s>]""")
    private val HTML_ROOT = Regex("""<(?:!doctype\s+html|html|head|body)[\s>]""", RegexOption.IGNORE_CASE)

    fun sniff(bytes: ByteArray, contentType: String?): Content {
        binary(bytes)?.let { return Content.Media(it) }
        val text = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
            .removePrefix("\uFEFF").trimStart()
        return when {
            text.startsWith("#EXTM3U") -> Content.Media(Container.HLS)
            MPD_ROOT.containsMatchIn(text) -> Content.Media(Container.DASH)
            HTML_ROOT.containsMatchIn(text) -> Content.Html
            contentType?.contains("html", ignoreCase = true) == true -> Content.Html
            else -> Content.Other
        }
    }

    private fun binary(bytes: ByteArray): Container? {
        fun ascii(at: Int, length: Int) =
            if (bytes.size >= at + length) String(bytes, at, length, Charsets.US_ASCII) else ""

        return when {
            ascii(4, 4) == "ftyp" ->
                if (ascii(8, 4) in setOf("M4A ", "M4B ")) Container.M4A else Container.MP4
            ascii(4, 4) == "moov" -> Container.MP4
            bytes.size >= 4 && bytes.copyOf(4).contentEquals(EBML) -> Container.WEBM.takeIf {
                "webm" in String(bytes, 0, minOf(bytes.size, 128), Charsets.ISO_8859_1)
            }
            ascii(0, 4) == "OggS" -> Container.OGG
            ascii(0, 4) == "fLaC" -> Container.FLAC
            ascii(0, 4) == "RIFF" && ascii(8, 4) == "WAVE" -> Container.WAV
            ascii(0, 3) == "ID3" -> Container.MP3
            else -> audioFrame(bytes)
        }
    }

    /** Header frame ADTS (AAC) atau MPEG Audio Layer III tanpa tag ID3. */
    private fun audioFrame(bytes: ByteArray): Container? {
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte()) return null
        val second = bytes[1].toInt() and 0xFF
        val third = bytes[2].toInt() and 0xFF
        if (second and 0xF6 == 0xF0) return Container.AAC
        val layer3 = second and 0xE6 == 0xE2
        val reservedVersion = second and 0x18 == 0x08
        val bitrate = third shr 4
        val reservedRate = third and 0x0C == 0x0C
        return Container.MP3.takeIf { layer3 && !reservedVersion && bitrate in 1..14 && !reservedRate }
    }
}
