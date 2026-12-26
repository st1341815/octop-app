package com.octop.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octop.mobile.core.NetMode
import com.octop.mobile.core.Prefs
import com.octop.mobile.data.AgentSummary
import com.octop.mobile.data.ApiException
import com.octop.mobile.data.CloudSection
import com.octop.mobile.octopApp
import com.octop.mobile.svc.KeepAliveService
import kotlinx.coroutines.launch

/** 三个页签：专家 / 团队 / 云端（对齐网页端对话页的 scope 分组）。 */
private val AGENT_TABS = listOf("专家", "团队", "云端")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentListScreen(
    onOpenAgent: (AgentSummary) -> Unit,
    onAuthLost: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.octopApp
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    // scope=mine 一个接口就把专家和团队都带回来了（团队也是 agent 行，kind=team），按 kind 分组即可
    var all by remember { mutableStateOf(app.agents) }
    var cloudSections by remember { mutableStateOf<List<CloudSection>>(emptyList()) }
    var loading by remember { mutableStateOf(all.isEmpty()) }
    var cloudLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var cloudError by remember { mutableStateOf<String?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    fun load() {
        loading = true
        error = null
        scope.launch {
            try {
                val list = app.api.agents()
                app.agents = list
                all = list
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

    /** 云端页：先拉云端协同连接，再逐条拉对端的专家/团队（单条失败只影响该段）。 */
    fun loadCloud() {
        cloudLoading = true
        cloudError = null
        scope.launch {
            try {
                val sections = app.api.cloudSections()
                cloudSections = sections
                app.cloudAgents = sections.flatMap { it.agents }
                cloudLoading = false
            } catch (e: ApiException) {
                cloudLoading = false
                when (e.httpCode) {
                    401 -> onAuthLost()
                    403 -> cloudError = "当前账号没有「云端协同」权限，请到网页端为用户打开该权限"
                    else -> cloudError = e.message
                }
            } catch (e: Exception) {
                cloudLoading = false
                cloudError = e.message ?: "加载失败"
            }
        }
    }

    fun refresh() {
        if (tab == 2) loadCloud() else load()
    }

    LaunchedEffect(Unit) { load() }
    // 首次切到云端页时才去拉（没配云端协同的话不白跑一次请求）
    LaunchedEffect(tab) {
        if (tab == 2 && cloudSections.isEmpty() && !cloudLoading) loadCloud()
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "OCTOP / AGENTS",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.2.sp,
                            color = Blueprint.colors.text3,
                        )
                        Text(
                            "专家",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
                actions = {
                    ThemeModeButton()
                    IconButton(onClick = { refresh() }) {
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
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AGENT_TABS.forEachIndexed { i, label ->
                    val on = tab == i
                    Box(
                        Modifier
                            .border(1.dp, if (on) Blueprint.colors.accent else Blueprint.colors.line)
                            .background(if (on) Blueprint.colors.accent else Color.Transparent)
                            .clickable { tab = i }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = if (on) Blueprint.colors.accentInk else Blueprint.colors.text2,
                        )
                    }
                }
            }
            when (tab) {
                0 -> AgentListPane(
                    agents = all.filter { !it.isTeam },
                    loading = loading,
                    error = error,
                    emptyText = "还没有专家",
                    onRetry = { load() },
                    onOpen = onOpenAgent,
                )
                1 -> AgentListPane(
                    agents = all.filter { it.isTeam },
                    loading = loading,
                    error = error,
                    emptyText = "还没有团队",
                    emptyHint = "把几个专家组成团队，一起处理同一件事。",
                    onRetry = { load() },
                    onOpen = onOpenAgent,
                )
                else -> CloudPane(
                    sections = cloudSections,
                    loading = cloudLoading,
                    error = cloudError,
                    onRetry = { loadCloud() },
                    onOpen = onOpenAgent,
                )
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

/** 专家 / 团队 共用的列表页：本地数据（`/api/agents?scope=mine`）。 */
@Composable
private fun AgentListPane(
    agents: List<AgentSummary>,
    loading: Boolean,
    error: String?,
    emptyText: String,
    emptyHint: String? = null,
    onRetry: () -> Unit,
    onOpen: (AgentSummary) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        error?.let { msg ->
            ErrorRow(msg, onRetry)
        }
        when {
            loading && agents.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            agents.isEmpty() -> EmptyBox(emptyText, emptyHint)
            else -> LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(agents, key = { it.id }) { a ->
                    AgentCard(a) { onOpen(a) }
                }
            }
        }
    }
}

/** 云端页：按「云端协同连接」分段，段下是对端的专家/团队。 */
@Composable
private fun CloudPane(
    sections: List<CloudSection>,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onOpen: (AgentSummary) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        error?.let { msg ->
            ErrorRow(msg, onRetry)
        }
        when {
            loading && sections.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            sections.isEmpty() && error == null -> EmptyBox(
                "还没有云端协同",
                "连上一台云端 Octop，这里会列出那边的专家和团队。",
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                sections.forEach { sec ->
                    item(key = "hdr-" + sec.connectionId) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                sec.connectionName,
                                style = MaterialTheme.typography.labelLarge,
                                color = Blueprint.colors.accentText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (sec.connected) "已连接" else "未连接",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sec.connected) Blueprint.colors.ok
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (sec.agents.isEmpty()) {
                        item(key = "hint-" + sec.connectionId) {
                            Text(
                                sec.hint ?: "对端还没有可用的专家",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(sec.agents, key = { it.id }) { a ->
                            AgentCard(a) { onOpen(a) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorRow(msg: String, onRetry: () -> Unit) {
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
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

@Composable
private fun EmptyBox(text: String, hint: String? = null) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!hint.isNullOrBlank()) {
                Spacer(Modifier.size(6.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun stateLabel(state: String): String = when (state) {
    "running" -> "运行中"
    "stopped" -> "已停止"
    "starting" -> "启动中"
    "stopping" -> "停止中"
    "failed" -> "启动失败"
    "error" -> "异常"
    "created" -> "未启动"
    "unknown" -> ""
    else -> state
}

@Composable
private fun AgentCard(a: AgentSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .border(1.dp, Blueprint.colors.line)
            .background(Blueprint.colors.card)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
            Box(
                Modifier.size(34.dp).background(parseAgentColor(a.color)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    a.name.trim().take(1),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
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
                        Badge(containerColor = Blueprint.colors.accent, contentColor = Blueprint.colors.accentInk) { Text(a.unread.toString()) }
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
                if (a.isTeam && a.members.isNotEmpty()) {
                    Text(
                        "成员：" + a.members.joinToString("、"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val sub = buildString {
                    if (a.isCloud) {
                        append("云端")
                        a.cloudName?.let { append(" · ").append(it) }
                    }
                    val st = stateLabel(a.state)
                    if (st.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(st)
                    }
                    a.lastActive?.let { la ->
                        if (isNotEmpty()) append(" · ")
                        append(formatRelative(la))
                    }
                }
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = Blueprint.colors.text2,
                    )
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
    var theme by remember { mutableStateOf(prefs.themeMode) }
    val setTheme = LocalSetThemeMode.current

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
                Text("外观", style = MaterialTheme.typography.labelLarge)
                ThemeModeSelector(theme) { theme = it }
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
                setTheme(theme)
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
