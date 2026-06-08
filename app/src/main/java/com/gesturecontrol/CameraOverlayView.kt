package com.gesturecontrol

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors

/**
 * 悬浮摄像头预览窗口 - 在其他应用上层显示
 */
class CameraOverlayView(private val context: Context) {

    companion object {
        private const val TAG = "CameraOverlay"
        private const val PREVIEW_SIZE_DP = 160
        private const val HANDLE_BAR_HEIGHT_DP = 40
        private const val ANIMATION_DURATION_MS = 300L
        private const val GESTURE_TOAST_DURATION_MS = 2000L
    }

    private val windowManager: WindowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayView: View? = null
    private var cameraPreview: FrameLayout? = null
    private var gestureLabel: TextView? = null
    private var statusText: TextView? = null
    private var handleBar: LinearLayout? = null
    private var cameraProviderFuture: ListenableFuture<ProcessCameraProvider>? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var isVisible = false
    private var isCollapsed = false
    private var autoCollapseRunnable: Runnable? = null
    private var autoCollapseDelay = 5000L // 5秒无手势自动最小化

    // 手势识别器引用
    var gestureRecognizer: HandGestureRecognizer? = null

    // 布局参数
    private var params: WindowManager.LayoutParams? = null
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f

    /** 创建悬浮窗 */
    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show() {
        if (isVisible) return

        val density = context.resources.displayMetrics.density
        val previewSizePx = (PREVIEW_SIZE_DP * density).toInt()
        val handleHeightPx = (HANDLE_BAR_HEIGHT_DP * density).toInt()

        // 使用 themed context inflate，避免 Service 上下文没有主题导致崩溃
        val themedContext = android.view.ContextThemeWrapper(context, com.gesturecontrol.R.style.Theme_GestureControl)
        overlayView = LayoutInflater.from(themedContext).inflate(
            com.gesturecontrol.R.layout.overlay_controls, null
        )

        cameraPreview = overlayView?.findViewById(R.id.overlay_camera_preview)
        gestureLabel = overlayView?.findViewById(R.id.overlay_gesture_label)
        statusText = overlayView?.findViewById(R.id.overlay_status_text)
        handleBar = overlayView?.findViewById(R.id.overlay_handle_bar)

        val closeBtn = overlayView?.findViewById<ImageButton>(R.id.btn_overlay_close)
        val minimizeBtn = overlayView?.findViewById<ImageButton>(R.id.btn_overlay_minimize)

        closeBtn?.setOnClickListener { hide() }
        minimizeBtn?.setOnClickListener { toggleCollapse() }

        // 设置拖拽（折叠状态下轻触展开）
        overlayView?.setOnTouchListener { _, event ->
            if (isCollapsed && event.action == MotionEvent.ACTION_UP) {
                toggleCollapse()
                return@setOnTouchListener true
            }
            if (!isCollapsed) handleDrag(event)
            true
        }

        // 设置悬浮窗参数
        params = WindowManager.LayoutParams(
            previewSizePx,
            previewSizePx + handleHeightPx,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = context.resources.displayMetrics.widthPixels - previewSizePx - 16
            y = 200
        }

        try {
            windowManager.addView(overlayView, params)
        } catch (e: Exception) {
            GestureLogger.e(TAG, "悬浮窗添加失败: ${e.message}")
            return
        }
        isVisible = true

        // 启动相机
        startCamera()
    }

