package com.octop.mobile.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.octop.mobile.core.ThinkMode
import com.octop.mobile.data.AgentSummary
import com.octop.mobile.data.Attachment
import com.octop.mobile.data.ChatMessage
import com.octop.mobile.data.ModelOption
import com.octop.mobile.net.ConnState
import com.octop.mobile.octopApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    agentId: String,
    threadId: String?,
    onBack: () -> Unit,
    onAuthLost: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.octopApp
    val chat = app.chat
    val state by chat.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    // 全屏看图：点任意图片气泡打开（ImageThumb → MessageAttachment → MessageItem 一路上抛）
    var viewer by remember { mutableStateOf<Attachment?>(null) }
    // 设置页改过就跟着变：每次重组读一次 prefs（SharedPreferences 内存缓存，不碰磁盘）
    val thinkMode = app.prefs.thinkMode

    // 系统文件选择器（OpenDocument 不需要读存储权限，返回 content:// 的临时授权）
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) chat.attach(uri)
    }

    LaunchedEffect(agentId, threadId) {
        val agent = app.agentById(agentId) ?: AgentSummary(
            id = agentId,
            name = agentId,
            description = "",
            color = null,
            state = "",
            unread = 0,
            lastActive = null,
            welcome = null,
            model = null,
        )
        chat.open(agent, threadId)
    }

    LaunchedEffect(state.fatal) {
        if (state.fatal) onAuthLost()
    }

    // 自动跟随到底部（用户翻上去看历史时不打扰）
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount == 0 || last >= info.totalItemsCount - 2
        }
    }
    val lastLen = state.messages.lastOrNull()?.let { it.text.length + it.thinking.length } ?: 0
    LaunchedEffect(state.messages.size, lastLen) {
        if (state.messages.isNotEmpty() && atBottom) {
            listState.scrollToItem(state.messages.lastIndex)
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            state.agentName.ifBlank { "会话" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "● " + connLabel(state.conn),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.0.sp,
                            color = connColor(state.conn),
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    ModelPicker(
                        models = state.models,
                        modelRef = state.modelRef,
                        onPick = { chat.setModel(it) },
                    )
                },
            )
        },
    ) { pad ->
        // consumeWindowInsets(pad) 后再 imePadding：底部导航栏高度不会被重复计算，
        // 键盘弹出时输入栏正好贴在键盘上方（targetSdk 35 强制 edge-to-edge，adjustResize 已失效）。
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .consumeWindowInsets(pad)
                .imePadding()
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (state.messages.isEmpty()) {
                    if (state.loadingHistory) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        WelcomeHint(
                            welcome = state.welcome,
                            agentName = state.agentName,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (state.hasMore) {
                            item(key = "__more__") {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    TextButton(
                                        onClick = { chat.loadMoreHistory() },
                                        enabled = !state.loadingHistory,
                                    ) { Text(if (state.loadingHistory) "加载中…" else "加载更早的消息") }
                                }
                            }
                        }
                        itemsIndexed(state.messages, key = { _, m -> m.id }) { _, m ->
                            MessageItem(m, thinkMode, state.agentId, state.agentName) { viewer = it }
                        }
                        if (state.turnActive) {
                            item(key = "__typing__") {
                                Text(
                                    "▍",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Blueprint.colors.accentText,
                                )
                            }
                        }
                    }
                }
            }

            state.error?.let { msg ->
                Surface(color = MaterialTheme.colorScheme.errorContainer) {
                    Text(
                        msg,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            PendingAttachmentStrip(
                agentId = state.agentId,
                attachments = state.attachments,
                uploading = state.uploading,
                onRemove = { chat.removeAttachment(it) },
            )

            ChatInputBar(
                value = draft,
                onValueChange = { draft = it },
                turnActive = state.turnActive,
                conn = state.conn,
                uploading = state.uploading,
                canSend = draft.isNotBlank() || state.attachments.isNotEmpty(),
                onPickAttachment = { picker.launch(arrayOf("*/*")) },
                onSend = {
                    val t = draft
                    draft = ""
                    chat.send(t)
                },
                onCancel = { chat.cancelTurn() },
            )
        }
    }

    // 全屏看图（点图片气泡打开；Dialog 自己处理返回键）
    viewer?.let { a -> ImageViewer(agentId = agentId, a = a, onClose = { viewer = null }) }
}

// ---------- 模型切换 ----------

/**
 * 顶栏右侧的模型选择器：显示当前模型（空 = 自动），点开是下拉列表。
 * 列表来自 `GET /api/providers/resolved`（服务端已按权限过滤），第一项固定是「自动」。
 */
