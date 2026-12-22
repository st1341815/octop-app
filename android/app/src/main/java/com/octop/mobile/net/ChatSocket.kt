package com.octop.mobile.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.octop.mobile.core.Prefs
import com.octop.mobile.data.Api
import com.octop.mobile.data.Attachment
import com.octop.mobile.data.JSON
import com.octop.mobile.data.attachmentPreviewPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class ConnState { IDLE, CONNECTING, CONNECTED, RECONNECTING, FAILED }

/**
 * Octop 聊天 WebSocket 客户端。
 *
 * 稳定性的四件事都在这一层：
 *  1. 心跳：OkHttp pingInterval 20s（协议层 ping，pong 超时自动 onFailure）
 *  2. 退避重连：1s → 2s → 4s → 8s → 16s → 30s（封顶）
 *  3. 网络恢复立刻重连（ConnectivityManager 回调）
 *  4. 每次连上自动补发 subscribe，收到转圈帧由上层重建状态
 */
class ChatSocket(
    app: Context,
    private val scope: CoroutineScope,
    private val api: Api,
    private val prefs: Prefs,
    private val agentId: String,
    private val onState: (ConnState) -> Unit,
    private val onFrame: (JsonObject) -> Unit,
) {

    @Volatile
    private var ws: WebSocket? = null

    @Volatile
    private var closed = false

    @Volatile
    private var wantThread: String? = null

    @Volatile
    private var attempt = 0

    @Volatile
    private var connectInFlight = false

    private var generation = 0
    private var reconnectJob: Job? = null

    @Volatile
    var state: ConnState = ConnState.IDLE
        private set

    private val connManager =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!closed && ws == null) {
                // 切网（WiFi ↔ 蜂窝）后 60 秒缓存里的旧地址多半已经不可达：立刻作废重探，别先拿旧地址打一轮
                api.invalidateBase()
                reconnectJob?.cancel()
                reconnectJob = null
                attempt = 0
                connect()
            }
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            attempt = 0
            setState(ConnState.CONNECTED)
            wantThread?.let { tid ->
                val frame = buildJsonObject {
                    put("type", "subscribe")
                    put("thread_id", tid)
                }
                webSocket.send(frame.toString())
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (closed) return // 已关闭的旧连接残留帧，直接丢
            val obj = runCatching { JSON.parseToJsonElement(text) as? JsonObject }.getOrNull()
            if (obj != null) onFrame(obj)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            sLock { if (ws === webSocket) ws = null }
            if (closed) return
            val code = response?.code ?: 0
            if (code == 401 || code == 403) {
                // 握手被拒 = token 失效，别再无限重连
                closed = true
                setState(ConnState.FAILED)
                onFrame(buildJsonObject {
                    put("type", "fatal")
                    put("message", "登录已失效，请重新登录")
                })
                return
            }
            scheduleReconnect()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            sLock { if (ws === webSocket) ws = null }
            if (closed) return
            scheduleReconnect()
        }
    }

    init {
        try {
            connManager.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                netCallback,
            )
        } catch (t: Throwable) {
            // 拿不到网络回调也能靠退避重连
        }
    }

    private inline fun sLock(block: () -> Unit) {
        synchronized(this) { block() }
    }

    private fun setState(s: ConnState) {
        if (state == s) return
        state = s
        onState(s)
    }

    fun setThread(threadId: String?) {
        wantThread = threadId
    }

    fun connect() {
        if (closed || ws != null || connectInFlight) return
        connectInFlight = true
        val gen = ++generation
        setState(if (attempt == 0) ConnState.CONNECTING else ConnState.RECONNECTING)
        scope.launch {
            try {
                val base = api.baseUrl()
                val url = wsUrl(base, agentId, prefs.token)
                if (closed || gen != generation) return@launch
                val req = Request.Builder().url(url).build()
                synchronized(this@ChatSocket) {
                    ws = api.client.newWebSocket(req, listener)
                }
            } catch (t: Throwable) {
                scheduleReconnect()
            } finally {
                connectInFlight = false
            }
        }
    }

    private fun scheduleReconnect() {
        if (closed) return
        if (reconnectJob?.isActive == true) return
        attempt += 1
        setState(ConnState.RECONNECTING)
        api.invalidateBase() // 下次重连重新探内/外网
        val waitMs = minOf(30_000L, 1000L * (1L shl minOf(attempt, 5)))
        reconnectJob = scope.launch {
            delay(waitMs)
            if (!closed) connect()
        }
    }

    /** 订阅一个线程（重连后由 onOpen 自动补发） */
    fun subscribe(threadId: String) {
        wantThread = threadId
        val frame = buildJsonObject {
            put("type", "subscribe")
            put("thread_id", threadId)
        }
        ws?.send(frame.toString())
    }

    /**
     * 发一条用户消息。messageId 会被服务端回显在 user 帧的 message_id 上，用来确认本地气泡。
     *
     * 正文/附件按服务端的 content blocks 约定发送（与网页端一致）：
     *  - 文本：`{type:"text", text}`
     *  - 图片：`{type:"image", source:{type:"url", media_type}, workspace_path, filename}` → 走视觉
     *  - 其它文件：`{type:"file", filename, media_type, workspace_path}`
     * 服务端只认 `workspace_path`（上传接口返回的 inbound/… 路径）。
     * [modelRef] 非空时随这一轮带 `model` 覆盖（thread 上的粘性设置在 PATCH 里写）。
     */
    fun sendUserTurn(
        threadId: String,
        text: String,
        messageId: String,
        attachments: List<Attachment> = emptyList(),
        modelRef: String? = null,
    ): Boolean {
        val blocks = buildJsonArray {
            if (text.isNotBlank()) {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", text)
                })
            }
            for (a in attachments) {
                if (a.isImage) {
                    val preview = attachmentPreviewPath(agentId, a)
                    add(buildJsonObject {
                        put("type", "image")
                        put("source", buildJsonObject {
                            put("type", "url")
                            put("url", preview)
                            put("media_type", a.mediaType)
                        })
                        put("preview_url", preview)
                        put("workspace_path", a.path)
                        put("filename", a.filename)
                    })
                } else {
                    add(buildJsonObject {
                        put("type", "file")
                        put("filename", a.filename)
                        put("media_type", a.mediaType)
                        put("workspace_path", a.path)
                    })
                }
            }
            // 兜底：text 为空又没附件时也发一个空 text 块，别让服务端收到空 content
            if (!text.isNotBlank() && attachments.isEmpty()) {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", text)
                })
            }
        }
        val frame = buildJsonObject {
            put("type", "user_turn")
            put("thread_id", threadId)
            put("text", text)
            put("client_pending_id", messageId)
            if (!modelRef.isNullOrBlank()) put("model", modelRef)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", blocks)
                    put("id", messageId)
                })
            })
        }
        return ws?.send(frame.toString()) ?: false
    }

    fun sendCancel(threadId: String): Boolean {
        val frame = buildJsonObject {
            put("type", "cancel")
            put("thread_id", threadId)
        }
        return ws?.send(frame.toString()) ?: false
    }

    fun close() {
        closed = true
        generation += 1
        reconnectJob?.cancel()
        reconnectJob = null
        sLock {
            ws?.close(1000, "bye")
            ws = null
        }
        runCatching { connManager.unregisterNetworkCallback(netCallback) }
        setState(ConnState.IDLE)
    }

    companion object {
        fun wsUrl(base: String, agentId: String, token: String): String {
            val b = base.trimEnd('/')
            val w = when {
                b.startsWith("https://") -> "wss://" + b.removePrefix("https://")
                b.startsWith("http://") -> "ws://" + b.removePrefix("http://")
                else -> "ws://$b"
            }
            return "$w/api/agents/$agentId/chat/ws?token=$token"
        }
    }
}
