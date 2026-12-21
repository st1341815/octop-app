package com.octop.mobile.data

import com.octop.mobile.core.NetMode
import com.octop.mobile.core.Prefs
import kotlinx.coroutines.Dispatchers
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
 * - 内外网地址解析：LAN / WAN 直取，AUTO 先探 health 再选，结果缓存 60 秒。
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

    fun invalidateBase() {
        cachedBase = null
        cachedAt = 0L
    }

    suspend fun baseUrl(force: Boolean = false): String {
        val c = cachedBase
        if (!force && c != null && System.currentTimeMillis() - cachedAt < 60_000L) return c
        val resolved = resolveBase()
        cachedBase = resolved
        cachedAt = System.currentTimeMillis()
        prefs.lastGoodBase = resolved
        return resolved
    }

    private suspend fun resolveBase(): String = withContext(Dispatchers.IO) {
        when (prefs.netMode) {
            NetMode.LAN -> prefs.lanUrl
            NetMode.WAN -> prefs.wanUrl.ifBlank { prefs.lanUrl }
            NetMode.AUTO -> {
                val lan = prefs.lanUrl.ifBlank { Prefs.DEFAULT_LAN_URL }
                val wan = prefs.wanUrl
                val last = prefs.lastGoodBase
                when {
                    last.isNotBlank() && probe(last) -> last
                    probe(lan) -> lan
                    wan.isNotBlank() && probe(wan) -> wan
                    else -> lan
                }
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

    private suspend fun request(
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
        const val TOKEN_HEADER = "X-Octop-Access-Token"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
