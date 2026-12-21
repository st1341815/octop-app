package com.octop.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.octop.mobile.core.NetMode
import com.octop.mobile.core.ThinkMode

/** 地址输入框的占位示例（内网/外网）。外网端口必须是对外开放的那个，不是内网端口。 */
const val SAMPLE_LAN = "http://192.168.1.10:8089"
const val SAMPLE_WAN = "https://octop.example.com:8443"

/** 网络模式三选一：自动 / 内网 / 外网 */
@Composable
fun NetModeSelector(mode: NetMode, onChange: (NetMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NetMode.entries.forEach { m ->
            FilterChip(
                selected = mode == m,
                onClick = { onChange(m) },
                label = { Text(m.label) },
            )
        }
    }
}

/** 思考过程三选一：折叠（默认）/ 展开 / 不显示 */
@Composable
fun ThinkModeSelector(mode: ThinkMode, onChange: (ThinkMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThinkMode.entries.forEach { m ->
            FilterChip(
                selected = mode == m,
                onClick = { onChange(m) },
                label = { Text(m.label) },
            )
        }
    }
}
