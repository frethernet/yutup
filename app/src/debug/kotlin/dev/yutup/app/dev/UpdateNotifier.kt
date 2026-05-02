package dev.yutup.app.dev

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import dev.yutup.app.MainActivity
import java.io.File

class UpdateNotifier(private val ctx: Context) {

    private val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val notifId = NOTIF_ID
    private var lastPercent = -1

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ch = NotificationChannel(
            CHANNEL_ID, "Обновление приложения",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Прогресс самообновления Ютупа через DevAgent"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    fun startProgress() {
        val n = baseBuilder()
            .setContentTitle("Загрузка обновления Ютупа")
            .setContentText("Подготовка…")
            .setProgress(100, 0, true)
            .setOngoing(true)
            .build()
        nm.notify(notifId, n)
    }

    fun progress(downloaded: Long, total: Long) {
        val percent = if (total > 0) ((downloaded * 100) / total).toInt() else 0

if (total > 0 && percent == lastPercent) return
        lastPercent = percent
        val mbDone = downloaded / 1_048_576
        val mbTotal = if (total > 0) total / 1_048_576 else 0
        val text = if (total > 0) "$percent % • $mbDone / $mbTotal МБ"
                   else "$mbDone МБ"
        val n = baseBuilder()
            .setContentTitle("Загрузка обновления Ютупа")
            .setContentText(text)
            .setProgress(100, percent, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        nm.notify(notifId, n)
    }

    fun installing() {
        val n = baseBuilder()
            .setContentTitle("Установка обновления Ютупа")
            .setContentText("Подтверди установку в системном диалоге")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        nm.notify(notifId, n)
    }

    fun done() {

nm.cancel(notifId)
    }

    fun fail(message: String) {
        val openApp = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            ctx, notifId, openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = baseBuilder()
            .setContentTitle("Ошибка обновления Ютупа")
            .setContentText(message.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOngoing(false)
            .build()
        nm.notify(notifId, n)
    }

    private fun baseBuilder(): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    companion object {
        private const val CHANNEL_ID = "yutup_devagent_update"
        private const val NOTIF_ID = 9001
    }
}
