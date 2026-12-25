package com.octop.mobile.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder
import java.util.UUID

val JSON: Json = Json { ignoreUnknownKeys = true; isLenient = true }

// ---------- JSON 取值小工具（服务端字段大量可空，用它们免掉一层层 as?） ----------

fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

fun JsonObject.long(name: String): Long? = str(name)?.toLongOrNull()

fun JsonObject.int(name: String): Int? = str(name)?.toIntOrNull()

fun JsonObject.bool(name: String): Boolean? = str(name)?.toBooleanStrictOrNull()

// ---------- 领域模型 ----------

data class AgentSummary(
    val id: String,
    val name: String,
    val description: String,
    val color: String?,
    val state: String,
    val unread: Int,
    val lastActive: Long?,
    val welcome: String?,
    val model: String?,
    /** `expert` | `team`（`GET /api/agents?scope=mine` 里团队也是 agent 行，靠 kind 区分） */
    val kind: String = "expert",
    /** 团队：成员名字（服务端只对 kind=team 下发 members） */
    val members: List<String> = emptyList(),
    /** 云端：所属「云端协同」连接的显示名（对端 agents 列表里带 bridge_connection_name） */
    val cloudName: String? = null,
) {
    val isTeam: Boolean get() = kind == "team"

    /** `bridge:{connection_id}:{remote_agent_id}` —— 云端对端专家/团队，服务端透明代理 */
    val isCloud: Boolean get() = id.startsWith(BRIDGE_PREFIX)

    val bridgeConnectionId: String? get() = bridgeConnectionIdOf(id)

    companion object {
        fun fromJson(o: JsonObject): AgentSummary = AgentSummary(
            id = o.str("agent_id") ?: "",
            name = (o.str("name") ?: "未命名").trim(),
            description = o.str("description") ?: "",
            color = o.str("color"),
            state = o.str("state") ?: "",
            unread = o.int("unread_count") ?: 0,
            lastActive = o.long("last_active"),
            welcome = o.str("welcome_message"),
            model = o.str("default_model"),
            kind = (o.str("kind") ?: "expert").ifBlank { "expert" },
            members = (o["members"] as? JsonArray)?.mapNotNull { el ->
                ((el as? JsonObject)?.str("name") ?: (el as? JsonPrimitive)?.contentOrNull)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
            } ?: emptyList(),
            cloudName = o.str("bridge_connection_name")?.trim()?.takeIf { it.isNotBlank() },
        )
    }
}

const val BRIDGE_PREFIX = "bridge:"

/** 从 `bridge:{connection_id}:{remote_agent_id}` 里取 connection_id；不是云端 id 返回 null。 */
fun bridgeConnectionIdOf(agentId: String): String? {
    if (!agentId.startsWith(BRIDGE_PREFIX)) return null
    val rest = agentId.removePrefix(BRIDGE_PREFIX)
    val cid = rest.substringBefore(':', "")
    return cid.trim().takeIf { it.isNotBlank() && rest.contains(':') }
}

