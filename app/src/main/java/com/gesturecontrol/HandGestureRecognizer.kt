package com.gesturecontrol

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import kotlin.math.abs

class HandGestureRecognizer(private val context: Context) {

    companion object {
        private const val TAG = "HandGestureRecognizer"
        private const val MODEL_ASSET = "hand_landmarker.task"
        private const val GESTURE_COOLDOWN_MS = 1200L
        private const val MOVE_UP_THRESHOLD = 0.030f
        private const val MOVE_DOWN_THRESHOLD = 0.022f
        private const val DEAD_ZONE = 0.015f
        private const val HISTORY_SIZE = 10
        private const val CONFIRMATION_FRAMES = 1
    }

    private var handLandmarker: HandLandmarker? = null
    private var isModelReady = false
    private var lastGestureTime = 0L

    // 手势开关（由 GestureControlService 设置）
    var enableSwipeUp = true
    var enableSwipeDown = true
    var enableThumbsUpGesture = true

    private val wristHistory = ArrayDeque<Float>(HISTORY_SIZE)
    private var upConfirmation = 0
    private var downConfirmation = 0
    private var thumbsPreLock = 0

    var onGestureDetected: ((GestureType) -> Unit)? = null
    var onModelReady: ((Boolean) -> Unit)? = null

    fun initialize() {
        if (isModelReady) return
        loadModelFromAssets()
    }

    private fun loadModelFromAssets() {
        try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET)
                .build()

            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setMinHandDetectionConfidence(0.7f)
                .setMinTrackingConfidence(0.6f)
                .setMinHandPresenceConfidence(0.5f)
                .setNumHands(1)
                .setResultListener(this::onLandmarkResult)
                .setErrorListener { error ->
                    GestureLogger.e(TAG, "MP: ${error.message}")
                }
                .build()

