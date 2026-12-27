package com.kago.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Hasil membaca teks yang ditempel atau dibagikan pengguna. */
sealed interface InputUrl {
    data class Http(val url: HttpUrl) : InputUrl

    /** `blob:` hanya berlaku di dalam halaman yang membuatnya, jadi tidak bisa diunduh langsung. */
    data class Blob(val origin: String) : InputUrl

    data class Invalid(val reason: String) : InputUrl

    companion object {
        private val HTTP = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

        fun parse(text: String): InputUrl {
            val trimmed = text.trim()
            if (trimmed.startsWith("blob:", ignoreCase = true)) {
                return Blob(trimmed.substring(5).toHttpUrlOrNull()?.origin() ?: "tidak diketahui")
            }
            val candidate = HTTP.find(trimmed)?.value?.trimEnd('.', ',', ';', '!')
                ?: trimmed.takeIf { BARE_HOST.matches(it) }?.let { "https://$it" }
                ?: return Invalid("Tidak ada URL HTTP/HTTPS di teks ini")
            return candidate.toHttpUrlOrNull()?.let(::Http) ?: Invalid("Format URL tidak valid")
        }

        private val BARE_HOST = Regex("""[\w-]+(\.[\w-]+)+(:\d+)?(/\S*)?""")
    }
}

fun HttpUrl.origin(): String {
    val portPart = if (port == HttpUrl.defaultPort(scheme)) "" else ":$port"
    return "$scheme://$host$portPart"
}