@Composable
private fun ModelPicker(
    models: List<ModelOption>,
    modelRef: String?,
    onPick: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = models.firstOrNull { it.ref == modelRef }
    val label = when {
        modelRef == null -> "自动"
        current != null -> current.name.ifBlank { current.model }
        else -> modelRef.substringAfterLast('/')
    }
    Box {
        TextButton(
            onClick = { open = true },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
        ) {
            Text(
                label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 110.dp),
                style = MaterialTheme.typography.labelMedium,
            )
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = "切换模型",
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("自动（跟随专家默认）") },
                trailingIcon = { if (modelRef == null) CheckMark() },
                onClick = {
                    open = false
                    onPick(null)
                },
            )
            if (models.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("没有可切换的模型", style = MaterialTheme.typography.labelSmall) },
                    enabled = false,
                    onClick = {},
                )
            }
            models.forEach { m ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(m.name.ifBlank { m.model }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                m.providerLabel.ifBlank { m.providerName },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    trailingIcon = { if (m.ref == modelRef) CheckMark() },
                    onClick = {
                        open = false
                        onPick(m.ref)
                    },
                )
            }
        }
    }
}

@Composable
private fun CheckMark() {
    Icon(
        Icons.Default.Check,
        contentDescription = "已选",
        modifier = Modifier.size(18.dp),
        tint = Blueprint.colors.accentText,
    )
}

// ---------- 附件 ----------

/** 内存里的缩略图缓存（path → Bitmap）。按字节封顶（8 MB），不按张数——一张 12MP 照片解出来 48 MB，按「24 张」算能吃掉 1 GB。 */
private object ThumbCache {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bmp: Bitmap) {
        cache.put(key, bmp)
    }
}

/** 按最长边 512 下采样解码：相机原图整张解出来几十 MB，几张就 OOM 闪退。 */
internal fun decodeThumb(bytes: ByteArray, maxDim: Int = 512): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return@runCatching null
    var sample = 1
    while (w / sample > maxDim || h / sample > maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}.getOrNull()

/**
 * 图片附件缩略图：走 `/media/preview`（要带 token，所以用 api.fetchBytes 而不是图片库）。
 * 没解码出来就退化成文件名文本，不阻塞消息渲染。
 */
