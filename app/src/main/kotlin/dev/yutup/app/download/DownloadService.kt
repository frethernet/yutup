package dev.yutup.app.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import com.yausername.youtubedl_android.YoutubeDL
import dev.yutup.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<Int, Job>()
    private val notificationManager by lazy {
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        
        if (intent?.action == ACTION_CANCEL) {
            val targetTaskId = intent.getIntExtra(EXTRA_TASK_ID, -1)
            cancelTask(targetTaskId, NOTIFICATION_ID_BASE + targetTaskId)
            
            synchronized(activeJobs) {
                if (activeJobs.isEmpty()) stopSelfResult(startId)
            }
            return START_NOT_STICKY
        }

        val url = intent?.getStringExtra(EXTRA_URL)
        if (url.isNullOrBlank()) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val maxHeight = intent.getIntExtra(EXTRA_MAX_HEIGHT, 720)
        val audioOnly = intent.getBooleanExtra(EXTRA_AUDIO_ONLY, false)
        val displayTitle = intent.getStringExtra(EXTRA_TITLE) ?: "video"

        val taskId = nextTaskId.incrementAndGet()
        val notificationId = NOTIFICATION_ID_BASE + taskId

val initialNotif = buildIndeterminateNotification(displayTitle, "Подготовка…", taskId).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notificationId, initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(notificationId, initialNotif)
        }

        val job = scope.launch {
            try {
                runOne(taskId, url, maxHeight, audioOnly, displayTitle, notificationId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                
                Log.i(TAG, "task #$taskId cancelled")
            } catch (t: Throwable) {
                Log.e(TAG, "task #$taskId failed: ${t.javaClass.simpleName}: ${t.message}", t)
                showErrorNotification(notificationId, displayTitle, t.message ?: "ошибка")
            } finally {
                synchronized(activeJobs) {
                    activeJobs.remove(taskId)
                    if (activeJobs.isEmpty()) stopSelfResult(startId)
                }
            }
        }
        synchronized(activeJobs) { activeJobs[taskId] = job }

        return START_NOT_STICKY
    }

    private fun cancelTask(taskId: Int, notificationId: Int) {
        if (taskId < 0) return
        Log.i(TAG, "cancelTask: #$taskId")

try {
            YoutubeDL.getInstance().destroyProcessById("yutup-dl-$taskId")
        } catch (e: Exception) {
            Log.w(TAG, "destroyProcessById failed: ${e.message}")
        }
        
        synchronized(activeJobs) { activeJobs[taskId] }?.cancel()
        
        notificationManager.cancel(notificationId)
        val notif = NotificationCompat.Builder(this, CHANNEL_ID_DONE)
            .setSmallIcon(android.R.drawable.ic_menu_close_clear_cancel)
            .setContentTitle("Загрузка отменена")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        notificationManager.notify(NOTIFICATION_ID_DONE_BASE + notificationId, notif)
    }

