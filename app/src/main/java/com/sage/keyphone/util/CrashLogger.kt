package com.sage.keyphone.util

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃日志（v1.3.0）。
 *
 * 这个应用是给家里人用的功能机，出问题时报错信息很难靠口头描述传回来——
 * 「点一下就退了」这种情况，没有堆栈根本没法定位。所以把未捕获异常落盘，
 * 用户在「关于应用 → 崩溃日志」里一键分享出来。
 *
 * 关键约定：
 * - **只写应用私有目录**（`filesDir/crash`），不需要任何存储权限，卸载即清空；
 * - 写日志本身用 `runCatching` 包住，绝不能因为记日志失败把原异常吞掉；
 * - 记完照常交给系统默认处理器，闪退行为不变（否则等于把崩溃藏起来）；
 * - 最多保留 [MAX_FILES] 份，避免反复崩溃把空间吃满。
 */
object CrashLogger {

    private const val DIR_NAME = "crash"
    private const val MAX_FILES = 5
    private const val PREFIX = "crash_"
    private const val SUFFIX = ".txt"

    /** 装到默认未捕获异常处理器上。重复调用无副作用（每次都是同一套包装） */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // 记日志失败也不能影响后续流程
            runCatching { write(app, thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun dir(context: Context): File = File(context.filesDir, DIR_NAME)

    private fun write(context: Context, thread: Thread, throwable: Throwable) {
        val folder = dir(context)
        if (!folder.exists()) folder.mkdirs()

        val stack = StringWriter().also { writer ->
            PrintWriter(writer).use { throwable.printStackTrace(it) }
        }.toString()

        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val text = buildString {
            appendLine("时间：$stamp")
            appendLine("版本：${appVersion(context)}")
            appendLine("机型：${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("系统：Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
            appendLine("线程：${thread.name}")
            appendLine("异常：${throwable.javaClass.name}: ${throwable.message ?: ""}")
            appendLine("──────────────────────────────")
            append(stack)
        }

        val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        File(folder, "$PREFIX$fileStamp$SUFFIX").writeText(text)

        // 只保留最近几份：新文件按名字倒序排在最前
        folder.listFiles()
            ?.filter { it.name.startsWith(PREFIX) }
            ?.sortedByDescending { it.name }
            ?.drop(MAX_FILES)
            ?.forEach { runCatching { it.delete() } }
    }

    private fun appVersion(context: Context): String = runCatching {
        val pm = context.packageManager
        val info = pm.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("未知")

    /** 全部崩溃记录，最新的在前 */
    fun readAll(context: Context): List<String> =
        dir(context).listFiles()
            ?.filter { it.name.startsWith(PREFIX) }
            ?.sortedByDescending { it.name }
            ?.mapNotNull { runCatching { it.readText() }.getOrNull() }
            ?: emptyList()

    fun count(context: Context): Int =
        dir(context).listFiles()?.count { it.name.startsWith(PREFIX) } ?: 0

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { runCatching { it.delete() } }
    }

    /**
     * 分享全部崩溃记录。没有记录时返回 false，由调用方给提示——
     * 不要在这里弹 Toast，提示语的风格要跟界面一致。
     */
    fun share(context: Context): Boolean {
        val logs = readAll(context)
        if (logs.isEmpty()) return false
        val body = buildString {
            appendLine("SAGE 按键机 崩溃日志（共 ${logs.size} 条）")
            appendLine()
            logs.forEachIndexed { index, log ->
                appendLine("========== 记录 ${index + 1} ==========")
                appendLine(log.trim())
                appendLine()
            }
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SAGE 按键机 崩溃日志")
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(send, "发送崩溃日志")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(chooser) }.isSuccess
    }
}