@Composable
private fun ImageThumb(
    agentId: String,
    a: Attachment,
    modifier: Modifier,
    fit: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val api = ctx.octopApp.api
    // 产出的图（截图 / 生成图）整块铺开显示，512 太糊 → 单独用 720 解码，缓存键带上尺寸
    val maxDim = if (fit) 720 else 512
    val cacheKey = a.path + "|" + maxDim
    var bmp by remember(a.path) { mutableStateOf(ThumbCache.get(cacheKey)) }
    LaunchedEffect(a.path) {
        if (bmp == null) {
            val bytes = api.fetchBytes(a.bytesPath(agentId))
            val decoded = bytes?.let { withContext(Dispatchers.IO) { decodeThumb(it, maxDim) } }
            if (decoded != null) {
                ThumbCache.put(cacheKey, decoded)
                bmp = decoded
            }
        }
    }
    val b = bmp
    if (b != null) {
        val image: ImageBitmap = b.asImageBitmap()
        Image(
            bitmap = image,
            contentDescription = a.filename,
            modifier = modifier
                .clip(RoundedCornerShape(0.dp))
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
            contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
        )
    } else {
        Text(
            "🖼 " + a.filename,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 输入框上方「待发送」的附件条：图片给缩略图，其它给文件名，每个都能叉掉。 */
@Composable
private fun PendingAttachmentStrip(
    agentId: String,
    attachments: List<Attachment>,
    uploading: Boolean,
    onRemove: (Attachment) -> Unit,
) {
    if (attachments.isEmpty() && !uploading) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        attachments.forEach { a ->
            Surface(
                shape = RoundedCornerShape(0.dp),
                tonalElevation = 2.dp,
            ) {
                Row(
                    Modifier.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (a.isImage) {
                        ImageThumb(agentId, a, Modifier.size(36.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        a.filename,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 130.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    IconButton(
                        onClick = { onRemove(a) },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "移除附件",
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        if (uploading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    "上传中…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 消息气泡里的附件：图片直接显示缩略图，其它显示「📎 文件名」胶囊。 */
@Composable
private fun MessageAttachment(
    agentId: String,
    a: Attachment,
    wide: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    if (a.isImage) {
        ImageThumb(
            agentId = agentId,
            a = a,
            onClick = onClick,
            // wide：会话里产出的图（截图 / 生成图）整块铺开，用 Fit 不裁边
            modifier = if (wide) {
                Modifier.fillMaxWidth().height(220.dp)
            } else {
                Modifier.widthIn(max = 200.dp).heightIn(max = 150.dp).height(150.dp)
            },
            fit = wide,
        )
    } else {
        Surface(
            shape = RoundedCornerShape(0.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Text(
                "📎 " + a.filename,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 200.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun WelcomeHint(welcome: String, agentName: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(agentName.ifBlank { "会话" }, style = MaterialTheme.typography.titleMedium)
        Text(
            welcome.ifBlank { "说点什么开始吧" },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MessageItem(
    m: ChatMessage,
    thinkMode: ThinkMode,
    agentId: String,
    agentName: String = "",
    onImageClick: (Attachment) -> Unit = {},
) {
    when (m.role) {
        "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.widthIn(max = 260.dp),
            ) {
                m.attachments.forEach { a -> MessageAttachment(agentId, a) { onImageClick(a) } }
                if (m.text.isNotBlank() || m.pending) {
                    Surface(
                        color = Blueprint.colors.bubbleBg,
                        shape = RoundedCornerShape(0.dp),
                        border = BorderStroke(1.dp, Blueprint.colors.bubbleLine),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                m.text,
                                color = Blueprint.colors.bubbleText,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (m.pending) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "发送中",
                                    color = Blueprint.colors.bubbleText,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        "error" -> Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                m.text,
                modifier = Modifier.padding(10.dp),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.labelMedium,
            )
        }

        // 会话里产出的图片/文件（send_file_to_user / 截图 / 生成图）：独立成一块，不套气泡
        "attachment" -> Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            m.attachments.forEach { a -> MessageAttachment(agentId, a, wide = true) { onImageClick(a) } }
        }

        else -> {
            // 没东西可显示（思考过程设为「不显示」且这条只有思考）→ 别占出一行空白
            if (thinkMode == ThinkMode.HIDDEN && m.text.isBlank() && !m.streaming && m.attachments.isEmpty()) return
            val bp = Blueprint.colors
            Column(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawLine(bp.lineStrong, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                    }
                    .padding(start = 11.dp),
            ) {
            Text(
                agentName.ifBlank { "专家" },
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.2.sp,
                color = bp.accentText,
            )
            // 历史里内联在 assistant 消息上的图片（老数据 / 模型直接吐图）
            m.attachments.forEach { a -> MessageAttachment(agentId, a, wide = true) { onImageClick(a) } }
            if (thinkMode != ThinkMode.HIDDEN && m.thinking.isNotBlank()) {
                var expanded by remember(m.id, thinkMode) {
                    mutableStateOf(thinkMode == ThinkMode.EXPANDED)
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(
                        when {
                            expanded -> "收起思考过程"
                            m.streaming -> "思考中…（${m.thinking.length} 字）"
                            else -> "已思考 ${m.thinking.length} 字"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (expanded) {
                    // 草稿提醒：思考过程含被推翻的判断，别当成结论
                    Text(
                        "草稿 · 仅供参考",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                    SelectionContainer {
                        Text(
                            m.thinking,
                            modifier = Modifier
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val body = if (m.streaming) m.text + " ▍" else m.text
            if (body.isNotBlank()) {
                SelectionContainer {
                    MarkdownText(body)
                }
            } else if (m.streaming) {
                Text("▍", color = Blueprint.colors.accentText)
            }
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    turnActive: Boolean,
    conn: ConnState,
    uploading: Boolean,
    canSend: Boolean,
    onPickAttachment: () -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(color = Blueprint.colors.panel, tonalElevation = 0.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            // 三个控件垂直居中：原先 Bottom 对齐，输入框 56dp、按钮 44/46dp → 视觉不在一条水平线上
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val attachEnabled = !uploading && !turnActive
            Box(
                Modifier
                    .size(44.dp)
                    .clickable(enabled = attachEnabled, onClick = onPickAttachment),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.AttachFile,
                    contentDescription = "添加附件",
                    tint = if (attachEnabled) Blueprint.colors.text2 else Blueprint.colors.text3,
                )
            }
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(if (conn == ConnState.CONNECTED) "发消息…" else "连接中…")
                },
                maxLines = 6,
                shape = RoundedCornerShape(0.dp),
            )
            Spacer(Modifier.width(6.dp))
            if (turnActive) {
                Box(
                    Modifier.size(44.dp).background(Blueprint.colors.accentLine).clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "停止", tint = Blueprint.colors.accentInk)
                }
            } else {
                val enabled = canSend && !uploading
                Box(
                    Modifier
                        .size(44.dp)
                        .background(if (enabled) Blueprint.colors.accent else Blueprint.colors.line)
                        .clickable(enabled = enabled, onClick = onSend),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "发送",
                        tint = if (enabled) Blueprint.colors.accentInk else Blueprint.colors.text3,
                    )
                }
            }
        }
    }
}

private fun connLabel(c: ConnState): String = when (c) {
    ConnState.IDLE -> "未连接"
    ConnState.CONNECTING -> "连接中…"
    ConnState.CONNECTED -> "已连接"
    ConnState.RECONNECTING -> "重连中…"
    ConnState.FAILED -> "连接失败"
}

@Composable
private fun connColor(c: ConnState): Color = when (c) {
    ConnState.CONNECTED -> Blueprint.colors.ok
    ConnState.RECONNECTING -> Blueprint.colors.warn
    ConnState.FAILED -> Blueprint.colors.err
    else -> Blueprint.colors.text3
}
