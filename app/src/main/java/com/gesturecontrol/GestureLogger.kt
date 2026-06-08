package com.gesturecontrol

import android.util.Log
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.Locale

/**
 * 手势精灵日志系统 - 内存环形缓冲区，记录所有错误和事件
 */
object GestureLogger {

    private const val TAG = "GestureLogger"
    private const val MAX_LOG_ENTRIES = 200

    data class LogEntry(
        val timestamp: Long,
        val level: String,
        val tag: String,
        val message: String
    )

    private val logs = ArrayList<LogEntry>(MAX_LOG_ENTRIES)
    private val listeners = ArrayList<(LogEntry) -> Unit>()

    fun d(tag: String, msg: String) = addLog("D", tag, msg)
    fun w(tag: String, msg: String) = addLog("W", tag, msg)
    fun e(tag: String, msg: String) = addLog("E", tag, msg)
    fun e(tag: String, msg: String, throwable: Throwable) {
        addLog("E", tag, "$msg | $throwable.message ${throwable.stackTraceToString()}")
    }

    private fun addLog(level: String, tag: String, msg: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, tag, msg)
        synchronized(logs) {
            logs.add(entry)
            if (logs.size > MAX_LOG_ENTRIES) logs.removeAt(0)
        }
        // 同时输出到 Android Logcat
        when (level) {
            "E" -> Log.e(tag, msg)
            "W" -> Log.w(tag, msg)
            else -> Log.d(tag, msg)
        }
        // 通知监听器（UI更新）
        synchronized(listeners) {
            listeners.forEach { it(entry) }
        }
    }

    fun getLogs(): List<LogEntry> = synchronized(logs) { ArrayList(logs) }

    fun getErrorLogs(): List<LogEntry> = synchronized(logs) {
        logs.filter { it.level == "E" }
    }

    fun addListener(listener: (LogEntry) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    fun removeListener(listener: (LogEntry) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun clear() { synchronized(logs) { logs.clear() } }

    fun getFormattedLogs(): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder()
        synchronized(logs) {
            logs.forEach { entry ->
                sb.append("[${sdf.format(Date(entry.timestamp))}] [${entry.level}] [${entry.tag}] ${entry.message}\n")
            }
        }
        return sb.toString().trimEnd()
    }
}