private fun buildCancelPendingIntent(taskId: Int): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getService(
            this, NOTIFICATION_ID_BASE + taskId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private suspend fun runOne(
        taskId: Int,
        url: String,
        maxHeight: Int,
        audioOnly: Boolean,
        displayTitle: String,
        notificationId: Int,
    ) {
        if (DownloadManager.state != DownloadManager.State.READY) {
            
            val deadline = System.currentTimeMillis() + 60_000
            while (DownloadManager.state == DownloadManager.State.INITIALIZING &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(200)
            }
            if (DownloadManager.state != DownloadManager.State.READY) {
                throw IllegalStateException("yt-dlp не готов: ${DownloadManager.state} ${DownloadManager.initError ?: ""}")
            }
        }

        val tempDir = File(filesDir, "dl-cache/$taskId").apply {
            deleteRecursively()  
            mkdirs()
        }

        try {
            val format = if (audioOnly) DownloadManager.audioOnlySelector
                         else DownloadManager.formatSelectorForHeight(maxHeight)

val outTemplate = "%(title).200B.%(ext)s"

            val request = DownloadManager.buildDownloadRequest(
                url = url,
                outputDir = tempDir.absolutePath,
                outputTemplate = outTemplate,
                formatSelector = format,
                audioOnly = audioOnly,
            )

            Log.i(TAG, "task #$taskId: starting yt-dlp (audioOnly=$audioOnly, maxH=$maxHeight)")
            var lastUpdate = 0L
            var hasRealProgress = false
            YoutubeDL.getInstance().execute(request, "yutup-dl-$taskId") { progress, eta, line ->
                val now = System.currentTimeMillis()
                if (now - lastUpdate < 500) return@execute
                lastUpdate = now

if (progress < 0f) {
                    val phase = phaseFromYtDlpLine(line)
                    notificationManager.notify(
                        notificationId,
                        buildIndeterminateNotification(displayTitle, phase, taskId).build()
                    )
                    Log.d(TAG, "task #$taskId: phase='$phase' line='${line.take(120)}'")
                    return@execute
                }
                hasRealProgress = true
                val pct = progress.coerceIn(0f, 100f) / 100f
                notificationManager.notify(
                    notificationId,
                    buildProgressNotification(displayTitle, pct, etaSec = eta, taskId = taskId).build()
                )
                Log.d(TAG, "task #$taskId: $progress% eta=${eta}s")
            }
            if (!hasRealProgress) {

Log.i(TAG, "task #$taskId: no numeric progress emitted (small file or audio-only)")
            }

val produced = tempDir.walkTopDown()
                .filter { it.isFile }
                .sortedByDescending { it.length() }
                .firstOrNull()
                ?: throw IllegalStateException("yt-dlp завершился, но файл не найден в $tempDir")

            Log.i(TAG, "task #$taskId: produced ${produced.absolutePath} (${produced.length()} bytes)")

            val finalUri = publishToDownloads(produced, audioOnly)
            showCompletedNotification(notificationId, displayTitle, finalUri, audioOnly)
            Log.i(TAG, "task #$taskId: published as $finalUri")
        } finally {
            tempDir.deleteRecursively()
        }
    }

private fun publishToDownloads(source: File, audioOnly: Boolean): Uri {
        val mimeType = if (audioOnly) "audio/mpeg" else "video/mp4"
        val displayName = source.name

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/Yutup"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(collection, values)
                ?: throw IllegalStateException("MediaStore.insert вернул null")
            contentResolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } ?: throw IllegalStateException("openOutputStream($uri) вернул null")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            return uri
        }

