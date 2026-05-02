# See: https://developer.android.com/build/shrink-code

# Save line numbers in stack traces
-keepattributes SourceFile,LineNumberTable

# WebView JavaScript interfaces (used by future inject bridges)
-keepclassmembers class dev.yutup.app.webview.** {
    public *;
}
