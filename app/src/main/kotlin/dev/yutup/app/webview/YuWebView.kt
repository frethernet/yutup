package dev.yutup.app.webview

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.WebView

@SuppressLint("ViewConstructor")
class YuWebView(context: Context) : WebView(context) {

    override fun onWindowVisibilityChanged(visibility: Int) {
        
        super.onWindowVisibilityChanged(View.VISIBLE)
    }
}
