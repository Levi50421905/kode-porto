package com.kago.core

import okhttp3.Response

enum class RangeSupport { SUPPORTED, NOT_SUPPORTED }

/** Bentuk header `Content-Range: bytes 0-99/1234`. [total] null bila server mengirim `*`. */
data class ContentRange(val start: Long, val end: Long, val total: Long?) {
    companion object {
        private val PATTERN = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

        fun parse(header: String?): ContentRange? {
            val match = PATTERN.matchEntire(header?.trim() ?: return null) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull()
            if (end < start || (total != null && end >= total)) return null
            return ContentRange(start, end, total)
        }
    }
}

/** Hanya 206 dengan Content-Range valid yang dianggap bukti; `Accept-Ranges` saja bisa keliru. */
internal fun Response.contentRange(): ContentRange? =
    if (code == 206) ContentRange.parse(header("Content-Range")) else null

internal fun Response.totalLength(): Long? = when (code) {
    206 -> contentRange()?.total
    200 -> header("Content-Length")?.toLongOrNull()
    else -> null
}
