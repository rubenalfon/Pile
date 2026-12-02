package es.pile.core.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import es.pile.R
import es.pile.core.activities.MainActivity
import es.pile.core.ui.util.UiText
import java.util.concurrent.ConcurrentHashMap

class AndroidDownloadNotificationHelper(
    private val context: Context
) : DownloadNotificationHelper {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val lastProgressUpdateMs = ConcurrentHashMap<Int, Long>()

    private val pendingIntent: PendingIntent by lazy {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_model_downloads),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        notificationManager.createNotificationChannel(channel)
    }

    override fun showProgress(id: Int, title: UiText, progress: Int) {
        if (!notificationManager.areNotificationsEnabled()) return

        val clampedProgress = progress.coerceIn(0, 100)
        val now = SystemClock.elapsedRealtime()
        val lastUpdate = lastProgressUpdateMs[id] ?: 0L

        if (clampedProgress > 0 && now - lastUpdate < MIN_PROGRESS_UPDATE_INTERVAL_MS) return

        lastProgressUpdateMs[id] = now

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title.asString(context))
            .setContentText(context.getString(R.string.notification_downloading_progress, clampedProgress))
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, clampedProgress, false)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(pendingIntent)
            .build()
        notificationManager.notify(id, notification)
    }

    override fun showSuccess(id: Int, title: UiText) {
        lastProgressUpdateMs.remove(id)
        if (!notificationManager.areNotificationsEnabled()) return

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title.asString(context))
            .setContentText(context.getString(R.string.notification_download_completed))
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        notificationManager.notify(id, notification)
    }

    override fun showError(id: Int, title: UiText, error: UiText) {
        lastProgressUpdateMs.remove(id)
        if (!notificationManager.areNotificationsEnabled()) return

        val errorText = error.asString(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title.asString(context))
            .setContentText(context.getString(R.string.notification_download_error_short, errorText))
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(context.getString(R.string.notification_download_error_detail, errorText))
            )
            .setProgress(0, 0, false)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(pendingIntent)
            .build()
        notificationManager.notify(id, notification)
    }

    override fun cancel(id: Int) {
        lastProgressUpdateMs.remove(id)
        notificationManager.cancel(id)
    }

    companion object {
        private const val CHANNEL_ID = "model_downloads"
        private const val MIN_PROGRESS_UPDATE_INTERVAL_MS = 500L
    }
}