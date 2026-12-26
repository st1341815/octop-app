package com.octop.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octop.mobile.data.ApiException
import com.octop.mobile.data.ThreadSummary
import com.octop.mobile.octopApp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadListScreen(
    agentId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.octopApp
    val scope = rememberCoroutineScope()
    val agent = remember { app.agentById(agentId) }

    var threads by remember { mutableStateOf<List<ThreadSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<ThreadSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<ThreadSummary?>(null) }

    fun load() {
        loading = true
        error = null
        scope.launch {
            try {
                threads = app.api.threads(agentId)
                loading = false
            } catch (e: ApiException) {
                loading = false
                error = e.message
            } catch (e: Exception) {
                loading = false
                error = e.message ?: "加载失败"
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            agent?.name ?: "会话",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "THREADS · " + threads.size.toString().padStart(2, '0'),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.2.sp,
                            color = Blueprint.colors.text3,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { load() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = { onOpenThread("new") }) {
                        Icon(Icons.Default.Add, contentDescription = "新会话")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            error?.let { msg ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { load() }) { Text("重试") }
                }
            }
            when {
                loading && threads.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                threads.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("还没有会话", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { onOpenThread("new") }) { Text("开始新会话") }
                    }
                }
                else -> LazyColumn(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(threads, key = { it.id }) { t ->
                        Column(Modifier.fillMaxWidth().clickable { onOpenThread(t.id) }) {
                            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        t.title.ifBlank { "新会话" },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            formatRelative(t.lastActive),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = Blueprint.colors.text2,
                                        )
                                        if (t.turnActive) {
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "生成中…",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Blueprint.colors.accentText,
                                            )
                                        }
                                    }
                                }
                                if (t.unread > 0) {
                                    Badge(containerColor = Blueprint.colors.accent, contentColor = Blueprint.colors.accentInk) { Text(t.unread.toString()) }
                                }
                                Box {
                                    IconButton(onClick = { menuFor = t.id }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "更多")
                                    }
                                    DropdownMenu(
                                        expanded = menuFor == t.id,
                                        onDismissRequest = { menuFor = null },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("重命名") },
                                            onClick = {
                                                menuFor = null
                                                renameTarget = t
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除") },
                                            onClick = {
                                                menuFor = null
                                                deleteTarget = t
                                            },
                                        )
                                    }
                                }
                            }
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Blueprint.colors.line))
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { t ->
        var title by remember(t.id) { mutableStateOf(t.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名会话") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newTitle = title.trim()
                    renameTarget = null
                    if (newTitle.isNotEmpty()) {
                        scope.launch {
                            runCatching { app.api.renameThread(agentId, t.id, newTitle) }
                            load()
                        }
                    }
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消") }
            },
        )
    }

    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除会话") },
            text = { Text("删除「${t.title.ifBlank { "新会话" }}」？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        runCatching { app.api.deleteThread(agentId, t.id) }
                        load()
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}
