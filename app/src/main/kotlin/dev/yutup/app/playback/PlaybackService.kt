package dev.yutup.app.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import dev.yutup.app.MainActivity
import dev.yutup.app.R
import dev.yutup.app.media.MediaSessionHolder

class PlaybackService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startForeground(NOTIFICATION_ID, buildNotification())
        acquireWakeLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> MediaSessionHolder.dispatchPlayPause()
            ACTION_FF -> MediaSessionHolder.dispatchFastForward()
            ACTION_REW -> MediaSessionHolder.dispatchRewind()
            Intent.ACTION_MEDIA_BUTTON -> {
                
                MediaSessionHolder.dispatchMediaButton(intent)
            }
        }
        return START_NOT_STICKY
    }

    private fun pi(action: String, requestCode: Int): PendingIntent {
        val i = Intent(this, PlaybackService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this, requestCode, i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    override fun onDestroy() {
        releaseWakeLocks()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun acquireWakeLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yutup:playback")
            wl.setReferenceCounted(false)
            wl.acquire()
            wakeLock = wl
            Log.i(TAG, "partial wake lock acquired")
        }

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm != null) {
            val wfl = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "yutup:playback")
            wfl.setReferenceCounted(false)
            wfl.acquire()
            wifiLock = wfl
            Log.i(TAG, "wifi lock acquired")
        }
    }

    private fun releaseWakeLocks() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
    }

    private fun buildNotification(): Notification {
        ensureChannel()

        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val meta = MediaSessionHolder.currentMetadata()
        val title = meta?.title?.takeIf { it.isNotBlank() } ?: getString(R.string.app_name)
        val subtitle = meta?.artist?.takeIf { it.isNotBlank() }
            ?: getString(R.string.playback_running)
        val isPlaying = MediaSessionHolder.isPlaying()
        val artwork = meta?.artwork

val rewAction = NotificationCompat.Action(
            R.drawable.ic_media_replay_10, "−10 сек", pi(ACTION_REW, 11)
        )
        val ppAction = if (isPlaying) NotificationCompat.Action(
            R.drawable.ic_media_pause, "Пауза", pi(ACTION_PLAY_PAUSE, 12)
        ) else NotificationCompat.Action(
            R.drawable.ic_media_play, "Воспроизвести", pi(ACTION_PLAY_PAUSE, 12)
        )
        val ffAction = NotificationCompat.Action(
            R.drawable.ic_media_forward_10, "+10 сек", pi(ACTION_FF, 13)
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(rewAction)
            .addAction(ppAction)
            .addAction(ffAction)
        if (artwork != null) builder.setLargeIcon(artwork)

val token = MediaSessionHolder.token()
        if (token != null) {
            builder.setStyle(
                MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }
        return builder.build()
    }

fun refreshNotification() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_playback),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            description = getString(R.string.notif_channel_playback_desc)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "PlaybackService"
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 1

        private const val ACTION_PLAY_PAUSE = "dev.yutup.app.playback.PLAY_PAUSE"
        private const val ACTION_FF = "dev.yutup.app.playback.FF"
        private const val ACTION_REW = "dev.yutup.app.playback.REW"

        @Volatile private var instance: PlaybackService? = null

fun refreshNotification() {
            instance?.refreshNotification()
        }

        fun start(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PlaybackService::class.java))
        }
    }
}
