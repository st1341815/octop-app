package com.octop.mobile.ui

import androidx.compose.ui.graphics.Color
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 专家颜色：服务端给的是 "#3b82f6" 这种十六进制，解析失败退回默认蓝。 */
fun parseAgentColor(hex: String?): Color {
    if (hex.isNullOrBlank()) return Color(0xFF2563EB)
    return try {
        val h = hex.removePrefix("#")
        val v = h.toLong(16)
        Color(
            if (h.length <= 6) (0xFF000000L or v).toInt() else v.toInt(),
        )
    } catch (t: Throwable) {
        Color(0xFF2563EB)
    }
}

/** epoch 秒 → 相对时间 */
fun formatRelative(epochSec: Long): String {
    if (epochSec <= 0) return ""
    val now = System.currentTimeMillis() / 1000
    val diff = now - epochSec
    return when {
        diff < 60 -> "刚刚"
        diff < 3600 -> "${diff / 60} 分钟前"
        diff < 86400 -> "${diff / 3600} 小时前"
        diff < 86400 * 7 -> "${diff / 86400} 天前"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochSec * 1000))
    }
}
