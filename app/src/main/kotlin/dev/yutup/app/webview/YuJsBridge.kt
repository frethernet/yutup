package dev.yutup.app.webview

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import java.lang.ref.WeakReference

class YuJsBridge(private val context: Context) {

    private var webViewRef: WeakReference<WebView> = WeakReference(null)
    private val mainHandler = Handler(Looper.getMainLooper())

fun attachWebView(webView: WebView) {
        webViewRef = WeakReference(webView)
    }

    @JavascriptInterface
    fun log(level: String, message: String) {
        when (level) {
            "error" -> Log.e(TAG, message)
            "warn" -> Log.w(TAG, message)
            else -> Log.i(TAG, message)
        }
    }

@JavascriptInterface
    fun reload() {
        mainHandler.post {
            webViewRef.get()?.reload()
        }
    }

@JavascriptInterface
    fun mediaSessionUpdate(json: String) {
        try {
            dev.yutup.app.media.MediaSessionHolder.update(org.json.JSONObject(json))
        } catch (e: Exception) {
            Log.w(TAG, "mediaSessionUpdate failed: ${e.message}")
        }
    }

@JavascriptInterface
    fun retry() {
        mainHandler.post {
            val wv = webViewRef.get() ?: return@post
            
            val url = (wv.tag as? String) ?: "https://m.youtube.com/"
            wv.loadUrl(url)
        }
    }

@JavascriptInterface
    fun goBack() {
        mainHandler.post {
            val wv = webViewRef.get() ?: return@post
            if (wv.canGoBack()) wv.goBack() else wv.loadUrl("https://m.youtube.com/")
        }
    }

@JavascriptInterface
    fun requestDownload(url: String, pageTitle: String) {
        mainHandler.post {
            (context as? dev.yutup.app.MainActivity)?.showDownloadDialog(url, pageTitle)
        }
    }

@JavascriptInterface
    fun openByLink() {
        mainHandler.post {
            (context as? dev.yutup.app.MainActivity)?.showOpenByLinkDialog()
        }
    }

@JavascriptInterface
    fun share(text: String, title: String) {
        mainHandler.post {
            try {
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                    if (title.isNotEmpty()) putExtra(android.content.Intent.EXTRA_SUBJECT, title)
                }
                val chooser = android.content.Intent.createChooser(intent, null).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            } catch (e: Exception) {
                Log.w(TAG, "share failed: ${e.message}")
            }
        }
    }

    companion object {
        const val NAME = "Yu"
        private const val TAG = "YuJsBridge"
    }
}