@Suppress("DEPRECATION")
        val downloads = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Yutup"
        ).apply { mkdirs() }
        val target = uniqueFile(downloads, displayName)
        source.copyTo(target, overwrite = false)
        return Uri.fromFile(target)
    }

    private fun uniqueFile(dir: File, name: String): File {
        val target = File(dir, name)
        if (!target.exists()) return target
        val base = name.substringBeforeLast('.', name)
        val ext = if ('.' in name) name.substringAfterLast('.') else ""
        for (i in 2..999) {
            val candidate = File(dir, if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext")
            if (!candidate.exists()) return candidate
        }
        return File(dir, "${System.currentTimeMillis()}.$ext")
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

val progressCh = NotificationChannel(
            CHANNEL_ID_PROGRESS, "Загрузка видео — прогресс",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Текущий прогресс скачивания"
            setShowBadge(false)
        }
        val doneCh = NotificationChannel(
            CHANNEL_ID_DONE, "Загрузка видео — готово",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Уведомление по завершении скачивания"
        }
        notificationManager.createNotificationChannel(progressCh)
        notificationManager.createNotificationChannel(doneCh)
    }

private fun phaseFromYtDlpLine(line: String): String = when {
        line.isEmpty() -> "Подготовка…"
        line.contains("[jsc:quickjs]") || line.contains("Solving") ->
            "Получение прямых ссылок…"
        line.contains("Downloading") && line.contains("API JSON") ->
            "Анализ видео…"
        line.contains("Downloading") && line.contains("metadata") ->
            "Извлечение метаданных…"
        line.contains("[ExtractAudio]") || line.contains("Destination:") && line.endsWith(".mp3") ->
            "Извлечение аудио…"
        line.contains("[Merger]") || line.contains("Merging") ->
            "Склейка видео и аудио…"
        line.contains("[FixupM4a]") || line.contains("[Fixup") ->
            "Финализация файла…"
        line.contains("[download]") && line.contains("Destination:") ->
            "Подготовка скачивания…"
        else -> "Подготовка…"
    }

    private fun buildIndeterminateNotification(
        title: String, phase: String, taskId: Int = -1,
    ): NotificationCompat.Builder {
        val b = NotificationCompat.Builder(this, CHANNEL_ID_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(phase)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (taskId >= 0) {
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "Отмена", buildCancelPendingIntent(taskId))
        }
        return b
    }

    private fun buildProgressNotification(
        title: String,
        progress: Float,
        indeterminate: Boolean = false,
        etaSec: Long = 0,
        taskId: Int = -1,
    ): NotificationCompat.Builder {
        val pct = (progress * 100).toInt()
        val etaText = when {
            etaSec > 60 -> "${etaSec / 60} мин ${etaSec % 60} сек"
            etaSec > 0 -> "$etaSec сек"
            else -> ""
        }
        val info = when {
            indeterminate -> "Подготовка…"
            etaText.isEmpty() -> "$pct%"
            else -> "$pct% • $etaText"
        }

        val b = NotificationCompat.Builder(this, CHANNEL_ID_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(info)
            .setProgress(100, pct, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (taskId >= 0) {
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel,
                "Отмена", buildCancelPendingIntent(taskId))
        }
        return b
    }

    private fun showCompletedNotification(
        notificationId: Int, title: String, uri: Uri, audioOnly: Boolean,
    ) {

notificationManager.cancel(notificationId)

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, if (audioOnly) "audio/mpeg" else "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val openPi = PendingIntent.getActivity(
            this, notificationId, viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val typeText = if (audioOnly) "Аудио сохранено" else "Видео сохранено"
        val notif = NotificationCompat.Builder(this, CHANNEL_ID_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("$typeText: $title")
            .setContentText("Тапни, чтобы открыть. Файл в Downloads/Yutup/")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Тапни уведомление, чтобы открыть в плеере. " +
                            "Файл сохранён в папку Downloads/Yutup/")
            )
            .setContentIntent(openPi)

.addAction(
                android.R.drawable.ic_menu_view, "Открыть", openPi
            )
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

.build()
        notificationManager.notify(NOTIFICATION_ID_DONE_BASE + notificationId, notif)
    }

    private fun showErrorNotification(
        notificationId: Int, title: String, error: String,
    ) {
        notificationManager.cancel(notificationId)
        val openApp = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pi = PendingIntent.getActivity(
            this, notificationId, openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID_DONE)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Ошибка скачивания: $title")
            .setContentText(error.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(error))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        notificationManager.notify(NOTIFICATION_ID_DONE_BASE + notificationId, notif)
    }

    override fun onDestroy() {
        
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "YuDl"
        private const val CHANNEL_ID_PROGRESS = "yutup_download_progress"
        private const val CHANNEL_ID_DONE = "yutup_download_done"
        private const val NOTIFICATION_ID_BASE = 2000
        private const val NOTIFICATION_ID_DONE_BASE = 3000

        const val EXTRA_URL = "url"
        const val EXTRA_MAX_HEIGHT = "maxHeight"
        const val EXTRA_AUDIO_ONLY = "audioOnly"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TASK_ID = "taskId"
        const val ACTION_CANCEL = "dev.yutup.app.download.CANCEL"

        private val nextTaskId = AtomicInteger(0)

        fun enqueue(
            context: Context,
            url: String,
            maxHeight: Int,
            audioOnly: Boolean,
            title: String,
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_MAX_HEIGHT, maxHeight)
                putExtra(EXTRA_AUDIO_ONLY, audioOnly)
                putExtra(EXTRA_TITLE, title)
            }
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
