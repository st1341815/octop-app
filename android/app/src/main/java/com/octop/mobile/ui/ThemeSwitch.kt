package com.octop.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.octop.mobile.core.ThemeMode

/** 当前外观模式；由 MainActivity 注入（state 变化 → 整个 App 换色）。 */
val LocalThemeMode = staticCompositionLocalOf { ThemeMode.SYSTEM }

/** 切换外观并落盘。 */
val LocalSetThemeMode = staticCompositionLocalOf<(ThemeMode) -> Unit> { {} }

/** 顶栏的深浅色切换：图标随当前模式变（跟随系统 / 浅色 / 深色），点开三选一。 */
@Composable
fun ThemeModeButton(modifier: Modifier = Modifier) {
    val cur = LocalThemeMode.current
    val set = LocalSetThemeMode.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            Icon(
                when (cur) {
                    ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                    ThemeMode.LIGHT -> Icons.Default.LightMode
                    ThemeMode.DARK -> Icons.Default.DarkMode
                },
                contentDescription = "外观：${cur.label}",
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ThemeMode.entries.forEach { m ->
                DropdownMenuItem(
                    text = { Text(m.label) },
                    onClick = {
                        set(m)
                        open = false
                    },
                    trailingIcon = if (m == cur) {
                        { Icon(Icons.Default.Check, contentDescription = "当前") }
                    } else null,
                )
            }
        }
    }
}

/** 设置对话框里的「外观」三选一：跟随系统 / 浅色 / 深色（跟网络模式同款 FilterChip）。 */
@Composable
fun ThemeModeSelector(mode: ThemeMode, onChange: (ThemeMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { m ->
            FilterChip(
                selected = mode == m,
                onClick = { onChange(m) },
                label = { Text(m.label) },
            )
        }
    }
}
