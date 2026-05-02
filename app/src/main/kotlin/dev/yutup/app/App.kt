package dev.yutup.app

import android.app.Application
import dev.yutup.app.download.DownloadManager
import dev.yutup.app.media.MediaSessionHolder
import dev.yutup.app.proxy.ByeDpiManager

open class App : Application() {

    override fun onCreate() {
        super.onCreate()
        ByeDpiManager.start()
        DownloadManager.init(this)
        MediaSessionHolder.init(this)
    }
}
