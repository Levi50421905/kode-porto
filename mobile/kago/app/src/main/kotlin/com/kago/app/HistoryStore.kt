package com.kago.app

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Berkas yang sudah tersimpan di penyimpanan bersama. [id] adalah URL sumbernya. */
data class SavedFile(
    val id: String,
    val name: String,
    val detail: String,
    val mime: String,
    val size: Long,
    val uri: Uri,
)

class HistoryStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val _files = MutableStateFlow(read())
    val files: StateFlow<List<SavedFile>> = _files.asStateFlow()

    fun add(file: SavedFile) = write(listOf(file) + _files.value.filterNot { it.id == file.id })

    fun remove(id: String) = write(_files.value.filterNot { it.id == id })

    /** Catatan untuk [id] bila berkasnya masih ada; catatan basi sekaligus dibersihkan. */
    fun existing(id: String): SavedFile? {
        val file = _files.value.firstOrNull { it.id == id } ?: return null
        val exists = runCatching {
            context.contentResolver.openFileDescriptor(file.uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
        if (!exists) remove(id)
        return file.takeIf { exists }
    }

    private fun write(files: List<SavedFile>) {
        _files.value = files
        val json = JSONArray(files.map {
            JSONObject().put("id", it.id).put("name", it.name).put("detail", it.detail)
                .put("mime", it.mime).put("size", it.size).put("uri", it.uri.toString())
        })
        // commit: data internal unduhan dihapus setelah ini, jadi catatannya harus sudah di disk.
        preferences.edit(commit = true) { putString("files", json.toString()) }
    }

    private fun read(): List<SavedFile> = runCatching {
        val json = JSONArray(preferences.getString("files", "[]"))
        (0 until json.length()).map(json::getJSONObject).map {
            SavedFile(
                it.getString("id"), it.getString("name"), it.getString("detail"),
                it.getString("mime"), it.getLong("size"), it.getString("uri").toUri(),
            )
        }
    }.getOrDefault(emptyList())
}
