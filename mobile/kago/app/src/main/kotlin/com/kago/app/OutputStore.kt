package com.kago.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.RequiresApi
import java.io.IOException
import java.io.OutputStream

/**
 * Berkas tujuan di penyimpanan bersama: folder SAF pilihan pengguna, atau `Download/Kago` lewat
 * MediaStore. Nama yang sama diberi nomor oleh sistem, jadi berkas lama tidak pernah tertimpa.
 */
class OutputStore(private val context: Context, private val settings: Settings) {
    private val resolver = context.contentResolver

    class Target internal constructor(
        val uri: Uri,
        val open: () -> OutputStream,
        /** Membuat berkas terlihat oleh aplikasi lain. */
        val commit: () -> Unit,
        /** Menghapus berkas yang belum selesai. */
        val abort: () -> Unit,
    )

    @Throws(IOException::class)
    fun create(name: String, mime: String): Target {
        val folder = settings.exportFolder
        return when {
            folder != null -> inFolder(folder, name, mime)
            Build.VERSION.SDK_INT >= 29 -> inDownloads(name, mime)
            else -> throw IOException("Pilih folder simpan dulu; Android versi ini memerlukannya.")
        }
    }

    private fun inFolder(folder: Uri, name: String, mime: String): Target {
        val permitted = resolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }
        if (!permitted) throw IOException("Izin folder simpan sudah dicabut. Pilih folder lagi.")
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            folder, DocumentsContract.getTreeDocumentId(folder),
        )
        val uri = DocumentsContract.createDocument(resolver, parent, mime, name)
            ?: throw IOException("Folder simpan menolak berkas baru.")
        return Target(uri, { open(uri) }, {}, { DocumentsContract.deleteDocument(resolver, uri) })
    }

    @RequiresApi(29)
    private fun inDownloads(name: String, mime: String): Target {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Kago")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Folder Download menolak berkas baru.")
        val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        return Target(
            uri,
            { open(uri) },
            { resolver.update(uri, publish, null, null) },
            { resolver.delete(uri, null, null) },
        )
    }

    private fun open(uri: Uri): OutputStream =
        resolver.openOutputStream(uri, "w") ?: throw IOException("Berkas tujuan tidak bisa dibuka.")

    /** Nama dan ukuran akhir; sistem mungkin menambahkan nomor pada nama. */
    fun describe(uri: Uri): Pair<String, Long>? = resolver.query(
        uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null,
    )?.use { if (it.moveToFirst()) it.getString(0) to it.getLong(1) else null }
}
