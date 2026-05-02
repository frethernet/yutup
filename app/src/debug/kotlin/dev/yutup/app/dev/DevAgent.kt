package dev.yutup.app.dev

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebView
import androidx.core.content.FileProvider
import dev.yutup.app.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object DevAgent {

    private const val TAG = "DevAgent"
    private const val RECONNECT_INITIAL_MS = 1_000L
    private const val RECONNECT_MAX_MS = 10_000L

    private val started = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private val client by lazy {
        OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) 
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private var ws: WebSocket? = null
    private var reconnectDelay = RECONNECT_INITIAL_MS
    private var webViewRef: WeakReference<WebView> = WeakReference(null)
    private var appContext: Context? = null
    private var logcatThread: Thread? = null
    private var pendingReconnect: Runnable? = null

    fun init(app: Application) {
        if (!BuildConfig.DEBUG) return
        if (BuildConfig.DEV_BROKER_SECRET.isEmpty()) {
            Log.w(TAG, "no dev secret, agent disabled")
            return
        }
        if (!started.compareAndSet(false, true)) return
        appContext = app.applicationContext
        cleanupOldUpdateApk(app.applicationContext)
        registerNetworkCallback(app)
        connect()
    }

private fun cleanupOldUpdateApk(ctx: Context) {
        try {
            val apk = File(ctx.getExternalFilesDir(null), "yutup-update.apk")
            if (apk.exists()) {
                val sizeKb = apk.length() / 1024
                if (apk.delete()) {
                    Log.i(TAG, "cleanupOldUpdateApk: removed stale apk (${sizeKb} KB)")
                } else {
                    Log.w(TAG, "cleanupOldUpdateApk: delete returned false for ${apk.absolutePath}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cleanupOldUpdateApk failed: ${e.message}")
        }
    }

private fun registerNetworkCallback(ctx: Context) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        val req = NetworkRequest.Builder().build()
        try {
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Log.i(TAG, "network available — kick reconnect")
                    main.post {
                        
                        pendingReconnect?.let { main.removeCallbacks(it) }
                        pendingReconnect = null
                        reconnectDelay = RECONNECT_INITIAL_MS
                        if (ws == null) connect()
                    }
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "registerNetworkCallback failed: ${e.message}")
        }
    }

    fun attachWebView(webView: WebView) {
        if (!BuildConfig.DEBUG) return
        webViewRef = WeakReference(webView)
    }

    fun detachWebView() {
        webViewRef.clear()
    }

fun injectOverridePath(context: Context): File =
        File(context.filesDir, "inject-override.js")

    private fun connect() {
        val req = Request.Builder().url(BuildConfig.DEV_BROKER_URL).build()
        ws = client.newWebSocket(req, listener)
    }

    private fun scheduleReconnect() {
        ws = null
        stopLogcat()
        val delay = reconnectDelay
        reconnectDelay = (delay * 2).coerceAtMost(RECONNECT_MAX_MS)
        Log.i(TAG, "reconnect in ${delay}ms")
        pendingReconnect?.let { main.removeCallbacks(it) }
        val r = Runnable { pendingReconnect = null; connect() }
        pendingReconnect = r
        main.postDelayed(r, delay)
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.i(TAG, "ws open")
            reconnectDelay = RECONNECT_INITIAL_MS
            
            webSocket.send(JSONObject().put("auth", BuildConfig.DEV_BROKER_SECRET).toString())
            val ctx = appContext ?: return
            webSocket.send(
                JSONObject()
                    .put("event", "hello")
                    .put("version", BuildConfig.VERSION_NAME)
                    .put("package", ctx.packageName)
                    .put("sdk", android.os.Build.VERSION.SDK_INT)
                    .put("device", android.os.Build.MODEL)
                    .toString()
            )
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                val msg = JSONObject(text)
                if (msg.has("ok") || msg.has("error")) return 
                dispatch(msg)
            } catch (e: Exception) {
                Log.w(TAG, "bad msg: $text", e)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {}

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.w(TAG, "ws failure: ${t.message}")
            scheduleReconnect()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.i(TAG, "ws closed: $code $reason")
            scheduleReconnect()
        }
    }

    private fun dispatch(msg: JSONObject) {

val event = msg.optString("event")
        if (event.isNotEmpty()) {
            handleEvent(event, msg)
            return
        }
        val id = msg.optString("id")
        val cmd = msg.optString("cmd")
        try {
            when (cmd) {
                "ping"          -> reply(id, "pong")
                "logcat"        -> startLogcat(id, msg.optString("filter", ".*"))
                "logcat-stop"   -> { stopLogcat(); reply(id, "stopped") }
                "eval"          -> evalJs(id, msg.optString("js"))
                "reload"        -> reloadWebView(id)
                "inject-update" -> updateInject(id, msg.optString("js"))
                "inject-clear"  -> clearInject(id)
                "shell"         -> runShell(id, msg.optJSONArray("args"))
                "update"        -> selfUpdate(id, msg.optString("url"))
                else            -> err(id, "unknown cmd: $cmd")
            }
        } catch (e: Exception) {
            err(id, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun handleEvent(event: String, msg: JSONObject) {
        when (event) {
            "queue-pending" -> {
                val cmds = msg.optJSONArray("cmds")
                val hasUpdate = (0 until (cmds?.length() ?: 0))
                    .any { cmds?.optString(it) == "update" }
                if (hasUpdate) {
                    Log.i(TAG, "queue-pending: update queued, showing UI early")
                    emitUpdate(UpdateState.Pending)
                }
            }
        }
    }

    private fun reply(id: String, result: String) {
        ws?.send(JSONObject().put("id", id).put("ok", true).put("result", result).toString())
    }

    private fun err(id: String, msg: String) {
        ws?.send(JSONObject().put("id", id).put("error", msg).toString())
    }

    private fun event(name: String, payload: JSONObject) {
        ws?.send(payload.put("event", name).toString())
    }

private fun startLogcat(id: String, filter: String) {
        stopLogcat()
        val regex = try {
            Regex(filter)
        } catch (e: Exception) {
            err(id, "bad regex: ${e.message}")
            return
        }
        val thread = Thread {
            try {
                val proc = ProcessBuilder("logcat", "-v", "time").redirectErrorStream(true).start()
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    while (!Thread.currentThread().isInterrupted) {
                        val line = reader.readLine() ?: break
                        if (regex.containsMatchIn(line)) {
                            event("logcat", JSONObject().put("line", line))
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "logcat failed", e)
            }
        }
        thread.isDaemon = true
        thread.start()
        logcatThread = thread
        reply(id, "started filter=$filter")
    }

    private fun stopLogcat() {
        logcatThread?.interrupt()
        logcatThread = null
    }

private fun evalJs(id: String, js: String) {
        val wv = webViewRef.get()
        if (wv == null) {
            err(id, "webview not attached")
            return
        }
        main.post {
            wv.evaluateJavascript(js) { result -> reply(id, result ?: "null") }
        }
    }

    private fun reloadWebView(id: String) {
        val wv = webViewRef.get() ?: return err(id, "webview not attached")
        main.post {
            wv.reload()
            reply(id, "reloaded")
        }
    }

private fun updateInject(id: String, js: String) {
        val ctx = appContext ?: return err(id, "no context")
        val file = injectOverridePath(ctx)
        file.writeText(js)

val wv = webViewRef.get()
        if (wv != null) {
            main.post {
                wv.evaluateJavascript("delete window.__yutupInjected;", null)
                wv.evaluateJavascript(js, null)
            }
            reply(id, "wrote ${file.length()} bytes + re-injected on current page")
        } else {
            reply(id, "wrote ${file.length()} bytes (no webview attached, will apply on next pageStart)")
        }
    }

    private fun clearInject(id: String) {
        val ctx = appContext ?: return err(id, "no context")
        val file = injectOverridePath(ctx)
        val deleted = file.delete()
        reply(id, "deleted=$deleted")
    }

private val SHELL_WHITELIST = setOf("dumpsys", "getprop", "settings", "pm", "ps")

    private fun runShell(id: String, args: org.json.JSONArray?) {
        if (args == null || args.length() == 0) return err(id, "no args")
        val list = (0 until args.length()).map { args.getString(it) }
        val cmd = list.first()
        if (cmd !in SHELL_WHITELIST) {
            err(id, "command not in whitelist: $cmd")
            return
        }
        try {
            val proc = ProcessBuilder(list).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(10, TimeUnit.SECONDS)
            
            val truncated = if (out.length > 50_000) out.substring(0, 50_000) + "\n…(truncated)" else out
            reply(id, truncated)
        } catch (e: Exception) {
            err(id, "shell failed: ${e.message}")
        }
    }

sealed class UpdateState {
        
        data object Pending : UpdateState()
        data class Progress(val downloaded: Long, val total: Long) : UpdateState() {
            val percent: Int get() = if (total > 0) ((downloaded * 100) / total).toInt() else 0
        }
        data object Installing : UpdateState()
        data class Failed(val message: String) : UpdateState()
        data object Done : UpdateState()
    }

@Volatile var onUpdateState: ((UpdateState) -> Unit)? = null
        set(value) {
            field = value

lastUpdateState?.let { value?.invoke(it) }
        }
    @Volatile private var lastUpdateState: UpdateState? = null

    private fun emitUpdate(state: UpdateState) {
        lastUpdateState = state

if (state is UpdateState.Done || state is UpdateState.Failed) {
            main.postDelayed({ if (lastUpdateState === state) lastUpdateState = null }, 5_000)
        }
        main.post { onUpdateState?.invoke(state) }
    }

    private fun selfUpdate(id: String, url: String) {
        val ctx = appContext ?: return err(id, "no context")
        if (url.isEmpty()) return err(id, "no url")

Thread {
            val notifier = UpdateNotifier(ctx)
            try {
                val dest = File(ctx.getExternalFilesDir(null), "yutup-update.apk")
                if (dest.exists()) dest.delete()
                Log.i(TAG, "selfUpdate: GET $url → ${dest.absolutePath}")
                notifier.startProgress()
                emitUpdate(UpdateState.Progress(0, -1))

                val req = Request.Builder().url(url).build()
                val resp = client.newCall(req).execute()
                if (!resp.isSuccessful) {
                    val msg = "HTTP ${resp.code}"
                    err(id, msg)
                    notifier.fail(msg)
                    emitUpdate(UpdateState.Failed(msg))
                    resp.close()
                    return@Thread
                }
                val total = resp.body?.contentLength() ?: -1L
                Log.i(TAG, "selfUpdate: response OK, content-length=$total")

                resp.body?.byteStream()?.use { input ->
                    dest.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var written = 0L
                        var lastTick = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            written += n
                            val now = System.currentTimeMillis()
                            if (now - lastTick >= 250 || written == total) {
                                lastTick = now
                                notifier.progress(written, total)
                                emitUpdate(UpdateState.Progress(written, total))
                            }
                        }
                        Log.i(TAG, "selfUpdate: wrote $written bytes")
                    }
                } ?: run {
                    err(id, "empty response body")
                    notifier.fail("пустой ответ")
                    emitUpdate(UpdateState.Failed("пустой ответ от сервера"))
                    return@Thread
                }
                resp.close()

                Log.i(TAG, "selfUpdate: launching installer for ${dest.absolutePath}")
                notifier.installing()
                emitUpdate(UpdateState.Installing)
                launchInstall(id, ctx, dest)
                notifier.done()
                emitUpdate(UpdateState.Done)
            } catch (e: Exception) {
                Log.e(TAG, "selfUpdate failed", e)
                val msg = "${e.javaClass.simpleName}: ${e.message}"
                err(id, "selfUpdate failed: $msg")
                notifier.fail(msg)
                emitUpdate(UpdateState.Failed(msg))
            }
        }.also { it.isDaemon = true }.start()
        reply(id, "download started")
    }

    private fun launchInstall(id: String, ctx: Context, apk: File) {
        try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            ctx.startActivity(intent)
            reply(id, "install dialog launched")
        } catch (e: Exception) {
            err(id, "install launch failed: ${e.message}")
        }
    }
}
