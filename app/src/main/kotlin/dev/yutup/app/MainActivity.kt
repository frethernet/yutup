package dev.yutup.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import android.app.AlertDialog
import android.content.ClipboardManager
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import dev.yutup.app.download.DownloadManager
import dev.yutup.app.download.DownloadService
import dev.yutup.app.media.MediaSessionHolder
import dev.yutup.app.playback.PlaybackService
import dev.yutup.app.proxy.ByeDpiManager
import dev.yutup.app.webview.YuJsBridge
import dev.yutup.app.webview.YuWebChromeClient
import dev.yutup.app.webview.YuWebView
import dev.yutup.app.webview.YuWebViewClient

class MainActivity : Activity() {

    internal lateinit var webView: WebView
    private lateinit var chromeClient: YuWebChromeClient

private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) exitFullscreenIfActive()
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
            val d = dm.getDisplay(displayId) ?: return
            if (d.state == Display.STATE_OFF || d.state == Display.STATE_DOZE ||
                d.state == Display.STATE_DOZE_SUSPEND
            ) {
                exitFullscreenIfActive()
            }
        }
    }

    private fun exitFullscreenIfActive() {
        if (::chromeClient.isInitialized && chromeClient.isShowingCustomView()) {
            chromeClient.hideCustomView()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

window.setFlags(
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
        
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        webView = buildWebView()
        setContentView(webView)

        MediaSessionHolder.attachWebView(webView)

if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
            }
        }

PlaybackService.start(this)

        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        (getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.registerDisplayListener(displayListener, null)

applyProxyAndLoad(savedInstanceState)
    }

    private fun applyProxyAndLoad(savedInstanceState: Bundle?) {
        val initialAction: () -> Unit = {
            if (savedInstanceState == null) {
                webView.loadUrl(extractUrlOrDefault(intent))
            } else {
                webView.restoreState(savedInstanceState)
            }
        }

        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {

Log.w(TAG, "PROXY_OVERRIDE feature not supported, loading without proxy")
            initialAction()
            return
        }

        val socks = ByeDpiManager.proxyUrl()  
        val cfg = ProxyConfig.Builder()
            .addProxyRule(socks)
            
            .addBypassRule("127.0.0.1")
            .addBypassRule("localhost")

.build()

        Log.i(TAG, "applying proxy: $socks")
        ProxyController.getInstance().setProxyOverride(cfg, { it.run() }) {
            Log.i(TAG, "proxy applied")
            initialAction()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

val url = extractUrl(intent) ?: return
        webView.loadUrl(url)
    }

    private fun extractUrlOrDefault(intent: Intent?): String =
        extractUrl(intent) ?: START_URL

    private fun extractUrl(intent: Intent?): String? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_VIEW) return null
        val data: Uri = intent.data ?: return null

if (data.scheme != "https") return null
        val host = data.host?.lowercase() ?: return null
        val allowed = host == "m.youtube.com" || host == "www.youtube.com" ||
                host == "youtube.com" || host == "youtu.be" ||
                host == "music.youtube.com"
        return if (allowed) data.toString() else null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(): WebView {

val wv = YuWebView(this)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT

}

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

wv.webViewClient = YuWebViewClient(this)

chromeClient = YuWebChromeClient(this)
        wv.webChromeClient = chromeClient

if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            wv.viewTreeObserver.addOnGlobalLayoutListener {
                val edgePx = (32 * resources.displayMetrics.density).toInt()
                val rect = android.graphics.Rect(
                    wv.width - edgePx, 0, wv.width, wv.height
                )
                wv.systemGestureExclusionRects = listOf(rect)
            }
        }

val bridge = YuJsBridge(this)
        bridge.attachWebView(wv)
        wv.addJavascriptInterface(bridge, YuJsBridge.NAME)

        return wv
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()

exitFullscreenIfActive()
    }

override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (chromeClient.isShowingCustomView()) {
            chromeClient.hideCustomView()
        }
    }

override fun onResume() {
        super.onResume()
        webView.onResume()
    }

private data class PendingDownload(
        val url: String, val maxHeight: Int, val audioOnly: Boolean, val title: String,
    )
    private var pendingDownload: PendingDownload? = null

