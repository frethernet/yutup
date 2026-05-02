package dev.yutup.app.download

import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object DownloadManager {

    private const val TAG = "YuDl"
    private const val SOCKS_PROXY = "socks5://127.0.0.1:1080"

    enum class State { UNINITIALIZED, INITIALIZING, READY, FAILED }

    @Volatile var state: State = State.UNINITIALIZED
        private set
    @Volatile var initError: String? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

fun init(context: Context) {
        synchronized(this) {
            if (state == State.READY || state == State.INITIALIZING) return
            state = State.INITIALIZING
        }
        scope.launch {
            try {
                Log.i(TAG, "init: starting (this can take up to 30s on first launch)")
                val t0 = System.currentTimeMillis()
                YoutubeDL.getInstance().init(context)
                Log.i(TAG, "init: youtube-dl ready at ${System.currentTimeMillis() - t0}ms")
                FFmpeg.getInstance().init(context)
                Log.i(TAG, "init: ffmpeg ready at ${System.currentTimeMillis() - t0}ms")

runCatching {
                    val updateResult = YoutubeDL.getInstance()
                        .updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
                    Log.i(TAG, "init: update result = $updateResult")
                }.onFailure { e ->

Log.w(TAG, "init: yt-dlp self-update failed: ${e.message}")
                }
                state = State.READY
                Log.i(TAG, "init: READY (total ${System.currentTimeMillis() - t0}ms)")
            } catch (e: Throwable) {
                state = State.FAILED
                initError = e.javaClass.simpleName + ": " + e.message
                Log.e(TAG, "init failed: $initError", e)
            }
        }
    }

internal fun buildDownloadRequest(
        url: String,
        outputDir: String,
        outputTemplate: String,
        formatSelector: String,
        audioOnly: Boolean,
    ): YoutubeDLRequest = YoutubeDLRequest(url).apply {
        addOption("--no-playlist")
        addOption("--proxy", SOCKS_PROXY)
        addOption("--no-mtime")
        addOption("-o", "$outputDir/$outputTemplate")
        addOption("-f", formatSelector)
        if (audioOnly) {
            addOption("-x")  
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", "0")  
        } else {

addOption("--merge-output-format", "mp4")
        }
    }

fun formatSelectorForHeight(maxHeight: Int): String {
        val qualities = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)
            .filter { it <= maxHeight }
        val parts = qualities.flatMap { q ->
            listOf(
                
                "bv[format_note*=${q}p][ext=mp4][vcodec^=avc1]+ba[ext=m4a]",
                
                "bv[format_note*=${q}p][ext=mp4]+ba[ext=m4a]",
                
                "bv[format_note*=${q}p]+ba",
            )
        } + listOf(

"best[ext=mp4][vcodec^=avc1]",
            "best",
        )
        return parts.joinToString("/")
    }

    val audioOnlySelector: String =
        "bestaudio[ext=m4a]/bestaudio/best"
}
