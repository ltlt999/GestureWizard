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
    private var autoCollapseDelay = 5000L

    var gestureRecognizer: HandGestureRecognizer? = null

    private var params: WindowManager.LayoutParams? = null
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun show() {
        if (isVisible) return

        val density = context.resources.displayMetrics.density
        val previewSizePx = (PREVIEW_SIZE_DP * density).toInt()
        val handleHeightPx = (HANDLE_BAR_HEIGHT_DP * density).toInt()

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

        overlayView?.setOnTouchListener { _, event ->
            if (isCollapsed && event.action == MotionEvent.ACTION_UP) {
                toggleCollapse()
                return@setOnTouchListener true
            }
            if (!isCollapsed) handleDrag(event)
            true
        }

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

        startCamera()
    }

    private fun startCamera() {
        val previewView = overlayView?.findViewById<androidx.camera.view.PreviewView>(
            com.gesturecontrol.R.id.overlay_camera_preview
        ) ?: run { GestureLogger.e(TAG, "找不到 PreviewView"); return }

        cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture?.addListener({
            try {
                val cameraProvider = cameraProviderFuture?.get() ?: return@addListener

                val preview = Preview.Builder()
                    .build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetRotation(previewView.display?.rotation ?: 0)
                    .build()

                imageAnalysis?.setAnalyzer(Executors.newSingleThreadExecutor()) { imageProxy ->
                    gestureRecognizer?.processFrame(imageProxy)
                }

                val cameraSelector = CameraSelector.Builder()
                    .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                    .build()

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

    fun showGestureFeedback(gestureType: GestureType) {
        mainHandler.post {
            if (isCollapsed) toggleCollapse()
            scheduleAutoCollapse()

            val label = gestureLabel ?: return@post
            val iconText = when (gestureType) {
                GestureType.HAND_UP -> "👆 上滑"
                GestureType.HAND_DOWN -> "👇 下滑"
                GestureType.THUMBS_UP -> "👍 点赞"
                GestureType.NONE -> ""
            }

            statusText?.text = iconText

            label.text = iconText
            label.visibility = View.VISIBLE

            label.alpha = 0f
            label.animate()
                .alpha(1f)
                .setDuration(200)
                .start()

            mainHandler.postDelayed({
                label.animate()
                    .alpha(0f)
                    .setDuration(300)
                    .withEndAction { label.visibility = View.GONE }
                    .start()
            }, GESTURE_TOAST_DURATION_MS)
        }
    }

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

    private fun toggleCollapse() {
        if (!isVisible) return
        isCollapsed = !isCollapsed

        val previewFrame = overlayView?.findViewById<FrameLayout>(com.gesturecontrol.R.id.overlay_camera_preview)

        if (isCollapsed) {
            previewFrame?.visibility = View.GONE
            gestureLabel?.visibility = View.GONE
            autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
            adjustWindowHeight(true)
        } else {
            previewFrame?.visibility = View.VISIBLE
            gestureLabel?.visibility = View.GONE
            scheduleAutoCollapse()
            adjustWindowHeight(false)
        }
    }

    private fun adjustWindowHeight(collapsed: Boolean) {
        val p = params ?: return
        val density = context.resources.displayMetrics.density
        val previewSizePx = (PREVIEW_SIZE_DP * density).toInt()
        val handleHeightPx = (HANDLE_BAR_HEIGHT_DP * density).toInt()
        p.height = if (collapsed) handleHeightPx else previewSizePx + handleHeightPx
        overlayView?.let { windowManager.updateViewLayout(it, p) }
    }

    private fun scheduleAutoCollapse() {
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        autoCollapseRunnable = Runnable {
            if (!isCollapsed) toggleCollapse()
        }
        mainHandler.postDelayed(autoCollapseRunnable!!, autoCollapseDelay)
    }

    fun hide() {
        if (!isVisible) return

        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        autoCollapseRunnable = null

        try {
            if (cameraProviderFuture?.isDone == true) {
                cameraProviderFuture?.get()?.unbindAll()
            }
        } catch (e: Exception) {
            GestureLogger.e(TAG, "停止相机失败: ${e.message}")
        }
        imageAnalysis?.clearAnalyzer()

        try {
            overlayView?.let { windowManager.removeView(it) }
        } catch (e: Exception) {
            GestureLogger.e(TAG, "移除悬浮窗失败: ${e.message}")
        }
        overlayView = null
        isVisible = false
    }

    fun isShowing(): Boolean = isVisible
}