            handLandmarker = HandLandmarker.createFromOptions(context, options)
            isModelReady = true
            GestureLogger.d(TAG, "手势识别模型加载成功")
            onModelReady?.invoke(true)
        } catch (e: Exception) {
            GestureLogger.e(TAG, "模型加载失败: ${e.message}", e)
            isModelReady = false
            onModelReady?.invoke(false)
        }
    }

    fun processFrame(imageProxy: ImageProxy) {
        if (!isModelReady || handLandmarker == null) return

        try {
            val bitmap = imageProxyToBitmap(imageProxy) ?: return
            val mpImage = BitmapImageBuilder(bitmap).build()
            handLandmarker?.detectAsync(mpImage, System.currentTimeMillis())
        } catch (e: Exception) {
            GestureLogger.e(TAG, "处理相机帧失败: ${e.message}")
        } finally {
            imageProxy.close()
        }
    }

    // ==================== 图像格式转换 ====================

    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            val image = imageProxy.image ?: return null
            if (image.format == ImageFormat.YUV_420_888) {
                val nv21 = yuv420888ToNv21(image)
                val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
                val out = ByteArrayOutputStream()
                yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), 90, out)
                val jpegData = out.toByteArray()
                BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }.let { opts ->
                    BitmapFactory.decodeByteArray(jpegData, 0, jpegData.size, opts)
                }
            } else null
        } catch (e: Exception) {
            GestureLogger.e(TAG, "图像转换失败: ${e.message}")
            null
        }
    }

    private fun yuv420888ToNv21(image: android.media.Image): ByteArray {
        val planes = image.planes
        val yBuffer = planes[0].buffer
        val uBuffer = planes[1].buffer
        val vBuffer = planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()
        val nv21 = ByteArray(ySize + uSize + vSize)

        yBuffer.get(nv21, 0, ySize)

        val uvRowStride = planes[1].rowStride
        val uvPixelStride = planes[1].pixelStride
        var uvIndex = ySize
        val halfH = image.height / 2
        val halfW = image.width / 2

        for (row in 0 until halfH) {
            for (col in 0 until halfW) {
                val idx = row * uvRowStride + col * uvPixelStride
                nv21[uvIndex++] = if (idx < vSize) vBuffer.get(idx) else 0
                nv21[uvIndex++] = if (idx < uSize) uBuffer.get(idx) else 0
            }
        }
        return nv21
    }

    // ==================== 手势检测逻辑 ====================

    private fun onLandmarkResult(result: HandLandmarkerResult, input: MPImage) {
        if (result.landmarks().isEmpty()) {
            resetTracking()
            return
        }

        val landmarks = result.landmarks()[0]
        val now = System.currentTimeMillis()

        if (now - lastGestureTime < GESTURE_COOLDOWN_MS) return

        // 1. 优先检测竖大拇指
        // 预锁：拇指一伸直就锁滑动，给大拇指判定留时间
        val thumbTip = landmarks[4]
        val thumbIP = landmarks[3]
        val wrist = landmarks[0]
        if (thumbTip.y() < thumbIP.y() && thumbTip.y() < wrist.y() - 0.04f) {
            thumbsPreLock = 6
        }
        if (enableThumbsUpGesture && isThumbsUp(landmarks)) {
            GestureLogger.d(TAG, "检测到: 竖大拇指")
            triggerGesture(GestureType.THUMBS_UP, now)
            return
        }
        if (thumbsPreLock > 0) {
            thumbsPreLock--
            return // 锁住，不做滑动检测
        }

        // 2. 检测手部上下挥动
        if (enableSwipeUp || enableSwipeDown) {
            detectHandMovement(landmarks, now)
        }
    }

    /** 检测竖大拇指 */
    private fun isThumbsUp(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>
    ): Boolean {
        val thumbTip = landmarks[4]
        val thumbIP = landmarks[3]
        val thumbMCP = landmarks[2]

        val thumbExtended = thumbTip.y() < thumbIP.y() && thumbIP.y() < thumbMCP.y()

        val handCenterX = landmarks[9].x()
        val thumbAligned = abs(thumbTip.x() - handCenterX) < 0.3f

        val curledCount = listOf(
            landmarks[8].y()  > landmarks[6].y(),
            landmarks[12].y() > landmarks[10].y(),
            landmarks[16].y() > landmarks[14].y(),
            landmarks[20].y() > landmarks[18].y()
        ).count { it }

        val otherTipsY = listOf(
            landmarks[8].y(), landmarks[12].y(),
            landmarks[16].y(), landmarks[20].y()
        )
        val thumbHigher = thumbTip.y() < otherTipsY.average() - 0.1f

        return thumbExtended && thumbAligned && thumbHigher && curledCount >= 3
    }

    /** 检测手部上下挥动 - 总位移法（捕捉真实轨迹，不被帧间抖动稀释） */
    private fun detectHandMovement(
        landmarks: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>,
        now: Long
    ) {
        val wristY = landmarks[0].y()

        wristHistory.addLast(wristY)
        if (wristHistory.size > HISTORY_SIZE) wristHistory.removeFirst()
        if (wristHistory.size < 3) return

        // 总位移 = 最新 - 最旧，反映整个窗口内的真实移动量
        val totalDelta = wristY - wristHistory.elementAt(0)

        // 死区：过滤 MediaPipe 自然抖动，不给挥手就不触发
        if (abs(totalDelta) < DEAD_ZONE) {
            upConfirmation = maxOf(upConfirmation - 1, 0)
            downConfirmation = maxOf(downConfirmation - 1, 0)
            return
        }

        when {
            totalDelta < -MOVE_UP_THRESHOLD -> {
                upConfirmation++
                downConfirmation = 0
                if (upConfirmation >= CONFIRMATION_FRAMES && enableSwipeUp) {
                    GestureLogger.d(TAG, "检测到: 手上挥 (Δ=${"%.3f".format(totalDelta)})")
                    triggerGesture(GestureType.HAND_UP, now)
                    upConfirmation = 0
                }
            }
            totalDelta > MOVE_DOWN_THRESHOLD -> {
                downConfirmation++
                upConfirmation = 0
                if (downConfirmation >= CONFIRMATION_FRAMES && enableSwipeDown) {
                    GestureLogger.d(TAG, "检测到: 手下挥 (Δ=${"%.3f".format(totalDelta)})")
                    triggerGesture(GestureType.HAND_DOWN, now)
                    downConfirmation = 0
                }
            }
            else -> {
                upConfirmation = maxOf(upConfirmation - 1, 0)
                downConfirmation = maxOf(downConfirmation - 1, 0)
            }
        }
    }

    private fun triggerGesture(type: GestureType, timestamp: Long) {
        lastGestureTime = timestamp
        resetTracking()
        onGestureDetected?.invoke(type)
    }

    private fun resetTracking() {
        wristHistory.clear()
        upConfirmation = 0
        downConfirmation = 0
        thumbsPreLock = 0
    }

    fun release() {
        handLandmarker?.close()
        handLandmarker = null
        isModelReady = false
        resetTracking()
    }
}
