package com.octop.mobile.data

import android.net.Uri
import com.octop.mobile.core.NetMode
import com.octop.mobile.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ApiException(
    message: String,
    val httpCode: Int = 0,
    val errCode: String = "",
) : Exception(message)

/**
 * Octop REST 客户端。
 * - 每个响应都检查 X-Octop-Access-Token（服务端滑窗续签），有就覆盖本地 token。
 * - 401 → 清 token，上层跳回登录页。
 * - 内外网地址解析：LAN / WAN 直取，AUTO 并行探活再选；成功结果缓存 60 秒，全不通的兜底值只缓存 5 秒。
 */
class Api(val prefs: Prefs) {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS) // WS 协议层 ping；pong 超时会触发 onFailure → 重连
        .build()

    private val probeClient = OkHttpClient.Builder()
        // 5s：外网走 Cloudflare 首次 DNS+TLS 抖动能到 3~4s，3s 会误报「不通」
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedBase: String? = null
    @Volatile
    private var cachedAt = 0L

    /** 缓存的是「探活成功」的地址（ttl 60s）还是「全不通」的兜底值（ttl 5s，不能当成功缓存）。 */
    @Volatile
    private var cachedAlive = false

    fun invalidateBase() {
        cachedBase = null
        cachedAt = 0L
        cachedAlive = false
    }

    suspend fun baseUrl(force: Boolean = false): String {
        val c = cachedBase
        if (!force && c != null) {
            val ttl = if (cachedAlive) 60_000L else FAIL_CACHE_MS
            if (System.currentTimeMillis() - cachedAt < ttl) return c
        }
        val (resolved, alive) = resolveBase()
        cachedBase = resolved
        cachedAt = System.currentTimeMillis()
        cachedAlive = alive
        // 只有探活成功才记「上次成功地址」——全不通时的内网兜底值绝不能写进来污染（否则一次瞬时
        // 断网会把从外网重连变成先白探 5 秒内网）
        if (alive) prefs.lastGoodBase = resolved
        return resolved
    }

    /**
     * 解析当前该用的基础地址，返回 (地址, 是否探活成功)。
     *
     * AUTO：候选 = 上次成功地址 / 内网 / 外网（去重），**并行探活**——最多等一次 5 秒，
     * 而不是串行三次（上次成功 + 内网重复，外网要等到第 3 轮，10~15 秒）。
     * 按优先级（上次成功 → 内网 → 外网）取第一个活的候选。
     * 全部不通时返回内网地址兜底 + alive=false（短缓存，不写 lastGoodBase）。
     */
    private suspend fun resolveBase(): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        when (prefs.netMode) {
            NetMode.LAN -> prefs.lanUrl.ifBlank { Prefs.DEFAULT_LAN_URL } to true
            NetMode.WAN -> prefs.wanUrl.ifBlank { prefs.lanUrl.ifBlank { Prefs.DEFAULT_LAN_URL } } to true
            NetMode.AUTO -> {
                val lan = prefs.lanUrl.ifBlank { Prefs.DEFAULT_LAN_URL }
                val wan = prefs.wanUrl
                val candidates = listOf(prefs.lastGoodBase, lan, wan)
                    .map { it.trim().trimEnd('/') }
                    .filter { it.isNotBlank() }
                    .distinct()
                val alive = coroutineScope {
                    candidates.map { c -> async { c to probe(c) } }.awaitAll()
                }.toMap()
                val picked = candidates.firstOrNull { alive[it] == true }
                if (picked != null) picked to true else lan to false
            }
        }
    }

    /** 探一个地址是否活着（/api/health 返回 {"ok":true,...}） */
    suspend fun probe(base: String): Boolean = withContext(Dispatchers.IO) {
        if (base.isBlank()) return@withContext false
        try {
            val req = Request.Builder().url(base.trimEnd('/') + "/api/health").build()
            probeClient.newCall(req).execute().use { r ->
                val body = r.body?.string().orEmpty()
                r.isSuccessful && body.contains("\"ok\":true")
            }
        } catch (t: Throwable) {
            false
        }
    }

    // ---------- 底层请求 ----------

    /**
     * 发请求。网络层 IOException（含超时）时先 `invalidateBase()` 重新解析一次地址再重试一次——
     * 刚从内网切到外网/地址缓存过期时，第一发常常打的是已失效的那个地址，重试就能落到活地址上，
     * 不用把「连不上服务器」直接甩给用户。（最多 1 次重试，不会无限循环。）
     */
    private suspend fun request(
        method: String,
        path: String,
        body: JsonElement? = null,
        auth: Boolean = true,
    ): JsonElement {
        var retried = false
        while (true) {
            try {
                return requestOnce(method, path, body, auth)
            } catch (e: java.io.IOException) {
                if (retried) throw e
                retried = true
                invalidateBase()
            }
        }
    }

    private suspend fun requestOnce(
        method: String,
        path: String,
        body: JsonElement? = null,
        auth: Boolean = true,
    ): JsonElement = withContext(Dispatchers.IO) {
        val base = baseUrl()
        val builder = Request.Builder().url(base + path)
        if (auth && prefs.token.isNotBlank()) {
            builder.header("Authorization", "Bearer " + prefs.token)
        }
        val payload: RequestBody? = body?.let { it.toString().toRequestBody(JSON_MEDIA) }
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(payload ?: ByteArray(0).toRequestBody(null))
            "PATCH" -> builder.patch(payload ?: ByteArray(0).toRequestBody(null))
            "DELETE" -> builder.delete()
            else -> builder.method(method, payload)
        }
        client.newCall(builder.build()).execute().use { r ->
            // 滑窗续签：拿到新 token 立刻换掉旧的
            r.header(TOKEN_HEADER)?.takeIf { it.isNotBlank() }?.let { prefs.token = it }
            val text = r.body?.string().orEmpty()
            if (r.code == 401) {
                val code = parseErrorCode(text)
                if (auth) {
                    prefs.logout()
                    throw ApiException("登录已失效，请重新登录", 401, code)
                }
                // 登录接口自己的 401 = 用户名或密码不对
                val msg = if (code == "AUTH_FAILED") "用户名或密码错误" else parseError(text, r.code)
                throw ApiException(msg, 401, code)
            }
            if (!r.isSuccessful) {
                throw ApiException(parseError(text, r.code), r.code, parseErrorCode(text))
            }
            if (text.isBlank()) JsonObject(emptyMap()) else JSON.parseToJsonElement(text)
        }
    }

    private fun parseErrorCode(text: String): String = runCatching {
        val root = JSON.parseToJsonElement(text) as? JsonObject
        val err = root?.get("error") as? JsonObject
        err?.str("code")
    }.getOrNull() ?: ""

    private fun parseError(text: String, code: Int): String = runCatching {
        val root = JSON.parseToJsonElement(text) as? JsonObject
        val err = root?.get("error") as? JsonObject
        err?.str("message")
    }.getOrNull() ?: "请求失败（HTTP $code）"

    // ---------- 接口 ----------

    /** 登录。MFA 未实现：服务端要求两步验证时返回错误提示。 */
    suspend fun login(username: String, password: String): JsonObject {
        val body = buildJsonObject {
            put("username", username)
            put("password", password)
        }
        val obj = request("POST", "/api/auth/login", body, auth = false) as? JsonObject
            ?: throw ApiException("登录响应异常")
        val token = obj.str("access_token")
            ?: throw ApiException("该账号启用了两步验证，客户端暂不支持")
        prefs.token = token
        val user = obj["user"] as? JsonObject
        prefs.username = user?.str("username") ?: username
        prefs.displayName = user?.str("display_name") ?: ""
        return obj
    }

    suspend fun me(): JsonObject =
        request("GET", "/api/auth/me") as? JsonObject ?: JsonObject(emptyMap())

    suspend fun agents(): List<AgentSummary> {
        val arr = request("GET", "/api/agents?scope=mine") as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonObject)?.let { AgentSummary.fromJson(it) } }
            // 停用的专家（服务端 `last_state=stopped`：启动时不会被拉起，发消息也会直接 AGENT_NOT_RUNNING）
            // 在手机端没法启动它，列出来只会点进去报错 → 直接不显示。要重新启用请去网页端。
            .filter { it.state != "stopped" }
    }

    /**
     * 云端协同连接列表（`GET /api/bridge/connections`）。
     * 账号没有「云端协同」权限时服务端返回 403（ApiException.httpCode == 403）。
     */
    suspend fun bridgeConnections(): List<BridgeConnection> {
        val arr = request("GET", "/api/bridge/connections") as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonObject)?.let(BridgeConnection::fromJson) }
    }

    /**
     * 一条云端协同连接对端的专家与团队（`GET /api/bridge/connections/{id}/agents`）。
     * 服务端已把对端 agent 改写成 `bridge:{connection_id}:{remote_agent_id}`；
     * 之后会话 / 历史 / WS 都用这个 id，服务端中间件透明代理到对端。
     */
    suspend fun remoteAgents(connectionId: String): List<AgentSummary> {
        val path = "/api/bridge/connections/${Uri.encode(connectionId)}/agents"
        val arr = request("GET", path) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonObject)?.let { AgentSummary.fromJson(it) } }
            // 对端停用的专家/团队同样没法从手机端拉起来 → 不显示
            .filter { it.id.isNotBlank() && it.state != "stopped" }
    }

    /** 云端专家的可选模型：对端 `GET /api/providers/resolved`（经 bridge 隧道）。 */
    suspend fun remoteModels(connectionId: String): List<ModelOption> {
        val path = "/api/bridge/connections/${Uri.encode(connectionId)}/providers/resolved"
        val arr = request("GET", path) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonObject)?.let(ModelOption::fromJson) }
    }

    /**
     * 「云端」页数据：每条连接一段。未连接的不发请求（隧道必然失败），
     * 单条连接拉取失败只影响这一段，不炸整页。
     */
    suspend fun cloudSections(): List<CloudSection> {
        val conns = bridgeConnections()
        return conns.map { c ->
            if (!c.connected) {
                CloudSection(
                    connectionId = c.id,
                    connectionName = c.name,
                    connected = false,
                    agents = emptyList(),
                    hint = "云端协同未连接，请到网页端「云端协同」重新连接",
                )
            } else {
                try {
                    CloudSection(
                        connectionId = c.id,
                        connectionName = c.name,
                        connected = true,
                        agents = remoteAgents(c.id),
                    )
                } catch (e: ApiException) {
                    if (e.httpCode == 401) throw e
                    CloudSection(
                        connectionId = c.id,
                        connectionName = c.name,
                        connected = true,
                        agents = emptyList(),
                        hint = e.message ?: "拉取对端专家失败",
                    )
                } catch (e: Exception) {
                    CloudSection(
                        connectionId = c.id,
                        connectionName = c.name,
                        connected = true,
                        agents = emptyList(),
                        hint = e.message ?: "拉取对端专家失败",
                    )
                }
            }
        }
    }

    suspend fun threads(agentId: String, limit: Int = 100): List<ThreadSummary> {
        val arr = request("GET", "/api/agents/$agentId/threads?limit=$limit") as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonObject)?.let { ThreadSummary.fromJson(it) } }
            .sortedByDescending { it.lastActive }
    }

    /** 新会话。rebind=false：不动网页端「当前会话」，只建一条新线程。 */
    suspend fun createThread(agentId: String): String {
        val obj = request("POST", "/api/agents/$agentId/threads?rebind=false") as? JsonObject
            ?: throw ApiException("创建会话失败")
        return obj.str("thread_id") ?: throw ApiException("创建会话失败")
    }

    suspend fun history(
        agentId: String,
        threadId: String,
        limit: Int = 50,
        offset: Int = 0,
    ): HistoryPage {
        val obj = request(
            "GET",
            "/api/agents/$agentId/threads/$threadId/history?limit=$limit&offset=$offset",
        ) as? JsonObject ?: return HistoryPage(emptyList(), false, false, false)
        // 双保险：响应里的 thread_id 对不上就当空页，宁可空白也不串会话
        val respTid = obj.str("thread_id")
        if (!respTid.isNullOrBlank() && respTid != threadId) {
            return HistoryPage(emptyList(), false, false, false)
        }
        val arr = obj["messages"] as? JsonArray ?: JsonArray(emptyList())
        val msgs = arr.mapNotNull { el -> (el as? JsonObject)?.let { historyEntryToMessage(it) } }
        return HistoryPage(
            messages = msgs,
            hasMore = obj.bool("has_more") ?: false,
            turnActive = obj.bool("turn_active") ?: false,
            loading = obj.bool("history_loading") ?: false,
            rawCount = arr.size,
        )
    }

    suspend fun cancelTurn(agentId: String, threadId: String) {
        request("POST", "/api/agents/$agentId/threads/$threadId/cancel")
    }

    suspend fun markRead(agentId: String, threadId: String) {
        request("POST", "/api/agents/$agentId/threads/$threadId/read")
    }

    suspend fun renameThread(agentId: String, threadId: String, title: String) {
        val body = buildJsonObject { put("title", title) }
        request("PATCH", "/api/agents/$agentId/threads/$threadId", body)
    }

    suspend fun deleteThread(agentId: String, threadId: String) {
        request("DELETE", "/api/agents/$agentId/threads/$threadId")
    }

    // ---------- 模型切换 ----------

    /** 可选的对话模型：服务端已按「供应商启用 + 模型启用 + 当前用户可见」过滤过。 */
    suspend fun resolvedModels(): List<ModelOption> {
        val arr = request("GET", "/api/providers/resolved") as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el -> (el as? JsonObject)?.let(ModelOption::fromJson) }
    }

    /** 线程当前绑定的模型（列表接口里带 model_ref；history 里没有）。null = 跟随专家默认。 */
    suspend fun threadModelRef(agentId: String, threadId: String): String? =
        threads(agentId).firstOrNull { it.id == threadId }?.modelRef

    /** 把线程的模型选择存到服务端（粘性设置，下次打开/其它端也生效）。null = 清空回「自动」。 */
    suspend fun patchThreadModel(agentId: String, threadId: String, modelRef: String?) {
        val body = buildJsonObject {
            put("model_ref", modelRef?.takeIf { it.isNotBlank() }?.let { JsonPrimitive(it) } ?: JsonNull)
        }
        request("PATCH", "/api/agents/$agentId/threads/$threadId", body)
    }

    // ---------- 附件 ----------

    /** 上传一个会话附件到专家工作区 inbound/，返回的 path 就是发送时要带的 workspace_path。 */
    suspend fun uploadAttachment(
        agentId: String,
        filename: String,
        mediaType: String,
        data: ByteArray,
    ): Attachment = withContext(Dispatchers.IO) {
        val base = baseUrl()
        val part = data.toRequestBody(mediaType.toMediaTypeOrNull() ?: OCTET_STREAM)
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", filename, part)
            .build()
        val req = Request.Builder()
            .url("$base/api/agents/$agentId/upload")
            .header("Authorization", "Bearer " + prefs.token)
            .post(body)
            .build()
        client.newCall(req).execute().use { r ->
            r.header(TOKEN_HEADER)?.takeIf { it.isNotBlank() }?.let { prefs.token = it }
            val text = r.body?.string().orEmpty()
            if (r.code == 401) {
                prefs.logout()
                throw ApiException("登录已失效，请重新登录", 401, parseErrorCode(text))
            }
            if (!r.isSuccessful) {
                throw ApiException(parseError(text, r.code), r.code, parseErrorCode(text))
            }
            val obj = runCatching { JSON.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw ApiException("上传响应异常")
            Attachment.fromUploadJson(obj) ?: throw ApiException("上传响应缺少文件路径")
        }
    }

    /** 取一个接口路径的原始字节（附件缩略图用）；失败返回 null，让 UI 退化成文件名。 */
    suspend fun fetchBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val builder = Request.Builder().url(baseUrl().trimEnd('/') + path)
            if (prefs.token.isNotBlank()) builder.header("Authorization", "Bearer " + prefs.token)
            client.newCall(builder.build()).execute().use { r ->
                r.header(TOKEN_HEADER)?.takeIf { it.isNotBlank() }?.let { prefs.token = it }
                if (!r.isSuccessful) null else r.body?.bytes()
            }
        } catch (t: Throwable) {
            null
        }
    }

    companion object {
        /** 探活全部失败时的兜底地址只短缓存 5 秒（成功地址缓存 60 秒）。 */
        private const val FAIL_CACHE_MS = 5_000L

        const val TOKEN_HEADER = "X-Octop-Access-Token"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
