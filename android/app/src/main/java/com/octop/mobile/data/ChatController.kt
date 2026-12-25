package com.octop.mobile.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.octop.mobile.core.Prefs
import com.octop.mobile.net.ChatSocket
import com.octop.mobile.net.ConnState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.UUID

data class ChatUiState(
    val agentId: String = "",
    val agentName: String = "",
    val welcome: String = "",
    val threadId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val conn: ConnState = ConnState.IDLE,
    val turnActive: Boolean = false,
    val loadingHistory: Boolean = false,
    val hasMore: Boolean = false,
    val error: String? = null,
    val fatal: Boolean = false,
    /** 可切换的模型列表（GET /api/providers/resolved） */
    val models: List<ModelOption> = emptyList(),
    /** 当前会话选的模型；null = 自动（跟随专家默认模型） */
    val modelRef: String? = null,
    /** 已上传、待随下一条消息发出的附件 */
    val attachments: List<Attachment> = emptyList(),
    /** 正在上传附件 */
    val uploading: Boolean = false,
)

/**
 * 当前打开的专家会话（全局单例，Activity 重建不丢）。
 *
 * 状态流：打开 → 连 WS → subscribe → 拉 history → 收帧。
 * 发消息走乐观 UI：本地先插气泡(pending)，服务端 user 帧带 message_id 回来才算确认；
 * 断线时消息进 queueTurn，重连（CONNECTED）后自动补发。
 */
