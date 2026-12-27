package com.kago.app

import android.system.ErrnoException
import android.system.OsConstants
import androidx.media3.common.ParserException
import androidx.media3.datasource.HttpDataSource
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Menerjemahkan penyebab teknis menjadi pesan yang bisa ditindaklanjuti. */
object DownloadErrors {
    fun describe(error: Throwable?): String {
        val causes = generateSequence(error) { it.cause }.take(10).toList()
        return causes.firstNotNullOfOrNull(::known)
            ?: causes.lastOrNull()?.let { it.message ?: it.javaClass.simpleName }
            ?: "Penyebab tidak diketahui. Coba lagi."
    }

    fun http(code: Int): String = when (code) {
        401, 403 -> "Server menolak permintaan langsung (HTTP $code). Media ini mungkin perlu login, " +
            "hanya dilayani untuk pemutar situsnya, atau tautannya kedaluwarsa. Kago tidak melewati pembatasan ini."
        404, 410 -> "Berkas sudah tidak ada di server (HTTP $code)."
        429 -> "Server membatasi jumlah permintaan (HTTP 429). Tunggu sebentar lalu coba lagi."
        451 -> "Media tidak tersedia karena alasan hukum (HTTP 451)."
        in 500..599 -> "Server sedang bermasalah (HTTP $code). Coba lagi nanti."
        else -> "Server menjawab HTTP $code."
    }

    private fun known(error: Throwable): String? = when (error) {
        is HttpDataSource.InvalidResponseCodeException -> http(error.responseCode)
        is UnknownHostException -> "Server tidak ditemukan. Periksa alamat dan koneksi internet."
        is SocketTimeoutException -> "Server terlalu lama merespons."
        is ConnectException -> "Tidak bisa terhubung ke server."
        is SSLException -> "Koneksi aman ke server gagal."
        is ParserException -> "Isi manifest atau media rusak."
        is ErrnoException -> if (error.errno == OsConstants.ENOSPC) "Ruang penyimpanan penuh." else null
        else -> null
    }
}
