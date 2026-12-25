package com.octop.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.octop.mobile.core.CrashLog
import com.octop.mobile.octopApp
import com.octop.mobile.svc.KeepAliveService

@Composable
fun AppNav() {
    val ctx = LocalContext.current
    val app = ctx.octopApp
    val nav = rememberNavController()
    val start = remember { if (app.prefs.isLoggedIn) "agents" else "login" }

    CrashReportGate()

    // 网格底纹画在 NavHost 自己身上（在内容之下）；各屏 Scaffold 用透明底把网格露出来。
    val bp = Blueprint.colors
    NavHost(
        navController = nav,
        startDestination = start,
        modifier = Modifier.fillMaxSize().background(bp.background).blueprintGrid(bp),
    ) {
        composable("login") {
            LoginScreen(
                onLoggedIn = {
                    KeepAliveService.start(ctx)
                    nav.navigate("agents") {
                        popUpTo("login") { inclusive = true }
                    }
                },
            )
        }
        composable("agents") {
            AgentListScreen(
                // 云端专家的 id 是 `bridge:{cid}:{aid}`（带冒号），路由参数统一 encode/decode，
                // 免得冒号被当成 scheme 分隔符吃掉
                onOpenAgent = { a -> nav.navigate("threads/" + Uri.encode(a.id)) },
                onAuthLost = {
                    KeepAliveService.stop(ctx)
                    nav.navigate("login") {
                        popUpTo(nav.graph.id) { inclusive = true }
                    }
                },
            )
        }
        composable("threads/{agentId}") { entry ->
            val aid = Uri.decode(entry.arguments?.getString("agentId") ?: "")
            ThreadListScreen(
                agentId = aid,
                onBack = { nav.popBackStack() },
                onOpenThread = { tid ->
                    nav.navigate("chat/" + Uri.encode(aid) + "/" + Uri.encode(tid))
                },
            )
        }
        composable("chat/{agentId}/{threadId}") { entry ->
            val aid = Uri.decode(entry.arguments?.getString("agentId") ?: "")
            val raw = Uri.decode(entry.arguments?.getString("threadId") ?: "new")
            ChatScreen(
                agentId = aid,
                threadId = raw.takeIf { it != "new" },
                onBack = { nav.popBackStack() },
                onAuthLost = {
                    KeepAliveService.stop(ctx)
                    nav.navigate("login") {
                        popUpTo(nav.graph.id) { inclusive = true }
                    }
                },
            )
        }
    }
}

/**
 * 上次进程崩溃过的话，启动时把堆栈摆出来，一键复制发给开发者。
 * 取一次就删（takeLatest），不会每次启动都弹。
 */
@Composable
private fun CrashReportGate() {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { text = CrashLog.takeLatest(ctx) }
    val t = text ?: return
    val clip = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = { text = null },
        title = { Text("上次闪退了") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("把下面这段发给开发者（点「复制」）：", style = MaterialTheme.typography.labelMedium)
                Text(
                    t,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clip.setText(AnnotatedString(t))
                text = null
            }) { Text("复制并关闭") }
        },
        dismissButton = { TextButton(onClick = { text = null }) { Text("关闭") } },
    )
}
