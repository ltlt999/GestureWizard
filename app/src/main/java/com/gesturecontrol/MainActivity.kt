package com.gesturecontrol

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.gesturecontrol.databinding.ActivityMainBinding

/**
 * 主界面 - 权限管理、服务控制
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
        private const val OVERLAY_PERMISSION_REQUEST = 1001
        private const val PREF_UP = "gesture_swipe_up"
        private const val PREF_DOWN = "gesture_swipe_down"
        private const val PREF_THUMBS = "gesture_thumbs"

        /** 给 HandGestureRecognizer 调用的静态方法 */
        fun isSwipeUpEnabled(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean(PREF_UP, true)
        fun isSwipeDownEnabled(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean(PREF_DOWN, true)
        fun isThumbsUpGestureEnabled(ctx: Context) = PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean(PREF_THUMBS, true)
    }

    private lateinit var binding: ActivityMainBinding
    private var isServiceRunning = false
    private var modelReady = false

    // 相机权限请求
    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            Log.d(TAG, "相机权限已获取")
            checkOverlayPermission()
        } else {
            Toast.makeText(this, "需要相机权限才能识别手势", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupUI()
        setupListeners()
        updatePermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    private fun setupUI() {
        // 初始状态
        updateServiceStatus(false)
    }

    private fun setupListeners() {
        binding.btnToggleService.setOnClickListener {
            if (isServiceRunning) {
                stopGestureService()
            } else {
                startGestureService()
            }
        }

        // 查看日志按钮
        binding.btnViewLogs.setOnClickListener {
            showLogDialog()
        }

        // 手势开关 - 保存到 SharedPreferences
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        binding.switchUp.isChecked = prefs.getBoolean(PREF_UP, true)
        binding.switchDown.isChecked = prefs.getBoolean(PREF_DOWN, true)
        binding.switchOk.isChecked = prefs.getBoolean(PREF_THUMBS, true)
        binding.switchUp.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean(PREF_UP, c).apply() }
        binding.switchDown.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean(PREF_DOWN, c).apply() }
        binding.switchOk.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean(PREF_THUMBS, c).apply() }
    }

    /** 启动手势控制服务 */
    private fun startGestureService() {
        // 检查所有权限
        if (!checkAllPermissions()) return

        // 检查无障碍服务
        if (!isAccessibilityServiceEnabled()) {
            showAccessibilityDialog()
            return
        }

        // 启动前台服务
        val serviceIntent = Intent(this, GestureControlService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)

        isServiceRunning = true
        updateServiceStatus(true)
        Toast.makeText(this, "手势识别已启动", Toast.LENGTH_SHORT).show()
    }

    /** 停止手势控制服务 */
    private fun stopGestureService() {
        val serviceIntent = Intent(this, GestureControlService::class.java)
        stopService(serviceIntent)

        isServiceRunning = false
        updateServiceStatus(false)
        Toast.makeText(this, "手势识别已停止", Toast.LENGTH_SHORT).show()
    }

    /** 检查所有必要权限 */
    private fun checkAllPermissions(): Boolean {
        // 1. 相机权限
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
            return false
        }

        // 2. 悬浮窗权限
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(this)
        ) {
            checkOverlayPermission()
            return false
        }

        // 3. 通知权限（Android 13+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                return false
            }
        }

        return true
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 继续 */ }

    /** 检查悬浮窗权限 */
    private fun checkOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(this)
        ) {
            showOverlayPermissionDialog()
        }
    }

    /** 检查无障碍服务是否开启 */
    private fun isAccessibilityServiceEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabledServices = am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_GENERIC
        )
        return enabledServices.any {
            it.resolveInfo.serviceInfo.packageName == packageName
        }
    }

    /** 更新服务状态UI */
    private fun updateServiceStatus(running: Boolean) {
        if (running) {
            binding.statusIndicator.setBackgroundResource(
                com.gesturecontrol.R.drawable.status_indicator_on
            )
            binding.statusText.text = getString(
                com.gesturecontrol.R.string.service_running
            )
            binding.btnToggleService.text = getString(
                com.gesturecontrol.R.string.stop_service
            )
            binding.btnToggleService.setIconResource(
                com.gesturecontrol.R.drawable.ic_stop
            )
            binding.btnToggleService.backgroundTintList = ContextCompat.getColorStateList(
                this, com.gesturecontrol.R.color.error
            )
        } else {
            binding.statusIndicator.setBackgroundResource(
                com.gesturecontrol.R.drawable.status_indicator_off
            )
            binding.statusText.text = getString(
                com.gesturecontrol.R.string.service_not_running
            )
            binding.btnToggleService.text = getString(
                com.gesturecontrol.R.string.start_service
            )
            binding.btnToggleService.setIconResource(
                com.gesturecontrol.R.drawable.ic_play
            )
            binding.btnToggleService.backgroundTintList = ContextCompat.getColorStateList(
                this, com.gesturecontrol.R.color.primary
            )
        }
    }

    /** 更新权限状态文字 */
    private fun updatePermissionStatus() {
        val permissions = mutableListOf<String>()

        // 相机
        permissions.add(
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
            ) "✓ 相机权限" else "✗ 相机权限"
        )

        // 悬浮窗
        permissions.add(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                Settings.canDrawOverlays(this)
            ) "✓ 悬浮窗权限" else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) "✓ 悬浮窗权限"
            else "✗ 悬浮窗权限"
        )

        // 无障碍
        permissions.add(
            if (isAccessibilityServiceEnabled()) "✓ 无障碍服务" else "✗ 无障碍服务"
        )

        binding.permissionStatus.text = permissions.joinToString("  ·  ")
    }

    /** 显示悬浮窗权限对话框 */
    private fun showOverlayPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle("需要悬浮窗权限")
            .setMessage("请允许「手势精灵」在其他应用上层显示，以便在刷视频时显示摄像头预览")
            .setPositiveButton("去设置") { _, _ ->
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivityForResult(intent, OVERLAY_PERMISSION_REQUEST)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 显示无障碍服务对话框 */
    private fun showAccessibilityDialog() {
        AlertDialog.Builder(this)
            .setTitle("需要无障碍服务")
            .setMessage("请开启「手势精灵」的无障碍服务权限，以便执行滑动手势和点赞操作。\n\n" +
                    "设置路径：设置 → 无障碍 → 手势精灵 → 开启")
            .setPositiveButton("去设置") { _, _ ->
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                startActivity(intent)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == OVERLAY_PERMISSION_REQUEST) {
            updatePermissionStatus()
        }
    }


    /** 显示日志对话框 */
    private fun showLogDialog() {
        val logs = GestureLogger.getFormattedLogs()
        if (logs.isEmpty()) {
            android.widget.Toast.makeText(this, "暂无日志", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("运行日志")
            .setMessage(logs)
            .setPositiveButton("关闭", null)
            .setNegativeButton("清空日志") { _, _ ->
                GestureLogger.clear()
                android.widget.Toast.makeText(this, "日志已清空", android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("复制日志") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("GestureLogs", logs))
                android.widget.Toast.makeText(this, "日志已复制到剪贴板", android.widget.Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    /** 显示错误通知 */
    private fun showErrorNotification(count: Int) {
        if (count > 0) {
            binding.permissionStatus.post {
                binding.permissionStatus.text = "⚠️ 检测到 ${count} 个错误，点击查看"
                binding.permissionStatus.setOnClickListener { showLogDialog() }
                binding.permissionStatus.setTextColor(android.graphics.Color.parseColor("#FF6B6B"))
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // 不自动停止服务 - 用户可能希望后台继续运行
    }
}
