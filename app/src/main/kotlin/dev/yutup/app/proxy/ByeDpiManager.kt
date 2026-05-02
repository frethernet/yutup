package dev.yutup.app.proxy

import android.util.Log
import io.github.dovecoteescapee.byedpi.core.ByeDpiProxy
import io.github.dovecoteescapee.byedpi.core.ByeDpiProxyUIPreferences
import io.github.dovecoteescapee.byedpi.core.DesyncMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object ByeDpiManager {

    private const val TAG = "ByeDpiManager"

    private const val SOCKS_HOST = "127.0.0.1"
    private const val SOCKS_PORT = 1080

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var proxy: ByeDpiProxy? = null

    @Volatile
    private var running: Boolean = false

fun start() {
        if (running) {
            Log.i(TAG, "start(): already running")
            return
        }
        running = true
        Log.i(TAG, "start(): launching byedpi on $SOCKS_HOST:$SOCKS_PORT")

        val instance = ByeDpiProxy()
        proxy = instance

val prefs = ByeDpiProxyUIPreferences(
            ip = SOCKS_HOST,
            port = SOCKS_PORT,
            desyncMethod = DesyncMethod.Disorder,
            splitPosition = 1,
            splitAtHost = true,
            desyncHttp = true,
            desyncHttps = true,
        )

        job = scope.launch {
            try {
                val rc = instance.startProxy(prefs)
                Log.i(TAG, "byedpi exited rc=$rc")
            } catch (t: Throwable) {
                Log.e(TAG, "byedpi failed", t)
            } finally {
                running = false
            }
        }
    }

    fun stop() {
        if (!running) return
        Log.i(TAG, "stop()")
        scope.launch {
            try {
                proxy?.stopProxy()
            } catch (t: Throwable) {
                Log.w(TAG, "stop failed", t)
            }
            running = false
        }
    }

    fun isRunning(): Boolean = running

    fun proxyUrl(): String = "socks://$SOCKS_HOST:$SOCKS_PORT"
}
