package com.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * 无障碍服务 - 负责执行屏幕手势操作（滑动、点击）
 * 需要在系统设置中手动开启
 */
class GestureAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "GestureAccessibility"
        var instance: GestureAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "无障碍服务已连接")

        // 通知手势处理器
        GestureControlApp.actionHandler?.setAccessibilityService(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 不需要处理具体事件，只用于执行手势
    }

    override fun onInterrupt() {
        Log.d(TAG, "无障碍服务被中断")
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        GestureControlApp.actionHandler?.setAccessibilityService(null)
        Log.d(TAG, "无障碍服务已销毁")
    }
}
