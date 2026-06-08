package com.gesturecontrol

import android.app.Application

/**
 * 全局Application类 - 持有手势动作处理器和日志系统实例
 */
class GestureControlApp : Application() {

    companion object {
        var actionHandler: GestureActionHandler? = null
            private set
        lateinit var instance: GestureControlApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        actionHandler = GestureActionHandler(this)
        GestureLogger.d("GestureControlApp", "应用启动")
    }

    override fun onTerminate() {
        super.onTerminate()
        actionHandler = null
        GestureLogger.d("GestureControlApp", "应用关闭")
    }
}
