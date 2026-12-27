package com.kago.app

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler

class KagoDownloadService : DownloadService(
    NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    R.string.channel_downloads,
    R.string.channel_downloads_description,
) {
    private val notifications by lazy { DownloadNotificationHelper(this, CHANNEL_ID) }

    override fun getDownloadManager(): DownloadManager = graph.downloadManager

    // Android 12+ membatasi start foreground service dari latar belakang, jadi antrean yang
    // terhenti dilanjutkan saat aplikasi dibuka, bukan oleh scheduler.
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return notifications.buildProgressNotification(
            this, R.drawable.ic_download, open, null, downloads, notMetRequirements,
        )
    }

    private companion object {
        const val NOTIFICATION_ID = 1
        const val CHANNEL_ID = "downloads"
    }
}
