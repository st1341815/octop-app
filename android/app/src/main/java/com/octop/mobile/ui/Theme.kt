package com.octop.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.octop.mobile.core.ThemeMode

/**
 * Blueprint 设计系统（方案 E）的语义色板。
 *
 * 两套取值：Dark（深蓝图纸）/ Light（图纸白）。切换只换 token 值，结构 / 字号 / 间距不动。
 * 完整对照表见 generated/octop-android-redesign/README.md 与 tokens.png。
 *
 * 约定：
 *  - [accent] 只做「标注黄」的**填充块**（发送键、选中页签、未读角标），块上的字用 [accentInk]；
 *  - 要做**前景色**（文字、光标、未读点、进度条）一律用 [accentText]——浅色下它是压深的赭黄，
 *    深色下与 accent 同色，两套对比度都过 WCAG AA；
 *  - [grid] 是 26px 网格线，只在页面底色上叠，别在卡片上再叠一层。
 */
@Immutable
data class BlueprintColors(
    val background: Color,
    val grid: Color,
    val panel: Color,       // 顶栏 / 输入栏 / 代码块底
    val card: Color,        // 线框卡片
    val line: Color,
    val lineStrong: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,      // 标注黄（填充块）
    val accentInk: Color,   // 黄块上的字
    val accentText: Color,  // 黄色文字 / 前景强调
    val accentLine: Color,  // 黄色描边
    val bubbleBg: Color,    // 用户消息块
    val bubbleLine: Color,
    val bubbleText: Color,
    /** 专家（assistant）回复正文。深色下用纯白，比 [text] 的蓝白更「实」。 */
    val replyText: Color,
    val codeBg: Color,
    val codeText: Color,
    val codeKey: Color,
    val ok: Color,
    val warn: Color,
    val err: Color,
    val gridStep: Dp = 26.dp,
)

val BlueprintDark = BlueprintColors(
    background = Color(0xFF0C2438),
    grid = Color(0x0DFFFFFF),
    panel = Color(0xFF0A1E30),
    card = Color(0xFF0B2338),
    line = Color(0xFF2C567C),
    lineStrong = Color(0xFF5E93C2),
    text = Color(0xFFE8F1FA),
    text2 = Color(0xFF9FBFDC),
    text3 = Color(0xFF6E94B8),
    accent = Color(0xFFFFC857),
    accentInk = Color(0xFF12233A),
    accentText = Color(0xFFFFC857),
    accentLine = Color(0xFF7A6330),
    bubbleBg = Color(0xFF24343B),
    bubbleLine = Color(0xFF7A6330),
    bubbleText = Color(0xFFFFF3D6),
    replyText = Color(0xFFFFFFFF),
    codeBg = Color(0xFF0A1E30),
    codeText = Color(0xFFA9C6E0),
    codeKey = Color(0xFFFFC857),
    ok = Color(0xFF4FD69C),
    warn = Color(0xFFFFC857),
    err = Color(0xFFFF7A6B),
)

val BlueprintLight = BlueprintColors(
    background = Color(0xFFEEF3F8),
    grid = Color(0x0F0F2A44),
    panel = Color(0xFFF7FAFD),
    card = Color(0xFFFAFCFE),
    line = Color(0xFFC6D5E3),
    lineStrong = Color(0xFF4A7CA8),
    text = Color(0xFF0F2A44),
    text2 = Color(0xFF4A6784),
    text3 = Color(0xFF566E86),
    accent = Color(0xFFF2B33D),
    accentInk = Color(0xFF12233A),
    accentText = Color(0xFF8A5200),
    accentLine = Color(0xFFD9B36A),
    bubbleBg = Color(0xFFFFF4DA),
    bubbleLine = Color(0xFFD9A23F),
    bubbleText = Color(0xFF3B2E10),
    replyText = Color(0xFF0F2A44),
    codeBg = Color(0xFFE4EDF6),
    codeText = Color(0xFF274B6B),
    codeKey = Color(0xFF8A5200),
    ok = Color(0xFF0F7A50),
    warn = Color(0xFF8A5200),
    err = Color(0xFFB3261E),
)

