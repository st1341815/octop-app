package com.octop.mobile.core

import android.content.Context
import android.os.Build
import com.octop.mobile.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃现场记录（兜底）：未捕获异常直接落盘到 `filesDir/crashes/`，
 * 下次启动由 UI 弹窗把堆栈摆出来，用户点「复制」就能发给开发者。
 *
 * 只做记录，不改行为：写完仍然交回系统默认处理器（进程照常被杀）。
 */
object CrashLog {
    private const val DIR = "crashes"
    private const val KEEP = 5

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val dir = File(app.filesDir, DIR).apply { runCatching { mkdirs() } }
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val ts = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val header = buildString {
                    appendLine("time: $ts")
                    appendLine("thread: ${t.name}")
                    appendLine("app: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    appendLine(
                        "device: ${Build.MANUFACTURER} ${Build.MODEL} / Android " +
                            "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                    )
                    appendLine("----")
                }
                File(dir, "crash-$ts.txt").writeText(header + sw.toString())
                // 只留最近 KEEP 份，别把用户存储塞满
                dir.listFiles()
                    ?.filter { it.name.startsWith("crash-") }
                    ?.sortedByDescending { it.name }
                    ?.drop(KEEP)
                    ?.forEach { it.delete() }
            }
            if (prev != null) {
                prev.uncaughtException(t, e)
            } else {
                // 没得交回就自己收尾，别把进程晾在半死状态
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    /** 取最近一次崩溃文本（取完即删，避免每次启动都弹）；null = 没崩过。 */
    fun takeLatest(ctx: Context): String? {
        val dir = File(ctx.applicationContext.filesDir, DIR)
        val f = dir.listFiles()
            ?.filter { it.name.startsWith("crash-") }
            ?.maxByOrNull { it.name }
            ?: return null
        val text = runCatching { f.readText() }.getOrNull()
        runCatching { f.delete() }
        return text?.takeIf { it.isNotBlank() }
    }
}
