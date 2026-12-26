package com.octop.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 轻量 markdown：只认代码围栏 + 行内 `code` + **粗体**。够聊天用，不引入第三方渲染库。 */
sealed interface MdBlock {
    data class Prose(val text: String) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
}

fun parseMdBlocks(src: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val buf = StringBuilder()
    val code = StringBuilder()
    var inCode = false
    var lang = ""
    for (line in src.split("\n")) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                if (buf.isNotEmpty()) {
                    out += MdBlock.Prose(buf.toString().trimEnd('\n'))
                    buf.setLength(0)
                }
                inCode = true
                lang = trimmed.removePrefix("```").trim()
                code.setLength(0)
            } else {
                inCode = false
                out += MdBlock.Code(lang, code.toString().trimEnd('\n'))
            }
            continue
        }
        if (inCode) code.append(line).append('\n') else buf.append(line).append('\n')
    }
    // 流式中未闭合的代码块也照显示
    if (inCode) out += MdBlock.Code(lang, code.toString().trimEnd('\n'))
    if (buf.isNotEmpty()) out += MdBlock.Prose(buf.toString().trimEnd('\n'))
    return out
}

fun inlineMd(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > 0) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > 0) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { parseMdBlocks(text) }
    val replyColor = Blueprint.colors.replyText
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Prose -> Text(
                    inlineMd(b.text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = replyColor,
                )
                is MdBlock.Code -> CodeBlock(b.lang, b.code)
            }
        }
    }
}

@Composable
fun CodeBlock(lang: String, code: String) {
    val clip = LocalClipboardManager.current
    val bp = Blueprint.colors
    Surface(color = bp.codeBg, shape = RoundedCornerShape(0.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    lang.ifBlank { "code" },
                    style = MaterialTheme.typography.labelSmall,
                    color = bp.text2,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { clip.setText(AnnotatedString(code)) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text("复制", style = MaterialTheme.typography.labelSmall, color = bp.text2)
                }
            }
            Text(
                code,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = bp.codeText,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 8.dp),
            )
        }
    }
}
