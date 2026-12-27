package com.kago.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DownloadManager
import com.kago.core.MediaDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class KagoApp : Application() {
    val graph by lazy { AppGraph(this) }
}

val Context.graph: AppGraph get() = (applicationContext as KagoApp).graph

/** Objek yang harus tunggal selama proses hidup, terutama [SimpleCache] dan [DownloadManager]. */
class AppGraph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = Settings(context)

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // Identitas yang jujur; Kago tidak menyamar sebagai browser.
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .build()
    val detector = MediaDetector(http)
    val upstream = OkHttpDataSource.Factory(http)

    private val database = StandaloneDatabaseProvider(context)
    // Tanpa eviction: berkas unduhan hanya hilang bila pengguna menghapusnya.
    private val cache = SimpleCache(File(context.filesDir, "downloads"), NoOpCacheEvictor(), database)

    /** Hanya membaca hasil unduhan; tidak pernah mengambil dari jaringan. */
    private val offlineSource: CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(null)
        .setCacheWriteDataSinkFactory(null)

    val downloadManager = DownloadManager(
        context, database, cache, upstream, Executors.newFixedThreadPool(6),
    ).apply {
        maxParallelDownloads = settings.parallelDownloads
        minRetryCount = 5
    }

    val planner = DownloadPlanner(context, upstream)
    val downloads = DownloadRepository(context, downloadManager, scope)
    val outputs = OutputStore(context, settings)
    val history = HistoryStore(context)
    val exporter: Exporter

    init {
        Exporter.deleteLeftovers(context)
        exporter = Exporter(context, offlineSource, outputs, history, downloads, scope)
    }

    private companion object {
        const val USER_AGENT = "Kago/${BuildConfig.VERSION_NAME} (Android)"
    }
}

class Settings(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var parallelDownloads: Int
        get() = preferences.getInt("parallel", 3)
        set(value) = preferences.edit { putInt("parallel", value.coerceIn(1, 5)) }

    /** Folder SAF pilihan pengguna; null berarti Download/Kago. */
    var exportFolder: Uri?
        get() = preferences.getString("folder", null)?.toUri()
        set(value) = preferences.edit { putString("folder", value?.toString()) }
}
