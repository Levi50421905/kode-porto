package com.kago.core

import okhttp3.HttpUrl

object FileNames {
    private val ILLEGAL = Regex("""[\\/:*?"<>|\p{Cntrl}]+""")
    private const val MAX_LENGTH = 100

    fun fromUrl(url: HttpUrl): String {
        val last = url.pathSegments.lastOrNull(String::isNotBlank).orEmpty()
        return sanitize(last.substringBeforeLast('.', last)).ifEmpty { sanitize(url.host) }
    }

    fun sanitize(name: String): String =
        name.replace(ILLEGAL, "_").trim(' ', '.').take(MAX_LENGTH).trim(' ', '.')
}
