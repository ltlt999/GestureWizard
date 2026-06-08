package com.gesturecontrol

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * 手势动作处理器 - 将识别到的手势转换为屏幕操作
 */
class GestureActionHandler(private val context: Context) {

    companion object {
        private const val TAG = "GestureActionHandler"
        private const val SWIPE_DURATION_MS = 200L
        private const val DOUBLE_TAP_INTERVAL_MS = 80L

        // 屏幕尺寸比例 - 滑动手势的起始/结束位置
        private const val SWIPE_START_Y_RATIO = 0.7f
        private const val SWIPE_END_Y_RATIO = 0.3f
        private const val SWIPE_X_RATIO = 0.5f
    }

    private val handler = Handler(Looper.getMainLooper())
    private var accessibilityService: GestureAccessibilityService? = null
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    /** 设置无障碍服务引用 */
    fun setAccessibilityService(service: GestureAccessibilityService?) {
        accessibilityService = service
    }

    /** 向下滑动 */
    fun performSwipeDown() {
        Log.d(TAG, "执行下滑操作")
        vibrate(100)

        val service = accessibilityService ?: run {
            Log.w(TAG, "无障碍服务未连接，无法执行下滑")
            return
        }

        val displayMetrics = context.resources.displayMetrics
        val width = displayMetrics.widthPixels
        val height = displayMetrics.heightPixels

        val x = (width * SWIPE_X_RATIO).toInt()
        val startY = (height * SWIPE_START_Y_RATIO).toInt()
        val endY = (height * SWIPE_END_Y_RATIO).toInt()

        // 从下往上滑 = 下滑操作（在短视频APP中通常是上一个视频）
        val path = Path().apply {
            moveTo(x.toFloat(), startY.toFloat())
            lineTo(x.toFloat(), endY.toFloat())
        }

        val gestureBuilder = GestureDescription.Builder()
        gestureBuilder.addStroke(
            GestureDescription.StrokeDescription(
                path, 0, SWIPE_DURATION_MS
            )
        )

        service.dispatchGesture(gestureBuilder.build(), null, null)
    }

    /** 向上滑动（下一个视频） */
    fun performSwipeUp() {
        Log.d(TAG, "执行上滑操作")
        vibrate(100)

        val service = accessibilityService ?: run {
            Log.w(TAG, "无障碍服务未连接，无法执行上滑")
            return
        }

        val displayMetrics = context.resources.displayMetrics
        val width = displayMetrics.widthPixels
        val height = displayMetrics.heightPixels

        val x = (width * SWIPE_X_RATIO).toInt()
        val startY = (height * SWIPE_END_Y_RATIO).toInt()
        val endY = (height * SWIPE_START_Y_RATIO).toInt()

        // 从下往上滑 = 上滑操作（在短视频APP中通常是下一个视频）
        val path = Path().apply {
            moveTo(x.toFloat(), startY.toFloat())
            lineTo(x.toFloat(), endY.toFloat())
        }

        val gestureBuilder = GestureDescription.Builder()
        gestureBuilder.addStroke(
            GestureDescription.StrokeDescription(
                path, 0, SWIPE_DURATION_MS
            )
        )

        service.dispatchGesture(gestureBuilder.build(), null, null)
    }

    /** 双击点赞 */
    fun performDoubleTap() {
        Log.d(TAG, "执行点赞（双击）")
        vibrate(200)

        val service = accessibilityService ?: run {
            Log.w(TAG, "无障碍服务未连接，无法执行点赞")
            return
        }

        val displayMetrics = context.resources.displayMetrics
        val centerX = displayMetrics.widthPixels / 2
        val centerY = displayMetrics.heightPixels / 2

        // 第一次点击
        val tapPath1 = Path().apply {
            moveTo(centerX.toFloat(), centerY.toFloat())
        }

        val tapBuilder1 = GestureDescription.Builder()
        tapBuilder1.addStroke(
            GestureDescription.StrokeDescription(
                tapPath1, 0, 1L
            )
        )

        // 第二次点击
        val tapPath2 = Path().apply {
            moveTo(centerX.toFloat(), centerY.toFloat())
        }

        val tapBuilder2 = GestureDescription.Builder()
        tapBuilder2.addStroke(
            GestureDescription.StrokeDescription(
                tapPath2, DOUBLE_TAP_INTERVAL_MS, 1L
            )
        )

        // 分发双击手势
        service.dispatchGesture(tapBuilder1.build(), null, null)

        handler.postDelayed({
            service.dispatchGesture(tapBuilder2.build(), null, null)
        }, DOUBLE_TAP_INTERVAL_MS)
    }

    private fun vibrate(durationMs: Long) {
        try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(
                VibrationEffect.createOneShot(
                    durationMs,
                    VibrationEffect.DEFAULT_AMPLITUDE
                )
            )
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(durationMs)
            }
        } catch (_: Exception) {}
    }
}
