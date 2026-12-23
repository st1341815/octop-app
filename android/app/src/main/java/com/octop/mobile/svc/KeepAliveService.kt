package com.octop.mobile.svc

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.octop.mobile.R

/**
 * 前台服务：把进程优先级抬到前台，避免息屏/切后台时被系统杀掉 WebSocket。
 * 只做一件事——挂着这条通知让进程活着；连接本身在 ChatController/ChatSocket 里。
 *
 * 类型用 `specialUse`（长期保活一个自建服务的长连接），**不能用 `dataSync`**：
 * Android 15（API 35）起 `dataSync` 前台服务有 6 小时/24h 的时长上限，到点系统回调
 * `onTimeout(startId, fgsType)`，几秒内不 `stopSelf()` 就抛
 * `RemoteServiceException$ForegroundServiceDidNotStopInTimeException` 把进程崩掉
 * （v1.1.5 在 Android 17 上报的就是这个）。`specialUse` 没有这个时长上限。
 */
class KeepAliveService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_octop)
            .setContentTitle("Octop 会话已连接")
            .setContentText("正在保持与服务器的连接")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
        return START_STICKY
    }

    /**
     * Android 15+（API 35）：dataSync / mediaProcessing 等限时前台服务超时回调。
     * 现在用 specialUse 不会走到这里，但兜一手：超时就老老实实停掉，绝不留给系统抛异常崩进程。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        runCatching { stopSelf() }
    }

    /** Android 14（API 34）：shortService 超时回调（本应用没用到该类型，同样兜一手）。 */
    override fun onTimeout(startId: Int) {
        runCatching { stopSelf() }
    }

    override fun onDestroy() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, "会话连接", NotificationManager.IMPORTANCE_LOW)
        ch.description = "保持 Octop 会话连接的后台通知"
        nm.createNotificationChannel(ch)
    }

    companion object {
        const val CHANNEL_ID = "octop_keepalive"
        const val NOTIF_ID = 1001

        fun start(ctx: Context) {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, KeepAliveService::class.java))
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, KeepAliveService::class.java)) }
        }
    }
}
