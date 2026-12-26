package com.octop.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octop.mobile.core.Prefs
import com.octop.mobile.data.ApiException
import com.octop.mobile.octopApp
import com.octop.mobile.svc.KeepAliveService
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.octopApp
    val scope = rememberCoroutineScope()
    val prefs = app.prefs

    var mode by remember { mutableStateOf(prefs.netMode) }
    var lan by remember { mutableStateOf(prefs.lanUrl) }
    var wan by remember { mutableStateOf(prefs.wanUrl) }
    var username by remember { mutableStateOf(prefs.username) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var probeMsg by remember { mutableStateOf<String?>(null) }

    fun probe() {
        if (testing) return
        testing = true
        probeMsg = null
        scope.launch {
            // 输入框里的是原始文本（可能没写协议），probe 前先归一化，跟保存后实际用的地址一致
            val okLan = app.api.probe(Prefs.normalize(lan))
            val okWan = wan.isNotBlank() && app.api.probe(Prefs.normalize(wan))
            probeMsg = buildString {
                append("内网 ")
                append(if (okLan) "通" else "不通")
                if (wan.isNotBlank()) {
                    append(" · 外网 ")
                    append(if (okWan) "通" else "不通")
                }
            }
            testing = false
        }
    }

    fun login() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                prefs.netMode = mode
                prefs.lanUrl = lan
                prefs.wanUrl = wan
                app.api.invalidateBase()
                app.api.login(username.trim(), password)
                KeepAliveService.start(ctx)
                onLoggedIn()
            } catch (e: ApiException) {
                error = e.message ?: "登录失败"
            } catch (e: java.net.SocketTimeoutException) {
                // OkHttp 原文：failed to connect to xxx/1.2.3.4 (port 8843) after 8000ms
                error = "连接超时：${e.message ?: "服务器没响应"}。检查地址和端口对不对。"
            } catch (e: java.io.IOException) {
                error = "连不上服务器：${e.message ?: e.javaClass.simpleName}。检查网络模式、地址和端口。"
            } catch (e: Exception) {
                error = e.message ?: "登录失败：${e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            "OCTOP / LOGIN",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.2.sp,
            color = Blueprint.colors.accentText,
        )
        Text("Octop", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "专家会话客户端",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))

        Text("网络", style = MaterialTheme.typography.labelLarge)
        NetModeSelector(mode) { mode = it }
        OutlinedTextField(
            value = lan,
            onValueChange = { lan = it },
            label = { Text("内网地址") },
            placeholder = { Text(SAMPLE_LAN, style = MaterialTheme.typography.bodyMedium) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = wan,
            onValueChange = { wan = it },
            label = { Text("外网地址（可留空）") },
            placeholder = { Text(SAMPLE_WAN, style = MaterialTheme.typography.bodyMedium) },
            supportingText = {
                Text(
                    "要带 https:// 和端口；端口必须是对外开放的那个（如 8443）",
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { probe() }, enabled = !testing) {
                Text(if (testing) "检测中…" else "测试连接")
            }
            probeMsg?.let {
                Text(it, style = MaterialTheme.typography.labelSmall)
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("用户名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Button(
            onClick = { login() },
            enabled = !busy && username.isNotBlank() && password.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text("登录")
        }
        Text(
            "登录凭据会加密存在本机，活跃使用会自动续期。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
        ThemeModeButton(Modifier.align(Alignment.TopEnd).systemBarsPadding())
    }
}
