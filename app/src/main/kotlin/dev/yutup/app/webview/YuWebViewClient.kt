package dev.yutup.app.webview

import android.content.Context
import android.util.Base64
import android.util.Log
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.yutup.app.BuildConfig
import java.io.File
import java.io.IOException

class YuWebViewClient(private val context: Context) : WebViewClient() {

    private val assetScript: String? = readAsset(context, "inject.js")

    private fun currentScript(): String? {
        if (BuildConfig.DEBUG) {
            val override = File(context.filesDir, "inject-override.js")
            if (override.exists()) {
                return try {
                    override.readText()
                } catch (e: Exception) {
                    Log.w(TAG, "override read failed, falling back to asset", e)
                    assetScript
                }
            }
        }
        return assetScript
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        currentScript()?.let { script ->

view.evaluateJavascript(script, null)
        }
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError
    ) {

if (!request.isForMainFrame) return
        val failedUrl = request.url.toString()
        view.tag = failedUrl  
        val errDesc = try { error.description?.toString() ?: "" } catch (_: Exception) { "" }
        val html = buildErrorHtml(failedUrl, errDesc)
        val b64 = Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP)
        view.loadUrl("data:text/html;charset=utf-8;base64,$b64")
    }

    private fun buildErrorHtml(url: String, desc: String): String = """
<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Ютуп</title>
<style>
  html,body{margin:0;height:100%;background:#0F0F0F;color:#fff;font-family:Roboto,sans-serif;}
  body{display:flex;flex-direction:column;align-items:center;justify-content:center;padding:24px;text-align:center;}
  h1{font-size:22px;font-weight:500;margin:0 0 12px;}
  p{font-size:14px;color:#aaa;margin:0 0 8px;line-height:1.4;}
  code{font-size:11px;color:#666;word-break:break-all;display:block;margin:8px 0 24px;}
  .row{display:flex;gap:10px;}
  button{border:none;padding:14px 24px;font-size:15px;font-weight:600;border-radius:18px;cursor:pointer;font-family:inherit;}
  .primary{background:#3ea6ff;color:#000;}
  .secondary{background:transparent;color:#fff;border:1px solid #444;}
</style>
</head>
<body>
  <h1>Не удалось загрузить</h1>
  <p>Проверьте интернет.</p>
  <code>${desc}</code>
  <div class="row">
    <button class="secondary" onclick="window.Yu&&window.Yu.goBack()">Назад</button>
    <button class="primary" onclick="window.Yu&&window.Yu.retry()">Обновить</button>
  </div>
</body>
</html>
""".trimIndent()

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest
    ): Boolean {
        val scheme = request.url.scheme?.lowercase() ?: return false

if (scheme == "intent" || scheme == "vnd.youtube" ||
            scheme == "youtube" || scheme == "youtubei"
        ) {
            Log.i(TAG, "ignoring app-link scheme=$scheme url=${request.url}")
            return true
        }

if (scheme == "http" || scheme == "https") {
            val host = request.url.host?.lowercase() ?: return false
            if (host.endsWith("youtube.com") || host == "youtu.be" ||
                host.endsWith("ytimg.com") || host.endsWith("googlevideo.com") ||
                host.endsWith("google.com") || host.endsWith("gstatic.com")
            ) {
                return false
            }
        }

return try {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, request.url)
            intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            view.context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "external URL handler failed: ${request.url}", e)
            true  
        }
    }

    private fun readAsset(context: Context, name: String): String? = try {
        context.assets.open(name).bufferedReader().use { it.readText() }
    } catch (e: IOException) {
        Log.e(TAG, "asset $name not found", e)
        null
    }

    companion object {
        private const val TAG = "YuWebViewClient"
    }
}
