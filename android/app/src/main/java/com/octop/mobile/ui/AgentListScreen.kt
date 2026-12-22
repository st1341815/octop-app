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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.octop.mobile.core.NetMode
import com.octop.mobile.core.Prefs
import com.octop.mobile.data.AgentSummary
import com.octop.mobile.data.ApiException
import com.octop.mobile.octopApp
import com.octop.mobile.svc.KeepAliveService
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentListScreen(
    onOpenAgent: (AgentSummary) -> Unit,
    onAuthLost: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.octopApp
    val scope = rememberCoroutineScope()
    var agents by remember { mutableStateOf(app.agents) }
    var loading by remember { mutableStateOf(agents.isEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        error = null
        scope.launch {
            try {
                val list = app.api.agents()
                app.agents = list
                agents = list
                loading = false
            } catch (e: ApiException) {
                loading = false
                if (e.httpCode == 401) onAuthLost() else error = e.message
            } catch (e: Exception) {
                loading = false
                error = e.message ?: "加载失败"
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("专家") },
                actions = {
                    IconButton(onClick = { load() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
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
                loading && agents.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                agents.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("还没有专家", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(agents, key = { it.id }) { a ->
                        AgentCard(a) { onOpenAgent(a) }
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            prefs = app.prefs,
            onDismiss = { showSettings = false },
            onLogout = {
                showSettings = false
                app.chat.close()
                app.prefs.logout()
                KeepAliveService.stop(ctx)
                onAuthLost()
            },
        )
    }
}

@Composable
private fun AgentCard(a: AgentSummary, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(parseAgentColor(a.color)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    a.name.trim().take(1),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        a.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (a.unread > 0) {
                        Spacer(Modifier.width(6.dp))
                        Badge { Text(a.unread.toString()) }
                    }
                }
                if (a.description.isNotBlank()) {
                    Text(
                        a.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val sub = buildString {
                    when (a.state) {
                        "running" -> append("运行中")
                        "stopped" -> append("已停止")
                        "starting" -> append("启动中")
                        "stopping" -> append("停止中")
                        "failed" -> append("启动失败")
                        "error" -> append("异常")
                        "created" -> append("未启动")
                        "unknown" -> {}
                        else -> if (a.state.isNotBlank()) append(a.state)
                    }
                    a.lastActive?.let { la ->
                        if (isNotEmpty()) append(" · ")
                        append(formatRelative(la))
                    }
                }
                if (sub.isNotBlank()) {
                    Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun SettingsDialog(
    prefs: Prefs,
    onDismiss: () -> Unit,
    onLogout: () -> Unit,
) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(prefs.netMode) }
    var lan by remember { mutableStateOf(prefs.lanUrl) }
    var wan by remember { mutableStateOf(prefs.wanUrl) }
    var keep by remember { mutableStateOf(prefs.keepAlive) }
    var think by remember { mutableStateOf(prefs.thinkMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置") },
        text = {
            Column(
                modifier = Modifier.imePadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("网络", style = MaterialTheme.typography.labelLarge)
                NetModeSelector(mode) { mode = it }
                OutlinedTextField(
                    value = lan,
                    onValueChange = { lan = it },
                    label = { Text("内网地址") },
                    placeholder = { Text(SAMPLE_LAN, style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = wan,
                    onValueChange = { wan = it },
                    label = { Text("外网地址（可留空）") },
                    placeholder = { Text(SAMPLE_WAN, style = MaterialTheme.typography.bodySmall) },
                    supportingText = { Text("要带 https:// 和端口", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("后台保持连接", modifier = Modifier.weight(1f))
                    Switch(checked = keep, onCheckedChange = { keep = it })
                }
                Text("思考过程", style = MaterialTheme.typography.labelLarge)
                ThinkModeSelector(think) { think = it }
                Text(
                    "思考过程是模型草稿，可能包含被推翻的判断，仅供参考。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onLogout) {
                    Text("退出登录", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.netMode = mode
                prefs.lanUrl = lan
                prefs.wanUrl = wan
                prefs.keepAlive = keep
                prefs.thinkMode = think
                val app = ctx.octopApp
                app.api.invalidateBase()
                if (keep) KeepAliveService.start(ctx) else KeepAliveService.stop(ctx)
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
