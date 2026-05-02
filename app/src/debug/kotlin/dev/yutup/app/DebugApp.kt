package dev.yutup.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import dev.yutup.app.dev.DevAgent

class DebugApp : App() {

    override fun onCreate() {
        super.onCreate()
        DevAgent.init(this)
        registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is MainActivity) DevAgent.attachWebView(activity.webView)
            }
            override fun onActivityDestroyed(activity: Activity) {
                if (activity is MainActivity) DevAgent.detachWebView()
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        })
    }
}
