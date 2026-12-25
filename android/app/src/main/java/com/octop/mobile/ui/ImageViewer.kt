package com.octop.mobile.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.octop.mobile.data.Attachment
import com.octop.mobile.octopApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 会话里的图片全屏查看：双指缩放 / 拖动 / 双击放大，右上角「保存」落相册。
 *
 * 图片字节要走带 token 的 `/media/preview`（`api.fetchBytes(a.bytesPath(agentId))`），
 * 所以不能交给系统图片库，只能自己取字节再解码；放大用 2048 下采样，比列表缩略图（720）清楚。
 */
@Composable
fun ImageViewer(agentId: String, a: Attachment, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val api = ctx.octopApp.api
    val scope = rememberCoroutineScope()

    var bytes by remember(a.path) { mutableStateOf<ByteArray?>(null) }
    var bmp by remember(a.path) { mutableStateOf<Bitmap?>(null) }
    var err by remember(a.path) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var scale by remember(a.path) { mutableStateOf(1f) }
    var offset by remember(a.path) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(a.path) {
        val raw = api.fetchBytes(a.bytesPath(agentId))
        if (raw == null) {
            err = "图片加载失败"
            return@LaunchedEffect
        }
        bytes = raw
        val decoded = withContext(Dispatchers.IO) { decodeThumb(raw, 2048) }
        if (decoded == null) err = "图片解码失败" else bmp = decoded
    }

    fun save() {
        val raw = bytes ?: return
        if (saving) return
        saving = true
        scope.launch {
            val msg = try {
                saveImageToGallery(ctx, raw, a.filename, a.mediaType)
            } catch (e: Exception) {
                "保存失败：${e.message ?: "未知错误"}"
            }
            saving = false
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(a.path) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, 6f)
                            scale = next
                            offset = if (next <= 1f) {
                                Offset.Zero
                            } else {
                                Offset(offset.x + pan.x, offset.y + pan.y)
                            }
                        }
                    }
                    .pointerInput(a.path) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                val b = bmp
                when {
                    b != null -> Image(
                        bitmap = b.asImageBitmap(),
                        contentDescription = a.filename,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                    )
                    err != null -> Text(err!!, color = Color.White)
                    else -> CircularProgressIndicator(color = Color.White)
                }
            }

            Row(
                Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
                }
                Text(
                    a.filename,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { save() }, enabled = bytes != null && !saving) {
                    Text(if (saving) "保存中…" else "保存", color = Color.White)
                }
            }
        }
    }
}

/**
 * 图片写进相册。
 * - Android 10+：MediaStore + RELATIVE_PATH（`Pictures/Octop`），不用申请任何权限。
 * - Android 8/9：写应用自己的外部目录（也不需要 WRITE_EXTERNAL_STORAGE），提示里给出完整路径。
 */
private suspend fun saveImageToGallery(
    ctx: Context,
    bytes: ByteArray,
    filename: String,
    mime: String,
): String = withContext(Dispatchers.IO) {
    val type = mime.ifBlank { "image/png" }
    val name = if (filename.contains('.')) filename else "$filename.${extFor(type)}"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, type)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Octop")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("相册不可写")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("相册不可写")
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        "已保存到相册：Pictures/Octop/$name"
    } else {
        val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Octop")
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, name)
        f.writeBytes(bytes)
        "已保存到 ${f.absolutePath}"
    }
}

private fun extFor(mime: String): String = when {
    mime.contains("png") -> "png"
    mime.contains("webp") -> "webp"
    mime.contains("gif") -> "gif"
    else -> "jpg"
}