class ChatController(
    private val appContext: Context,
    private val api: Api,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var socket: ChatSocket? = null
    private var queueTurn: PendingTurn? = null

    /**
     * 会话代次：每次 open()/close() 自增。
     * 异步回调（历史响应、WS 帧、连接状态）一律带上发起时的 seq，回来时对不上就丢弃，
     * 否则快速切会话时旧会话的历史/流式帧会写进新会话（串会话）。
     */
    private var openSeq = 0

    /** 正在跑的历史请求，切会话时直接取消 */
    private var historyJob: Job? = null

    /**
     * 向上翻页游标。**服务端 offset 的单位是「投影行数」**（thread_messages 表的行，
     * 含客户端不渲染的 tool / system / 中间工具轮），不是界面上看到的消息条数。
     * 所以必须按响应里原始 messages 的条数（HistoryPage.rawCount）累加；
     * 之前拿「已显示消息数」当 offset，永远只覆盖最前面几十行 → 点几次就原地打转。
     */
    private var historyOffset = 0

    /** 向上翻页的请求（多页循环）；重连刷新 / 切会话时取消 */
    private var moreJob: Job? = null

    private data class PendingTurn(
        val messageId: String,
        val text: String,
        val attachments: List<Attachment> = emptyList(),
        val modelRef: String? = null,
    )

    // 流式累积缓冲：token 帧 ~40ms 合并刷一次 UI，避免每个 token 重组一次列表
    private val textBuf = StringBuilder()
    private val thinkBuf = StringBuilder()
    private var streamingId: String? = null
    private var flushJob: Job? = null

    /**
     * 本轮有没有收到过任何流式内容（正文或思考）。
     * 用来兜住「回合结束了但一个字都没吐」的情况：模型调不通时服务端只把错误写进
     * history（assistant 消息 status=error），WS 上不会发 error 帧，客户端只能靠
     * 回拉一次 history 才看得到失败原因。
     */
    private var turnStreamed = false

    fun open(agent: AgentSummary, threadId: String?) {
        val st = _state.value
        if (socket != null && st.agentId == agent.id && st.threadId == threadId) return
        val seq = ++openSeq
        teardown()
        _state.value = ChatUiState(
            agentId = agent.id,
            agentName = agent.name,
            welcome = agent.welcome ?: "",
            threadId = threadId,
        )
        val sock = ChatSocket(
            app = appContext,
            scope = scope,
            api = api,
            prefs = prefs,
            agentId = agent.id,
            onState = { cs -> if (seq == openSeq) onConn(cs) },
            onFrame = { f -> if (seq == openSeq) onFrame(f) },
        )
        socket = sock
        sock.setThread(threadId)
        sock.connect()
        if (threadId != null) loadHistory()
        loadModels()
        loadThreadModel(seq)
    }

    fun close() {
        openSeq += 1
        teardown()
        _state.value = ChatUiState()
    }

    private fun teardown() {
        socket?.close()
        socket = null
        queueTurn = null
        streamingId = null
        textBuf.setLength(0)
        thinkBuf.setLength(0)
        flushJob?.cancel()
        flushJob = null
        historyJob?.cancel()
        historyJob = null
        moreJob?.cancel()
        moreJob = null
        historyOffset = 0
    }

    // ---------- 连接状态 ----------

    private fun onConn(cs: ConnState) {
        _state.update { it.copy(conn = cs) }
        if (cs != ConnState.CONNECTED) return
        // 重连成功：补拉历史（断线期间漏的消息），再补发排队消息
        if (_state.value.threadId != null) loadHistory(silent = true)
        val p = queueTurn
        val tid = _state.value.threadId
        if (p != null && tid != null) {
            if (socket?.sendUserTurn(tid, p.text, p.messageId, p.attachments, p.modelRef) == true) {
                queueTurn = null
            }
        }
    }

    // ---------- 发消息 ----------

    fun send(text: String) {
        val t = text.trim()
        val st = _state.value
        val atts = st.attachments
        if (t.isEmpty() && atts.isEmpty()) return
        if (st.turnActive || st.uploading) return
        val mid = "m_" + UUID.randomUUID().toString().replace("-", "").take(16)
        val model = st.modelRef
        _state.update {
            it.copy(
                messages = it.messages + ChatMessage(
                    id = mid,
                    role = "user",
                    text = t,
                    pending = true,
                    attachments = atts,
                ),
                attachments = emptyList(),
                error = null,
            )
        }
        val tid = st.threadId
        if (tid != null && socket?.sendUserTurn(tid, t, mid, atts, model) == true) return
        // 线程还没建，或连接断着 → 排队
        queueTurn = PendingTurn(mid, t, atts, model)
        if (tid == null) {
            scope.launch {
                try {
                    val newTid = api.createThread(st.agentId)
                    _state.update { it.copy(threadId = newTid) }
                    socket?.subscribe(newTid)
                    // 新会话把这次选的模型落到线程上（同一份粘性设置，网页端也看得到）
                    if (model != null) {
                        runCatching { api.patchThreadModel(st.agentId, newTid, model) }
                    }
                    val q = queueTurn
                    if (q != null && socket?.sendUserTurn(newTid, q.text, q.messageId, q.attachments, q.modelRef) == true) {
                        queueTurn = null
                    }
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            error = e.message ?: "创建会话失败",
                            messages = it.messages.map { m ->
                                if (m.id == mid) m.copy(pending = false) else m
                            },
                        )
                    }
                    queueTurn = null
                }
            }
        } else {
            _state.update { it.copy(error = "连接中断，重连后自动发送…") }
        }
    }

    fun cancelTurn() {
        val st = _state.value
        val tid = st.threadId ?: return
        socket?.sendCancel(tid)
        scope.launch { runCatching { api.cancelTurn(st.agentId, tid) } }
    }

    // ---------- 模型切换 ----------

    private fun loadModels() {
        val seq = openSeq
        // 云端专家（bridge:cid:aid）：模型列表得从对端取，本地 providers 跟对端不是同一套
        val bridgeCid = bridgeConnectionIdOf(_state.value.agentId)
        scope.launch {
            val list = runCatching {
                if (bridgeCid != null) api.remoteModels(bridgeCid) else api.resolvedModels()
            }.getOrNull() ?: return@launch
            if (seq == openSeq) _state.update { it.copy(models = list) }
        }
    }

    /** 打开已有会话时读它粘在服务端的模型选择（列表接口带 model_ref）。 */
    private fun loadThreadModel(seq: Int) {
        val tid = _state.value.threadId ?: return
        val aid = _state.value.agentId
        scope.launch {
            val ref = runCatching { api.threadModelRef(aid, tid) }.getOrNull() ?: return@launch
            if (seq == openSeq) {
                _state.update { if (it.threadId == tid) it.copy(modelRef = ref) else it }
            }
        }
    }

    /**
     * 切模型：本地立刻生效，随后写回线程（服务端 PATCH model_ref）。
     * null / 空 = 自动（跟随专家默认模型），PATCH 显式发 null 才会清掉旧值。
     */
    fun setModel(ref: String?) {
        val cleaned = ref?.trim()?.takeIf { it.isNotBlank() }
        if (_state.value.modelRef == cleaned) return
        _state.update { it.copy(modelRef = cleaned, error = null) }
        val st = _state.value
        val tid = st.threadId ?: return // 新会话：建线程时再落盘（见 send）
        scope.launch {
            try {
                api.patchThreadModel(st.agentId, tid, cleaned)
            } catch (e: Exception) {
                _state.update { it.copy(error = "模型没保存上：${e.message ?: "未知错误"}（本轮仍按所选模型发）") }
            }
        }
    }

    // ---------- 附件 ----------

    /** 选好的文件：读字节 → 传服务端 inbound/ → 挂到待发附件列表。 */
    fun attach(uri: Uri) {
        val st = _state.value
        if (st.uploading || st.agentId.isBlank()) return
        val seq = openSeq
        val aid = st.agentId
        _state.update { it.copy(uploading = true, error = null) }
        scope.launch {
            try {
                val a = withContext(Dispatchers.IO) { readAndUpload(aid, uri) }
                if (seq != openSeq) return@launch
                _state.update { it.copy(uploading = false, attachments = it.attachments + a) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (seq != openSeq) return@launch
                _state.update {
                    it.copy(uploading = false, error = "附件没传上：${e.message ?: "未知错误"}")
                }
            }
        }
    }

    fun removeAttachment(target: Attachment) {
        _state.update { s -> s.copy(attachments = s.attachments.filterNot { it.path == target.path }) }
    }

    private suspend fun readAndUpload(agentId: String, uri: Uri): Attachment {
        val cr = appContext.contentResolver
        var name = ""
        var size = -1L
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (ni >= 0) name = c.getString(ni) ?: ""
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
        }
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/') ?: "attachment"
        if (size > MAX_ATTACHMENT_BYTES) {
            throw ApiException("文件太大（超过 ${MAX_ATTACHMENT_BYTES / 1024 / 1024} MB）")
        }
        val mime = cr.getType(uri)?.takeIf { it.isNotBlank() }
            ?: MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: throw ApiException("读不到这个文件")
        if (bytes.isEmpty()) throw ApiException("文件是空的")
        if (bytes.size.toLong() > MAX_ATTACHMENT_BYTES) {
            throw ApiException("文件太大（超过 ${MAX_ATTACHMENT_BYTES / 1024 / 1024} MB）")
        }
        return api.uploadAttachment(agentId, name, mime, bytes)
    }

    // ---------- 历史 ----------

    private fun loadHistory(silent: Boolean = false) {
        val st0 = _state.value
        val tid = st0.threadId ?: return
        val aid = st0.agentId
        val seq = openSeq
        if (!silent) _state.update { it.copy(loadingHistory = true) }
        historyJob?.cancel()
        moreJob?.cancel()
        moreJob = null
        historyJob = scope.launch {
            try {
                var tries = 0
                while (true) {
                    val page = api.history(aid, tid, limit = HISTORY_PAGE, offset = 0)
                    if (page.loading && page.messages.isEmpty() && tries < 8) {
                        tries += 1
                        delay(1500)
                        continue
                    }
                    // 会话已切换（或已关闭）：这份历史属于上一个会话，直接丢弃
                    if (seq != openSeq) return@launch
                    // 重置流式指针：历史已覆盖断线前的内容，后续 token 另起新气泡
                    streamingId = null
                    textBuf.setLength(0)
                    thinkBuf.setLength(0)
                    // 游标 = 第一页实际吃掉的行数（不是显示条数）
                    historyOffset = page.rawCount
                    _state.update { s ->
                        if (seq != openSeq || s.threadId != tid) return@update s
                        // 服务端把客户端发来的 mid 直接当消息 id 存：历史里已经带着这条消息时，
                        // 本地那枚 pending 气泡绝不能再拼进去——同 id 两个 item 会让
                        // LazyColumn(key=) 抛 "Key ... was already used" 直接闪退。
                        val histIds = page.messages.mapTo(HashSet()) { it.id }
                        val pending = s.messages.filter { it.pending && it.id !in histIds }
                        s.copy(
                            messages = page.messages + pending,
                            hasMore = page.hasMore,
                            turnActive = page.turnActive,
                            loadingHistory = false,
                        )
                    }
                    runCatching { api.markRead(aid, tid) }
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (seq != openSeq) return@launch
                _state.update { it.copy(loadingHistory = false, error = e.message) }
            }
        }
    }

    /**
     * 拉取更早的历史（向上翻页）。
     *
     * 服务端一页 50 行是按「投影行数」算的，里面大半是客户端不渲染的 tool 行 / 中间工具轮，
     * 所以一页可能一条可见消息都没有。一次点击最多连翻 [MORE_MAX_PAGES] 页，凑到有内容为止；
     * 游标按响应原始条数累加（见 historyOffset 注释），不能拿显示条数当 offset。
     */
    fun loadMoreHistory() {
        val st = _state.value
        val tid = st.threadId ?: return
        if (!st.hasMore || st.loadingHistory) return
        val seq = openSeq
        val aid = st.agentId
        val startOffset = historyOffset
        _state.update { it.copy(loadingHistory = true) }
        moreJob = scope.launch {
            try {
                var more = true
                var added = 0
                var rounds = 0
                var offset = startOffset
                while (rounds < MORE_MAX_PAGES && added < MORE_MIN_NEW && more) {
                    val page = api.history(aid, tid, limit = HISTORY_PAGE, offset = offset)
                    if (seq != openSeq) return@launch
                    // 空页却还说有更多 → 别再翻，防止死循环
                    if (page.rawCount <= 0) {
                        more = false
                        break
                    }
                    offset += page.rawCount
                    historyOffset = offset
                    more = page.hasMore
                    rounds += 1
                    if (page.messages.isNotEmpty()) {
                        streamingId = null
                        // 窗口可能和已加载的重复（别的设备同时发消息会让 offset 错位）→ 按 id 去重
                        val known = _state.value.messages.mapTo(HashSet()) { it.id }
                        val older = page.messages.filter { it.id !in known }
                        if (older.isNotEmpty()) {
                            added += older.size
                            _state.update { s ->
                                if (seq != openSeq || s.threadId != tid) return@update s
                                val cur = s.messages.mapTo(HashSet()) { it.id }
                                s.copy(messages = older.filter { it.id !in cur } + s.messages)
                            }
                        }
                    }
                }
                if (seq == openSeq) {
                    _state.update { s ->
                        if (s.threadId != tid) return@update s
                        s.copy(hasMore = more, loadingHistory = false)
                    }
                }
            } catch (e: CancellationException) {
                // 被重连刷新/切会话取消：别把「加载中」挂死在按钮上
                if (seq == openSeq) _state.update { it.copy(loadingHistory = false) }
                throw e
            } catch (e: Exception) {
                if (seq != openSeq) return@launch
                _state.update { it.copy(loadingHistory = false, error = e.message) }
            }
        }
    }

    // ---------- WebSocket 帧 ----------

    private fun onFrame(frame: JsonObject) {
        // 服务端会给帧盖上 thread_id（ws_hub.stamp_thread_id）；不属于当前会话的帧一律丢弃。
        // 切会话瞬间旧连接还在吐尾巴时，就靠这道闸拦住"别的会话的文本"。
        val frameTid = frame.str("thread_id")
        val curTid = _state.value.threadId
        if (!frameTid.isNullOrBlank() && curTid != null && frameTid != curTid) return
        when (frame.str("type")) {
            "token" -> appendStream(frame.str("content") ?: "")
            "reasoning" -> appendThink(frame.str("content") ?: "")
            "tool_call_chunk" -> {
                val name = frame.str("name") ?: ""
                if (name.isNotBlank()) {
                    _state.update { it.copy(error = "正在调用工具：$name") }
                }
            }
            "tool_result" -> _state.update { it.copy(error = null) }
            // 会话里「产出的图片/文件」：服务端在工具交付时推 attachment 帧（url/preview_url + kind）
            "attachment" -> onAttachmentFrame(frame)
            "user" -> onUserEcho(frame)
            "turn.started", "turn.resumed" -> {
                flushNow()
                streamingId = null
                textBuf.setLength(0)
                thinkBuf.setLength(0)
                turnStreamed = false
                _state.update { it.copy(turnActive = true, error = null) }
            }
            "turn.ended", "done" -> finishTurn()
            "turn_status" -> _state.update { it.copy(turnActive = frame.bool("active") ?: false) }
            "turn.busy" -> {
                val mid = frame.str("message_id") ?: frame.str("client_pending_id")
                if (mid != null) unpend(mid)
                _state.update { it.copy(turnActive = false, error = "会话正忙，稍后重试") }
            }
            "error" -> {
                val msg = frame.str("message") ?: "出错了"
                flushNow()
                turnStreamed = true // 已经自己弹了错误气泡，别再回拉历史盖掉
                finishTurn()
                _state.update {
                    it.copy(error = msg, messages = it.messages + ChatMessage(id = newId("e_"), role = "error", text = msg))
                }
            }
            "hitl_required" -> {
                flushNow()
                finishTurn()
                _state.update {
                    it.copy(
                        messages = it.messages + ChatMessage(
                            id = newId("e_"),
                            role = "error",
                            text = "该会话正在等待工具审批。手机端暂不支持审批，请到网页端处理后再回来（会自动续上）。",
                        ),
                    )
                }
            }
            "fatal" -> _state.update {
                it.copy(fatal = true, error = frame.str("message") ?: "登录已失效")
            }
            else -> {}
        }
    }

    /**
     * 工具交付的图片/文件（WS `attachment` 帧，服务端只对 send_file_to_user / 截图 / 生成图这类
     * 交付型工具推）。帧里带的是 `url`（预览地址，服务端算好的），直接当附件渲染。
     * 同一个文件可能被推多帧 / 重连重放 → 按 url 去重；没有 url 的（base64 的渠道媒体）先忽略。
     */
    private fun onAttachmentFrame(frame: JsonObject) {
        val url = (frame.str("url") ?: frame.str("preview_url"))
            ?.trim()?.takeIf { it.isNotBlank() } ?: return
        val kind = (frame.str("kind") ?: "image").trim().lowercase()
        val mime = frame.str("mime_type")?.takeIf { it.isNotBlank() } ?: when (kind) {
            "image" -> "image/png"
            "video" -> "video/mp4"
            "audio" -> "audio/mpeg"
            else -> "application/octet-stream"
        }
        val filename = frame.str("filename")?.trim()?.takeIf { it.isNotBlank() }
            ?: url.substringAfterLast('/').substringBefore('?')
        val att = Attachment(path = url, filename = filename, mediaType = mime, urlPath = url)
        _state.update { st ->
            if (st.messages.any { m -> m.attachments.any { it.path == url } }) st
            else st.copy(
                messages = st.messages + ChatMessage(
                    id = newId("att_"),
                    role = "attachment",
                    attachments = listOf(att),
                ),
            )
        }
    }

    private fun onUserEcho(frame: JsonObject) {
        val mid = frame.str("message_id")
        val content = frame.str("content") ?: ""
        var confirmed = false
        if (mid != null) {
            _state.update { st ->
                val list = st.messages.map { m ->
                    if (m.id == mid && m.pending) {
                        confirmed = true
                        m.copy(pending = false)
                    } else m
                }
                st.copy(messages = list)
            }
            if (confirmed) {
                if (queueTurn?.messageId == mid) queueTurn = null
                return
            }
            if (_state.value.messages.any { it.id == mid }) return
        }
        // 自己断线重连后 echo 的消息 / 其他设备发的消息
        if (content.isNotBlank()) {
            _state.update { st ->
                if (mid != null && st.messages.any { it.id == mid }) st
                else st.copy(messages = st.messages + ChatMessage(id = mid ?: newId("u_"), role = "user", text = content))
            }
        }
    }

    // ---------- 流式累积 ----------

    private fun appendStream(content: String) {
        if (content.isEmpty()) return
        turnStreamed = true
        if (streamingId == null) newStreamingMessage()
        textBuf.append(content)
        scheduleFlush()
    }

    private fun appendThink(content: String) {
        if (content.isEmpty()) return
        turnStreamed = true
        if (streamingId == null) newStreamingMessage()
        thinkBuf.append(content)
        scheduleFlush()
    }

    private fun newStreamingMessage() {
        val m = ChatMessage(id = newId("a_"), role = "assistant", streaming = true)
        streamingId = m.id
        _state.update { it.copy(messages = it.messages + m) }
    }

    private fun scheduleFlush() {
        if (flushJob?.isActive == true) return
        flushJob = scope.launch {
            // 正文 40ms 一刷；纯思考阶段 100ms 一刷（几千字的思考块重排一次不便宜）
            delay(if (textBuf.isEmpty()) 100 else 40)
            flushNow()
        }
    }

    private fun flushNow() {
        if (textBuf.isEmpty() && thinkBuf.isEmpty()) return
        val addText = textBuf.toString()
        val addThink = thinkBuf.toString()
        textBuf.setLength(0)
        thinkBuf.setLength(0)
        val sid = streamingId ?: return
        _state.update { st ->
            st.copy(
                messages = st.messages.map { m ->
                    if (m.id == sid) {
                        m.copy(text = m.text + addText, thinking = m.thinking + addThink, streaming = true)
                    } else m
                },
            )
        }
    }

    private fun finishTurn() {
        flushNow()
        val sid = streamingId
        streamingId = null
        _state.update { st ->
            val list = st.messages
                .filter { m -> !(m.streaming && m.text.isEmpty() && m.thinking.isEmpty()) }
                .map { m -> if (m.streaming) m.copy(streaming = false) else m }
            st.copy(messages = list, turnActive = false)
        }
        // sid 仅为清晰起见保留引用
        if (sid == null) { /* no-op */ }
        // 一个字都没吐就结束了（模型调不通等）：服务端把失败原因只写在 history 里，
        // 回拉一次才能把错误气泡显示出来，否则用户只看到"什么都没发生"。
        if (!turnStreamed && _state.value.threadId != null) {
            loadHistory(silent = true)
        }
        turnStreamed = false
    }

    private fun unpend(mid: String) {
        _state.update { st ->
            st.copy(messages = st.messages.map { m -> if (m.id == mid) m.copy(pending = false) else m })
        }
        if (queueTurn?.messageId == mid) queueTurn = null
    }

    private fun newId(prefix: String): String =
        prefix + UUID.randomUUID().toString().replace("-", "").take(12)

    companion object {
        /** 客户端单文件上限。服务端默认 100 MB；这里保守些——整文件读进内存上传，20 MB 够用不炸。 */
        private const val MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024

        /** 一页的服务端投影行数（首屏与向上翻页同口径） */
        private const val HISTORY_PAGE = 50

        /** 一次点击最多连翻几页：一页 50 行里可能一条可见消息都没有（全是 tool 行 / 中间工具轮） */
        private const val MORE_MAX_PAGES = 8

        /** 一次点击凑到这么多条新消息就停手（别让用户为翻页等太久） */
        private const val MORE_MIN_NEW = 8
    }
}
