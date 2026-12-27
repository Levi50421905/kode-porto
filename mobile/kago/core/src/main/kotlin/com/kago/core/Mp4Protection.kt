package com.kago.core

import java.nio.ByteBuffer

/** Mencari sample entry terenkripsi (`encv`/`enca`) dan `pssh` di dalam box `moov`. */
internal object Mp4Protection {
    private const val MAX_BOXES = 64
    private const val MAX_MOOV = 16L * 1024 * 1024
    private val PARENTS = setOf("trak", "mdia", "minf", "stbl")

    data class Box(val type: String, val headerSize: Int, val size: Long)

    /** @param read mengambil maksimal `length` byte mulai `offset`; null bila tidak tersedia. */
    fun inspect(total: Long?, read: (offset: Long, length: Int) -> ByteArray?): Protection {
        var offset = 0L
        repeat(MAX_BOXES) {
            if (total != null && offset >= total) return Protection.UNKNOWN
            val box = read(offset, 16)?.let { header(it, 0) } ?: return Protection.UNKNOWN
            if (box.type == "moov") {
                if (box.size !in box.headerSize..MAX_MOOV) return Protection.UNKNOWN
                val moov = read(offset, box.size.toInt())
                if (moov == null || moov.size < box.size) return Protection.UNKNOWN
                val encrypted = hasEncryption(moov, box.headerSize, moov.size)
                return if (encrypted) Protection.ENCRYPTED else Protection.NONE
            }
            if (box.size < box.headerSize) return Protection.UNKNOWN
            offset += box.size
        }
        return Protection.UNKNOWN
    }

    private fun hasEncryption(data: ByteArray, start: Int, end: Int): Boolean {
        var position = start
        while (position + 8 <= end) {
            val box = header(data, position) ?: return false
            if (box.size < box.headerSize || box.size > end - position) return false
            val body = position + box.headerSize
            val boxEnd = position + box.size.toInt()
            when (box.type) {
                "pssh", "encv", "enca" -> return true
                // stsd: version/flags (4) + entry_count (4), lalu daftar sample entry.
                "stsd" -> if (hasEncryption(data, body + 8, boxEnd)) return true
                in PARENTS -> if (hasEncryption(data, body, boxEnd)) return true
            }
            position = boxEnd
        }
        return false
    }

    private fun header(data: ByteArray, at: Int): Box? {
        if (data.size - at < 8) return null
        val buffer = ByteBuffer.wrap(data, at, data.size - at)
        val size = buffer.int.toLong() and 0xFFFFFFFFL
        val type = String(data, at + 4, 4, Charsets.US_ASCII)
        if (size != 1L) return Box(type, 8, size)
        if (data.size - at < 16) return null
        return Box(type, 16, buffer.getLong(at + 8))
    }
}
