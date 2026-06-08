package com.gesturecontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService

/**
 * 前台手势控制服务 - 负责管理摄像头预览悬浮窗和手势识别
 * 以后台方式运行，保持手势识别不中断
 */
class GestureControlService : LifecycleService() {

    companion object {
        private const val TAG = "GestureControlService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "gesture_control_channel"
        private const val CHANNEL_NAME = "手势精灵服务"
    }

    private var cameraOverlay: CameraOverlayView? = null
    private var gestureRecognizer: HandGestureRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        GestureLogger.d(TAG, "服务创建")
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 🔴 关键修复：必须调用 super，通知 LifecycleService 的生命周期分发器
        super.onStartCommand(intent, flags, startId)
        GestureLogger.d(TAG, "服务启动")

        try {
            // 启动前台服务通知
            val notification = createNotification()
            startForeground(NOTIFICATION_ID, notification)

            // 初始化手势识别器
            gestureRecognizer = HandGestureRecognizer(this)

            // 从 SharedPreferences 读取手势开关状态
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            gestureRecognizer?.enableSwipeUp = prefs.getBoolean("gesture_swipe_up", true)
            gestureRecognizer?.enableSwipeDown = prefs.getBoolean("gesture_swipe_down", true)
            gestureRecognizer?.enableThumbsUpGesture = prefs.getBoolean("gesture_thumbs", true)
            GestureLogger.d(TAG, "手势开关: 上滑=${gestureRecognizer?.enableSwipeUp} 下滑=${gestureRecognizer?.enableSwipeDown} 点赞=${gestureRecognizer?.enableThumbsUpGesture}")

            gestureRecognizer?.onGestureDetected = { gesture ->
                handleGesture(gesture)
            }
            gestureRecognizer?.onModelReady = { ready ->
                if (ready) {
                    Log.d(TAG, "模型就绪，开始检测手势")
                } else {
                    GestureLogger.e(TAG, "模型加载失败")
                    showErrorToast("手势模型加载失败")
                }
            }
            gestureRecognizer?.initialize()

            // 创建悬浮窗
            cameraOverlay = CameraOverlayView(this)
            cameraOverlay?.gestureRecognizer = gestureRecognizer
            cameraOverlay?.show()

        } catch (e: Exception) {
            GestureLogger.e(TAG, "服务启动失败: ${e.message}", e)
            showErrorToast("启动失败: ${e.message}")
            stopSelf()
        }

        return START_STICKY
    }

    /** 处理识别到的手势 */
    private fun handleGesture(gesture: GestureType) {
        GestureLogger.d(TAG, "处理手势: $gesture")

        // UI 操作必须在主线程
        mainHandler.post {
            cameraOverlay?.showGestureFeedback(gesture)
        }

        // 执行对应操作（无障碍手势分发可以在后台线程）
        val actionHandler = GestureControlApp.actionHandler
        try {
            when (gesture) {
                GestureType.HAND_UP -> actionHandler?.performSwipeUp()
                GestureType.HAND_DOWN -> actionHandler?.performSwipeDown()
                GestureType.THUMBS_UP -> actionHandler?.performDoubleTap()
                GestureType.NONE -> {}
            }
        } catch (e: Exception) {
            GestureLogger.e(TAG, "执行手势操作失败: ${e.message}", e)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        GestureLogger.d(TAG, "服务销毁")

        try {
            cameraOverlay?.hide()
            gestureRecognizer?.release()
        } catch (e: Exception) {
            GestureLogger.e(TAG, "资源释放失败: ${e.message}", e)
        }
        cameraOverlay = null
        gestureRecognizer = null
    }

    private fun showErrorToast(msg: String) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {}
    }

    /** 创建通知渠道 */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "手势精灵后台运行通知"
                setShowBadge(false)
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    /** 创建前台服务通知 */
    private fun createNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = android.app.PendingIntent.getActivity(
            this, 0, openIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            else
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("手势精灵运行中")
            .setContentText("正在通过前置摄像头识别手势")
            .setSmallIcon(com.gesturecontrol.R.drawable.ic_notification)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