fun showDownloadDialog(url: String, pageTitle: String) {

if (DownloadManager.state == DownloadManager.State.FAILED) {
            Toast.makeText(
                this, "Скачивание недоступно: ${DownloadManager.initError}",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        if (DownloadManager.state != DownloadManager.State.READY) {
            Toast.makeText(
                this, "yt-dlp ещё инициализируется, попробуй через 10 секунд",
                Toast.LENGTH_LONG
            ).show()
            return
        }

val cleanTitle = pageTitle
            .removeSuffix(" - YouTube")
            .removeSuffix(" — YouTube")
            .ifBlank { "video" }

        val labels = arrayOf(
            "1080p (HD)",
            "720p",
            "480p",
            "360p",
            "Только аудио (mp3)"
        )
        val heights = intArrayOf(1080, 720, 480, 360, 0)
        var selected = 1  

        AlertDialog.Builder(this)
            .setTitle(cleanTitle)
            .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
            .setPositiveButton("Скачать") { _, _ ->
                val audioOnly = (selected == 4)
                val height = heights[selected]
                startOrRequestPermission(
                    PendingDownload(
                        url, if (audioOnly) 0 else height, audioOnly, cleanTitle
                    )
                )
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

private fun startOrRequestPermission(pd: PendingDownload) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startDownload(pd)
            return
        }
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startDownload(pd)
            return
        }
        pendingDownload = pd
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_WRITE_STORAGE)
    }

fun showOpenByLinkDialog() {
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clipText = cb?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.text?.toString()?.trim()
            .orEmpty()
        val prefill = if (looksLikeYoutubeInput(clipText)) clipText else ""

        val pad = (resources.displayMetrics.density * 20).toInt()
        val edit = EditText(this).apply {
            hint = "https://youtu.be/... или ID"
            setText(prefill)
            if (prefill.isNotEmpty()) setSelection(prefill.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(false)
            maxLines = 3
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(
                edit,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Открыть по ссылке")
            .setView(container)
            .setPositiveButton("Открыть") { _, _ ->
                val raw = edit.text?.toString()?.trim().orEmpty()
                val url = normalizeYoutubeUrl(raw)
                if (url == null) {
                    Toast.makeText(
                        this,
                        "Не похоже на YouTube-ссылку",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    webView.loadUrl(url)
                }
            }
            .setNegativeButton("Отмена", null)
            .create()

dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        edit.requestFocus()
        if (prefill.isEmpty()) {
            
            edit.post {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun looksLikeYoutubeInput(s: String): Boolean {
        if (s.isEmpty()) return false
        val low = s.lowercase()
        if (low.contains("youtube.com") || low.contains("youtu.be")) return true
        return VIDEO_ID_REGEX.matches(s)
    }

private fun normalizeYoutubeUrl(input: String): String? {
        if (input.isEmpty()) return null
        val raw = input.trim()
        if (VIDEO_ID_REGEX.matches(raw)) {
            return "https://m.youtube.com/watch?v=$raw"
        }
        val withScheme = when {
            raw.startsWith("http://", ignoreCase = true) ->
                "https://" + raw.substring("http://".length)
            raw.startsWith("https://", ignoreCase = true) -> raw
            raw.startsWith("//") -> "https:$raw"
            else -> "https://$raw"
        }
        val uri = try { Uri.parse(withScheme) } catch (e: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        return when (host) {
            "youtu.be" -> {
                val id = uri.pathSegments?.firstOrNull() ?: return null
                if (!VIDEO_ID_REGEX.matches(id)) return null
                val t = uri.getQueryParameter("t")
                if (t != null) "https://m.youtube.com/watch?v=$id&t=$t"
                else "https://m.youtube.com/watch?v=$id"
            }
            "music.youtube.com" -> withScheme
            "youtube.com", "www.youtube.com", "m.youtube.com" -> {
                uri.buildUpon().scheme("https").authority("m.youtube.com").build().toString()
            }
            else -> null
        }
    }

    private fun startDownload(pd: PendingDownload) {
        DownloadService.enqueue(
            context = this,
            url = pd.url,
            maxHeight = pd.maxHeight,
            audioOnly = pd.audioOnly,
            title = pd.title,
        )
        Toast.makeText(
            this, "Загрузка начата — следи в шторке уведомлений",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_WRITE_STORAGE) {
            val pd = pendingDownload
            pendingDownload = null
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED && pd != null
            ) {
                startDownload(pd)
            } else {
                Toast.makeText(
                    this,
                    "Без доступа к хранилищу скачать нельзя. " +
                            "Включи разрешение в настройках приложения.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onDestroy() {

try { unregisterReceiver(screenOffReceiver) } catch (_: Exception) {}
        try {
            (getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.unregisterDisplayListener(displayListener)
        } catch (_: Exception) {}
        PlaybackService.stop(this)
        webView.destroy()
        super.onDestroy()
    }

    @Deprecated("Standard back-handler for legacy API")
    override fun onBackPressed() {
        
        if (chromeClient.isShowingCustomView()) {
            chromeClient.hideCustomView()
            return
        }
        
        if (webView.canGoBack()) {
            webView.goBack()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (chromeClient.isShowingCustomView()) {
                chromeClient.hideCustomView()
                return true
            }
            if (webView.canGoBack()) {
                webView.goBack()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val REQ_WRITE_STORAGE = 1002

private const val START_URL = "https://m.youtube.com/"

private val VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")
    }
}
