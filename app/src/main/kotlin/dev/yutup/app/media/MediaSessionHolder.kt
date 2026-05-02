package dev.yutup.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

object MediaSessionHolder {

    private const val TAG = "YuMS"
    private const val SESSION_TAG = "YutupMediaSession"
    private const val ARTWORK_MAX_SIZE_PX = 512

    private var session: MediaSessionCompat? = null
    private var webViewRef: WeakReference<WebView> = WeakReference(null)

    private val httpClient = OkHttpClient.Builder()
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Volatile private var lastArtworkUrl: String? = null
    @Volatile private var lastArtworkBitmap: Bitmap? = null

@Volatile private var lastMetadata: MediaMetadataCompat? = null
    @Volatile private var lastIsPlaying: Boolean = false
    @Volatile private var lastTitle: String = ""
    @Volatile private var lastArtist: String = ""

data class Snapshot(val title: String, val artist: String, val artwork: Bitmap?)
    fun currentMetadata(): Snapshot? {
        if (session == null) return null
        return Snapshot(lastTitle, lastArtist, lastArtworkBitmap)
    }
    fun isPlaying(): Boolean = lastIsPlaying

    private val callback = SessionCallback()

fun dispatchPlayPause() {
        if (lastIsPlaying) callback.onPause() else callback.onPlay()
    }
    fun dispatchFastForward() = callback.onFastForward()
    fun dispatchRewind() = callback.onRewind()

fun dispatchMediaButton(intent: android.content.Intent): Boolean {
        val s = session ?: return false
        return try {
            androidx.media.session.MediaButtonReceiver.handleIntent(s, intent) != null
        } catch (e: Exception) {
            Log.w(TAG, "dispatchMediaButton failed: ${e.message}")
            false
        }
    }

    fun init(ctx: Context) {
        if (session != null) return
        val s = MediaSessionCompat(ctx, SESSION_TAG)

val mbIntent = android.content.Intent(ctx, dev.yutup.app.playback.PlaybackService::class.java)
        mbIntent.action = android.content.Intent.ACTION_MEDIA_BUTTON
        val mbPi = android.app.PendingIntent.getService(
            ctx, 0, mbIntent,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        s.setMediaButtonReceiver(mbPi)
        s.setCallback(callback)

s.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_SEEK_TO or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(PlaybackStateCompat.STATE_NONE, 0L, 1f)
                .build()
        )
        s.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "YouTube")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, 0L)
                .build()
        )
        s.isActive = true
        session = s
        Log.i(TAG, "MediaSession created, token=${s.sessionToken}")
    }

    fun attachWebView(wv: WebView) {
        webViewRef = WeakReference(wv)
    }

    fun token(): MediaSessionCompat.Token? = session?.sessionToken

fun update(json: JSONObject) {
        val s = session ?: return

        val title = json.optString("title").trim().ifEmpty { "YouTube" }
        val artist = json.optString("artist").trim()
        val artwork = json.optString("artwork").trim().ifEmpty { null }
        val durationMs = (json.optDouble("duration", 0.0) * 1000).toLong().coerceAtLeast(0)
        val positionMs = (json.optDouble("position", 0.0) * 1000).toLong().coerceAtLeast(0)
        val rate = json.optDouble("rate", 1.0).toFloat().coerceIn(0.1f, 10f)
        val isPlaying = json.optBoolean("isPlaying", false)

        val titleChanged = title != lastTitle || artist != lastArtist
        val playingChanged = isPlaying != lastIsPlaying
        lastTitle = title
        lastArtist = artist
        lastIsPlaying = isPlaying

        val mb = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, artist)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs)
        
        if (artwork != null && artwork == lastArtworkUrl && lastArtworkBitmap != null) {
            mb.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, lastArtworkBitmap)
            mb.putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, lastArtworkBitmap)
        }
        val md = mb.build()
        s.setMetadata(md)
        lastMetadata = md

        if (artwork != null && artwork != lastArtworkUrl) {
            lastArtworkUrl = artwork
            loadArtworkAsync(artwork)
        }

        val state = if (isPlaying) PlaybackStateCompat.STATE_PLAYING
                    else PlaybackStateCompat.STATE_PAUSED
        val pbs = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_FAST_FORWARD or
                PlaybackStateCompat.ACTION_REWIND or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_STOP
            )
            .setState(state, positionMs, rate)
            .build()
        s.setPlaybackState(pbs)

if (titleChanged || playingChanged) {
            try {
                dev.yutup.app.playback.PlaybackService.refreshNotification()
            } catch (e: Exception) {
                Log.w(TAG, "refreshNotification failed: ${e.message}")
            }
        }
    }

    private fun loadArtworkAsync(url: String) {
        ioScope.launch {
            try {
                val bytes = httpClient.newCall(Request.Builder().url(url).build())
                    .execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        resp.body?.bytes()
                    } ?: return@launch
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return@launch
                val scaled = scaleBitmap(bmp, ARTWORK_MAX_SIZE_PX)
                if (url != lastArtworkUrl) return@launch  
                lastArtworkBitmap = scaled
                
                val s = session ?: return@launch
                val base = lastMetadata ?: return@launch
                val mb = MediaMetadataCompat.Builder(base)
                    .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, scaled)
                    .putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, scaled)
                val updated = mb.build()
                s.setMetadata(updated)
                lastMetadata = updated
                
                try {
                    dev.yutup.app.playback.PlaybackService.refreshNotification()
                } catch (_: Exception) {}
            } catch (e: Exception) {
                Log.w(TAG, "artwork load failed: ${e.message}")
            }
        }
    }

    private fun scaleBitmap(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width; val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(src, (w * ratio).toInt(), (h * ratio).toInt(), true)
    }

    private class SessionCallback : MediaSessionCompat.Callback() {

override fun onPlay() = jsExec(JS_PLAY)
        override fun onPause() = jsExec(JS_PAUSE)
        override fun onStop() = jsExec(JS_PAUSE)
        override fun onSeekTo(pos: Long) = jsExec("var v=document.querySelector('video');if(v){v.currentTime=${pos / 1000.0}}")
        override fun onFastForward() = jsExec("var v=document.querySelector('video');if(v){v.currentTime=Math.min((v.duration||0),v.currentTime+10)}")
        override fun onRewind() = jsExec("var v=document.querySelector('video');if(v){v.currentTime=Math.max(0,v.currentTime-10)}")
        
        override fun onSkipToNext() = jsExec(JS_NEXT)
        override fun onSkipToPrevious() = jsExec(JS_PREV)
    }

    private fun jsExec(js: String) {
        val wv = webViewRef.get() ?: return
        wv.post { try { wv.evaluateJavascript(js, null) } catch (_: Exception) {} }
    }

    private const val JS_PLAY = "(function(){var v=document.querySelector('video');if(v){v.play()}})()"
    private const val JS_PAUSE = "(function(){var v=document.querySelector('video');if(v){v.pause()}})()"

private const val JS_NEXT = "(function(){" +
        "var b=document.querySelector('.player-controls-bottom .icon-button[aria-label*=\"Next\"],.icon-button.next-button,button.ytp-next-button');" +
        "if(b)b.click();" +
        "})()"
    private const val JS_PREV = "(function(){" +
        "var b=document.querySelector('.player-controls-bottom .icon-button[aria-label*=\"Previous\"],.icon-button.previous-button,button.ytp-prev-button');" +
        "if(b)b.click();" +
        "})()"
}