/** 把 Blueprint 色板映射到 Material 3 的角色，现有 MaterialTheme.colorScheme.* 调用即可直接吃到新配色。 */
private val DarkScheme = darkColorScheme(
    primary = BlueprintDark.accent,
    onPrimary = BlueprintDark.accentInk,
    primaryContainer = BlueprintDark.bubbleBg,
    onPrimaryContainer = BlueprintDark.bubbleText,
    secondary = BlueprintDark.text2,
    onSecondary = BlueprintDark.background,
    secondaryContainer = Color(0xFF17324A),
    onSecondaryContainer = Color(0xFFCFE2F4),
    tertiary = BlueprintDark.lineStrong,
    onTertiary = BlueprintDark.background,
    tertiaryContainer = Color(0xFF1A3E5C),
    onTertiaryContainer = Color(0xFFD6E8F8),
    background = BlueprintDark.background,
    onBackground = BlueprintDark.text,
    surface = BlueprintDark.panel,
    onSurface = BlueprintDark.text,
    surfaceVariant = Color(0xFF123049),
    onSurfaceVariant = BlueprintDark.text2,
    surfaceTint = BlueprintDark.accent,
    inverseSurface = BlueprintDark.text,
    inverseOnSurface = BlueprintDark.background,
    inversePrimary = BlueprintLight.accentText,
    error = BlueprintDark.err,
    onError = Color(0xFF2B0A07),
    errorContainer = Color(0xFF4A1A15),
    onErrorContainer = Color(0xFFFFD9D4),
    // outline 在本项目里被当成「三级文字」用（如「草稿 · 仅供参考」），所以给 text3 而不是 line
    outline = BlueprintDark.text3,
    outlineVariant = BlueprintDark.line,
    scrim = Color.Black,
)

private val LightScheme = lightColorScheme(
    primary = BlueprintLight.accent,
    onPrimary = BlueprintLight.accentInk,
    primaryContainer = BlueprintLight.bubbleBg,
    onPrimaryContainer = BlueprintLight.bubbleText,
    secondary = BlueprintLight.text2,
    onSecondary = Color.White,
    secondaryContainer = BlueprintLight.codeBg,
    onSecondaryContainer = BlueprintLight.codeText,
    tertiary = BlueprintLight.lineStrong,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD9E6F2),
    onTertiaryContainer = BlueprintLight.text,
    background = BlueprintLight.background,
    onBackground = BlueprintLight.text,
    surface = BlueprintLight.panel,
    onSurface = BlueprintLight.text,
    surfaceVariant = BlueprintLight.codeBg,
    onSurfaceVariant = BlueprintLight.text2,
    surfaceTint = BlueprintLight.accent,
    inverseSurface = BlueprintLight.text,
    inverseOnSurface = BlueprintLight.text,
    inversePrimary = BlueprintDark.accent,
    error = BlueprintLight.err,
    onError = Color.White,
    errorContainer = Color(0xFFFBE3DF),
    onErrorContainer = Color(0xFF5C1A13),
    outline = BlueprintLight.text3,
    outlineVariant = BlueprintLight.line,
    scrim = Color.Black,
)

/** 方案 E 是直角硬边，全套 shape 归零（个别地方显式写的 RoundedCornerShape 不受影响）。 */
private val FlatShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

val LocalBlueprintColors = staticCompositionLocalOf { BlueprintDark }

/** 取当前主题的 Blueprint 色板：`Blueprint.colors.accentText`。 */
object Blueprint {
    val colors: BlueprintColors
        @Composable
        @ReadOnlyComposable
        get() = LocalBlueprintColors.current
}

/** 26px 网格底纹（图纸）。画在容器自己的绘制层里，叠在 background 之上、内容之下。 */
fun Modifier.blueprintGrid(colors: BlueprintColors): Modifier =
    drawBehind {
        val step = colors.gridStep.toPx()
        if (step <= 0f) return@drawBehind
        val stroke = 1.dp.toPx()
        var x = 0f
        while (x <= size.width) {
            drawLine(colors.grid, Offset(x, 0f), Offset(x, size.height), stroke)
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(colors.grid, Offset(0f, y), Offset(size.width, y), stroke)
            y += step
        }
    }

@Composable
fun OctopTheme(themeMode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val bp = if (dark) BlueprintDark else BlueprintLight
    CompositionLocalProvider(LocalBlueprintColors provides bp) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = FlatShapes,
            content = content,
        )
    }
}