/** 一条「云端协同」连接（`GET /api/bridge/connections`）。 */
data class BridgeConnection(
    val id: String,
    val name: String,
    val status: String,
    val peerUsername: String,
    val lastError: String?,
) {
    val connected: Boolean get() = status == "connected"

    companion object {
        fun fromJson(o: JsonObject): BridgeConnection? {
            val id = o.str("connection_id")?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return BridgeConnection(
                id = id,
                name = (o.str("display_name") ?: "").trim().ifBlank { o.str("peer_username") ?: id },
                status = (o.str("status") ?: "").trim(),
                peerUsername = (o.str("peer_username") ?: "").trim(),
                lastError = o.str("last_error")?.trim()?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * 「云端」页的一段：一条云端协同连接 + 对端的专家/团队。
 * 未连接、或拉取失败时 [agents] 为空，用 [hint] 说明原因。
 */
data class CloudSection(
    val connectionId: String,
    val connectionName: String,
    val connected: Boolean,
    val agents: List<AgentSummary>,
    val hint: String? = null,
)

data class ThreadSummary(
    val id: String,
    val title: String,
    val lastActive: Long,
    val createdAt: Long,
    val turnActive: Boolean,
    val unread: Int,
    val pinned: Boolean,
    val modelRef: String? = null,
) {
    companion object {
        fun fromJson(o: JsonObject): ThreadSummary = ThreadSummary(
            id = o.str("thread_id") ?: "",
            title = o.str("title") ?: "",
            lastActive = o.long("last_active") ?: 0L,
            createdAt = o.long("created_at") ?: 0L,
            turnActive = o.bool("turn_active") ?: false,
            unread = o.int("unread_count") ?: 0,
            pinned = o.bool("pinned") ?: false,
            modelRef = o.str("model_ref")?.takeIf { it.isNotBlank() },
        )
    }
}

/**
 * 可切换的对话模型（来自 `GET /api/providers/resolved`，服务端已按「启用 + 有权限」过滤）。
 * [ref] 与服务端 `model_ref` 同格式：`provider/model`。
 */
data class ModelOption(
    val providerName: String,
    val providerLabel: String,
    val model: String,
    val name: String,
) {
    val ref: String get() = "$providerName/$model"

    val label: String
        get() {
            val display = name.ifBlank { model }
            val provider = providerLabel.ifBlank { providerName }
            return "$provider / $display"
        }

    companion object {
        fun fromJson(o: JsonObject): ModelOption? {
            val provider = o.str("provider_name")?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val model = o.str("model")?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return ModelOption(
                providerName = provider,
                providerLabel = (o.str("provider_display_name") ?: "").trim(),
                model = model,
                name = (o.str("name") ?: model).trim(),
            )
        }
    }
}

/**
 * 会话附件。[path] 是服务端工作区相对路径（`inbound/…`），发送时作为 `workspace_path` 回传。
 * 历史消息里的 `inbound_attachments` 也用它表示。
 */
data class Attachment(
    val path: String,
    val filename: String,
    val mediaType: String,
) {
    val isImage: Boolean get() = mediaType.startsWith("image/")

    companion object {
        /** 上传接口的响应（/api/agents/{id}/upload） */
        fun fromUploadJson(o: JsonObject): Attachment? {
            val path = (o.str("workspace_path") ?: o.str("path"))?.trim()?.takeIf { it.isNotBlank() }
                ?: return null
            return Attachment(
                path = path,
                filename = (o.str("filename") ?: path.substringAfterLast('/')).trim(),
                mediaType = (o.str("media_type") ?: "application/octet-stream").trim(),
            )
        }

        /** 历史消息里的 inbound_attachments 条目 */
        fun fromHistoryJson(o: JsonObject): Attachment? {
            val path = o.str("workspace_path")?.trim()?.takeIf { it.isNotBlank() } ?: return null
            return Attachment(
                path = path,
                filename = (o.str("filename") ?: path.substringAfterLast('/')).trim(),
                mediaType = (o.str("media_type") ?: "application/octet-stream").trim(),
            )
        }
    }
}

/** 附件预览接口路径（图片走 media/preview，其它走 workspace/download）；需带 token 取字节。 */
fun attachmentPreviewPath(agentId: String, a: Attachment): String {
    val enc = URLEncoder.encode(a.path, "UTF-8")
    return if (a.isImage) {
        "/api/agents/$agentId/media/preview?source=$enc&mime_type=${URLEncoder.encode(a.mediaType, "UTF-8")}"
    } else {
        "/api/agents/$agentId/workspace/download?path=$enc"
    }
}

/**
 * 聊天区一条消息。role: user / assistant / error。
 * text 是已累计的正文，thinking 是思考块，streaming=正在流式输出。
 * attachments 只在 user 消息上有（本地刚发的 + history 里的 inbound_attachments）。
 */
data class ChatMessage(
    val id: String,
    val role: String,
    val text: String = "",
    val thinking: String = "",
    val streaming: Boolean = false,
    val pending: Boolean = false,
    val attachments: List<Attachment> = emptyList(),
)

data class HistoryPage(
    val messages: List<ChatMessage>,
    val hasMore: Boolean,
    val turnActive: Boolean,
    val loading: Boolean,
    /**
     * 服务端这一页实际返回的原始条数（含客户端不渲染的 tool / system / 中间轮）。
     * 服务端分页 offset 的单位是「投影行数」不是「界面条数」——下一页 offset 必须按它累加。
     */
    val rawCount: Int = 0,
)

/** 把 history 接口的一条 message 转成 UI 用模型；system/tool 第一版不渲染。 */
fun historyEntryToMessage(o: JsonObject): ChatMessage? {
    val role = o.str("role") ?: return null
    if (role == "system" || role == "tool") return null
    val blocks = o["content"] as? JsonArray ?: return null
    val text = StringBuilder()
    val think = StringBuilder()
    var hasToolUse = false
    for (b in blocks) {
        val bo = b as? JsonObject ?: continue
        when (bo.str("type")) {
            "text" -> text.append(bo.str("text") ?: "")
            "thinking" -> think.append(bo.str("thinking") ?: "")
            "tool_use" -> hasToolUse = true
            else -> {} // image_url 等忽略
        }
    }
    // 中间工具轮：assistant 只调工具、没吐正文（thinking 是它调工具前的独白）。
    // 这种一步一轮的「已思考 N 字」在手机端只是噪音，还会在没有正文时占出空行。
    if (role == "assistant" && hasToolUse && text.isBlank()) return null
    // user 消息的附件：服务端把入库文件挂在 inbound_attachments 上（只给路径与元数据）
    val atts = (o["inbound_attachments"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.let(Attachment::fromHistoryJson) }
        ?: emptyList()
    if (text.isEmpty() && think.isEmpty() && atts.isEmpty()) return null
    val id = o.str("id") ?: ("h_" + UUID.randomUUID().toString().take(8))
    val isError = o.str("status") == "error"
    return ChatMessage(
        id = id,
        role = if (isError) "error" else role,
        text = if (isError && text.isEmpty()) "（上一轮对话出错）" else text.toString(),
        thinking = think.toString(),
        attachments = atts,
    )
}