    /** 开始相机预览 */
    private fun startCamera() {
        val previewView = overlayView?.findViewById<androidx.camera.view.PreviewView>(
            com.gesturecontrol.R.id.overlay_camera_preview
        ) ?: run { GestureLogger.e(TAG, "找不到 PreviewView"); return }

        cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture?.addListener({
            try {
                val cameraProvider = cameraProviderFuture?.get() ?: return@addListener

                // 预览
                val preview = Preview.Builder()
                    .build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                // 图像分析
                imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(previewView.display?.rotation ?: 0)
                    .build()

                imageAnalysis?.setAnalyzer(Executors.newSingleThreadExecutor()) { imageProxy ->
                    gestureRecognizer?.processFrame(imageProxy)
                }

                // 选择前置摄像头
                val cameraSelector = CameraSelector.Builder()
                    .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                    .build()

                // 绑定到 LifecycleOwner（GestureControlService 实现了 LifecycleService）
                val lifecycleOwner = context as? LifecycleOwner
                if (lifecycleOwner == null) {
                    GestureLogger.e(TAG, "Context 不是 LifecycleOwner，无法启动相机")
                    return@addListener
                }

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    preview,
                    imageAnalysis!!
                )
                GestureLogger.d(TAG, "相机已启动")
                scheduleAutoCollapse()
            } catch (e: Exception) {
                GestureLogger.e(TAG, "相机启动失败: ${e.message}", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** 显示手势识别结果 */
    fun showGestureFeedback(gestureType: GestureType) {
        mainHandler.post {
            // 如果折叠了，先展开显示反馈
            if (isCollapsed) toggleCollapse()
            // 刷新自动隐藏计时
            scheduleAutoCollapse()

            val label = gestureLabel ?: return@post
            val iconText = when (gestureType) {
                GestureType.HAND_UP -> "👆 上滑"
                GestureType.HAND_DOWN -> "👇 下滑"
                GestureType.THUMBS_UP -> "👍 点赞"
                GestureType.NONE -> ""
            }

            // 更新手柄栏状态文字（折叠时仍可见）
            statusText?.text = iconText

            label.text = iconText
            label.visibility = View.VISIBLE

            // 淡入
            label.alpha = 0f
            label.animate()
                .alpha(1f)
                .setDuration(200)
                .start()

            // 2秒后淡出
            mainHandler.postDelayed({
                label.animate()
                    .alpha(0f)
                    .setDuration(300)
                    .withEndAction { label.visibility = View.GONE }
                    .start()
            }, GESTURE_TOAST_DURATION_MS)
        }
    }

    /** 处理拖拽 */
    private fun handleDrag(event: MotionEvent): Boolean {
        params?.let { p ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = p.x
                    initialY = p.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = initialX + (event.rawX - initialTouchX).toInt()
                    p.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(overlayView, p)
                }
            }
        }
        return true
    }

    /** 折叠/展开 */
    private fun toggleCollapse() {
        if (!isVisible) return
        isCollapsed = !isCollapsed

        val previewFrame = overlayView?.findViewById<FrameLayout>(com.gesturecontrol.R.id.overlay_camera_preview)

        if (isCollapsed) {
            // 折叠：隐藏摄像头预览，保留手柄栏（显示状态文字）
            previewFrame?.visibility = View.GONE
            gestureLabel?.visibility = View.GONE
            autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
            // 调整窗口高度为手柄栏高度
            adjustWindowHeight(true)
        } else {
            // 展开：恢复全部
            previewFrame?.visibility = View.VISIBLE
            gestureLabel?.visibility = View.GONE  // 默认隐藏，有手势才显示
            scheduleAutoCollapse()
            adjustWindowHeight(false)
        }
    }

    /** 调整窗口高度 */
    private fun adjustWindowHeight(collapsed: Boolean) {
        val p = params ?: return
        val density = context.resources.displayMetrics.density
        val previewSizePx = (PREVIEW_SIZE_DP * density).toInt()
        val handleHeightPx = (HANDLE_BAR_HEIGHT_DP * density).toInt()
        p.height = if (collapsed) handleHeightPx else previewSizePx + handleHeightPx
        overlayView?.let { windowManager.updateViewLayout(it, p) }
    }

    /** 自动折叠计时 */
    private fun scheduleAutoCollapse() {
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        autoCollapseRunnable = Runnable {
            if (!isCollapsed) toggleCollapse()
        }
        mainHandler.postDelayed(autoCollapseRunnable!!, autoCollapseDelay)
    }

    /** 隐藏悬浮窗 */
    fun hide() {
        if (!isVisible) return

        // 清理自动折叠计时
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        autoCollapseRunnable = null

        // 安全停止相机
        try {
            if (cameraProviderFuture?.isDone == true) {
                cameraProviderFuture?.get()?.unbindAll()
            }
        } catch (e: Exception) {
            GestureLogger.e(TAG, "停止相机失败: ${e.message}")
        }
        imageAnalysis?.clearAnalyzer()

        // 移除视图
        try {
            overlayView?.let { windowManager.removeView(it) }
        } catch (e: Exception) {
            GestureLogger.e(TAG, "移除悬浮窗失败: ${e.message}")
        }
        overlayView = null
        isVisible = false
    }

    /** 是否可见 */
    fun isShowing(): Boolean = isVisible
}
