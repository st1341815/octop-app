# Octop 安卓客户端 —— 方案 v1.0

> 2026-12-20 ｜ 依据：Octop 源码实测（服务监听 `0.0.0.0:8089`）

---

## 0. 一句话结论

**原生 Kotlin + Jetpack Compose 单模块 App，服务端零改动。**
所有需要的接口 Octop 已经现成：JWT 登录、专家列表、线程列表、历史、**聊天 WebSocket**（双向流式）、全局通知 WebSocket。
本机工具链齐备且**依赖有缓存、可离线出包**：AGP 8.7.3 / Kotlin 2.1.0 / Gradle 8.11.1 / JDK 17 / `android-35` 平台，
`~/.gradle/caches` 里 Compose BOM、OkHttp 4.12、kotlinx-serialization 都在。

---

## 1. 浏览器为什么不稳，客户端对症下什么药

| 浏览器 / PWA 的病 | 客户端的解法 |
|---|---|
| 切后台 30 秒标签页被冻结，WebSocket 掉 | 前台服务（`specialUse` 类型；原 `dataSync` 在 Android 15+ 有 6h 上限）保活连接 + 常驻通知 |
| 被杀后回来白屏、上下文丢失 | 本地缓存线程与草稿；重连后自动 `subscribe` + 补拉 `history` |
| 没有重连策略（或退避很傻） | 自己写的连接状态机：心跳探测、指数退避、网络可用性回调立即重连 |
| 键盘弹起遮输入框、输入法组合串输入乱跳 | Compose 原生输入 + `imePadding` 正确避让 |
| 流式 token 一多就卡（整页重排 + 重渲染整段 markdown） | 只追加最后一个气泡 + 16ms 合并刷新 + 虚拟列表 |
| 长会话被内存回收 | 分页 history（`limit/offset`）按需加载 |
| token 只在 localStorage，容易被清 | EncryptedSharedPreferences 存 JWT，滑窗续签 |

---

## 2. 范围

### 做（App 的全部内容 = 专家会话）

1. **登录**：服务器地址 + 账号密码 → 拿 JWT。
2. **专家列表**：`/api/agents`（头像、名字、未读数、最近活跃）。
3. **会话列表**：某专家的线程（历史会话）——新会话 / 重命名 / 删除 / 未读。
4. **聊天页**：发消息、流式输出、停止生成、工具调用折叠、代码块复制、错误重试。
5. **稳定性层**（见 §5）：心跳、重连、断线恢复、前台服务、通知。

### 不做（明确砍掉）

模型设置、技能、记忆、插件、定时任务、文件管理、终端、远程手机/桌面、用量统计、用户管理、主题、i18n 切换 —— 这些在网页端做，App 不画它们的入口。

> 想用人力保住「和网页端完全同步」的假象没必要：屏幕小，功能多了反而把核心会话做烂。

---

## 3. 架构

```
┌──────────────────── 手机 App ────────────────────┐
│  UI 层        Compose：登录 / 专家列表 / 会话列表 / 聊天       │
│  状态层       ChatStore (StateFlow)  AgentStore            │
│  协议层       OctopApi (OkHttp + JSON)                     │
│               ChatSocket (OkHttp WebSocket + 重连状态机)    │
│  存储层       EncryptedSharedPreferences(token)            │
│               filesDir + JSON 缓存（线程快照/最近消息/草稿） │
│  保活层       ForegroundService (specialUse) + 通知         │
└────────────────────────┬─────────────────────────┘
                         │  HTTP + WebSocket（内网直连）
                         ▼
        Octop Server  http://192.168.1.10:8089
```

**服务端零改动**（除非要外网访问，见 §8-风险 1）。

---

## 4. 接口清单（已逐条核对源码）

### 4.1 HTTP

| 方法 | 路径 | 用途 / 要点 |
|---|---|---|
| POST | `/api/auth/login` `{username,password}` | → `{access_token, token_type, expires_in, user}`；默认 TTL **86400s** |
| — | 任意响应头 `X-Octop-Access-Token` | **滑窗续签**：token 剩余 < 2/3 时服务端签发新 token，客户端必须每次检查并覆盖保存 |
| GET | `/api/agents?scope=mine` | 专家列表，含 `unread_count` / `last_active` |
| GET | `/api/agents/{id}/chat/welcome` | 空会话的欢迎语 + 快捷卡片 |
| GET | `/api/agents/{id}/threads?limit=50` | 线程列表 |
| POST | `/api/agents/{id}/threads` | 新建线程 |
| GET | `/api/agents/{id}/threads/{tid}/history?limit=&offset=` | 历史消息（分页） |
| GET | `/api/agents/{id}/threads/{tid}/execution` | **判断这一轮是否还在跑**（断线恢复关键） |
| POST | `/api/agents/{id}/threads/{tid}/cancel` | 停止生成（也有 WS 版） |
| POST | `/api/agents/{id}/threads/{tid}/read` | 标已读（清未读角标） |
| PATCH / DELETE | `/api/agents/{id}/threads/{tid}` | 重命名 / 删除；PATCH 还接 `model_ref`（v1.1.0 模型粘性）|
| GET | `/api/providers/resolved` | v1.1.0 可切换模型列表（数组，每项 `provider_name/model/name/provider_display_name/input[]`，已按权限过滤）|
| POST | `/api/agents/{id}/upload` | v1.1.0 附件上传（multipart `file`）→ `{workspace_path, filename, media_type, …}`；`workspace_path` 即发送时的引用 |
| GET | `/api/agents/{id}/media/preview?source=&mime_type=` | v1.1.0 图片缩略图（`source` = `inbound/…` 工作区相对路径），需带 token |
| GET | `/api/agents/{id}/workspace/download?path=` | v1.1.0 非图片附件下载（客户端只用来判断可达，不渲染）|
| POST | `/api/agents/{id}/chat/hitl/resume` | 工具审批回传（SSE 响应，P1） |

认证头：`Authorization: Bearer <access_token>`。

### 4.2 WebSocket：聊天

`GET /api/agents/{agent_id}/chat/ws?token=<jwt>`（token 走 query，服务端已支持）

**客户端 → 服务端**

| 帧 | 说明 |
|---|---|
| `{"type":"user_turn","thread_id":"...","text":"...","client_pending_id":"<uuid>","expected_turn_id":"<若有>"}` | 发消息；也支持 `messages[]` OpenAI 格式（v1.1.0 附件就走这条：`content` 里放 `image` / `file` block，带 `workspace_path`）|
| `user_turn.model` | v1.1.0：本轮模型覆盖（`provider/model`），不传 = 跟随线程/专家默认 |
| `{"type":"subscribe","thread_id":"..."}` | 订线程；返回 `turn_status`（active 与否）+ 未清的 steer 帧 |
| `{"type":"cancel","thread_id":"..."}` | 中断当前轮 |
| `{"type":"ping"}` | → `pong` |
| `{"type":"steer_remove", ...}` | 撤回排队消息（P2） |

**服务端 → 客户端**（帧 `type` 字段）

| type | 含义 |
|---|---|
| `turn.started` | 一轮开始，带 `turn_id` |
| `user` | 用户消息回显（带消息 id） |
| `token` | 流式文本增量 `content` |
| `tool_call_chunk` / `tool_result` | 工具调用过程（折叠卡片） |
| `hitl_required` | 需要人工审批 → 转 P1 的审批卡片 |
| `done` / `error` / `turn.ended` / `turn.resumed` | 结束 / 出错 / 结束 / 恢复。⚠️ 模型调用失败**不发 `error` 帧**，只把 `status=error` 的 assistant 消息写进 history → 客户端在「本轮零输出」时回拉一次 history 才看得到（v1.1.0 已实现）|
| `turn_status` | 线程当前是否在跑 |
| `steer.drained` / `steer.discarded` | 排队/撤回消息状态 |

### 4.3 WebSocket：全局通知

`GET /api/notifications/ws?token=<jwt>` → 服务端推 `dashboard_push` 帧（定时任务、主动关怀、后台活干完了）。

---

## 5. 稳定性设计（这个 App 值不值得做的分水岭）

1. **连接状态机**：`IDLE → CONNECTING → CONNECTED → RECONNECTING → CLOSED`。UI 顶部一条细状态条（已连接 / 重连中 · 第 n 次）。
2. **心跳**：连接建立后每 25s 发 `ping`；10s 内没 `pong` 判死链，主动断开重连（不要等 TCP 超时，可能几分钟）。
3. **重连退避**：1s → 2s → 4s → … 封顶 30s + 抖动；`ConnectivityManager` 网络恢复回调触发立即重连、清零退避。
4. **重连后的状态重建（关键）**：
   - 发 `subscribe(thread_id)` → 拿 `turn_status` 知道当前是否在跑；
   - 拉 `history` 增量补齐漏掉的（offset 按已有条数）；
   - `execution` 接口确认在跑的话继续接收流式帧。
5. **发送幂等**：本条消息先本地显示在聊天区（状态=发送中），收 `turn.started` 或 `user` 回显才算成功；断线时未确认的消息留在本地待重发（带 `client_pending_id` 便于去重）。
6. **前台服务**：`KeepAliveService`（`foregroundServiceType=specialUse`，v1.1.7 起；`dataSync` 在 Android 15+ 限时 6h），常驻一条低打扰通知（「Octop · 连接中/已连接」）；同时给用户一段「国产 ROM 电池白名单」引导文案。
7. **令牌**：EncryptedSharedPreferences 存 token；每个响应检查 `X-Octop-Access-Token` 覆盖；收到 401 → 清 token 回登录页（不清草稿和缓存消息）。
8. **流式渲染节流**：token 帧入队，每 16ms 刷一次 StateFlow；列表只更新最后一条气泡。
9. **明文网络**：`network_security_config.xml` 全局放开 cleartext（Android 的 domain-config 只认具体主机名、不认网段，用户自己填的地址没法预判）；外网建议走 HTTPS。
10. **缓存**：最近线程的首屏消息 + 草稿存 JSON 文件；冷启动先秒开缓存，再后台刷新。

---

## 6. 页面（只有 4 个屏）

1. **登录页** —— 服务器地址（默认 `http://192.168.1.10:8089`，可改）+ 用户名 + 密码 + 「记住」。
2. **专家列表** —— 头像/名字/未读红点/最近活跃时间；点进 → 会话列表。
3. **会话列表** —— 顶部「+ 新会话」；每行：标题、最后一条消息摘要、时间；左滑 → 重命名/删除。
4. **聊天页** —— 气泡流（markdown 渲染、代码块带「复制」）、底部输入框（多行自增高、发送按钮变「停止」当在生成时）、顶部标题 + 菜单（重命名/删除/清屏）。

配色/字号：直接跟 Octop 网页端主色（蓝 `#3b82f6`）；深色主题跟系统。

---

## 7. 里程碑与验收

| 阶段 | 内容 | 验收标准 |
|---|---|---|
| **M0 探针** | 登录 + 连 chat WS + 发一条消息收完整个流 | APK 装到手机上，能看到流式输出，断 WiFi 重连后能继续 |
| **M1 MVP** | 4 个屏完整 + 流式渲染 + 停止 + 新建/改名/删除会话 | 和网页端同一会话互发，双方都能看到；App 里跑完的对话网页端也在 |
| **M2 稳定化** | 前台服务 / 心跳 / 退避重连 / 断线补拉 / 本地缓存/草稿 | 后台 10 分钟回来接着显示流式结果；杀进程重启会话还在 |
| **M3 打磨** | 代码块复制、长按复制消息、HITL 审批卡片、通知、错误重试 | 审批卡片能点同意/拒绝/输入答案 |
| **M4 收尾** | 打包签名（自签 keystore）+ README + 安装包 | 出 release APK，能安装覆盖 |

预计 7~9 个开发日（M0 半天）。

---

## 8. 待拍板 / 风险

1. **外网怎么用？** 8089 默认只有内网监听，外面访问得自己加一层反代（比如 `https://<你的域名>:8443`）。要在外面用：
   - 方案 A：反代加一条 `8443 → http://127.0.0.1:8089` 的规则（**必须开 WebSocket 升级透传**，且反代目标只能写 `127.0.0.1`——写本机网卡 IP 会因回环路由不通而超时）。
   - 方案 B：手机走 WireGuard/Tailscale 回内网（不动反代）。
   - 方案 C：先只支持内网。
2. **HITL 审批要不要第一版就做？** 工具授权（`ask` 模式）在手机端如果没卡片，会话会卡住不动。建议 M3 就做，或第一版把本专家切 `allow_all`/别用 ask 模式。
3. **通知**：没有 FCM，靠前台服务常驻连接。后台「主动关怀/定时任务」推送只能 App 在线时弹。
4. **签名**：第一版直接 debug 包安装，不搞上架。
5. **会话列表的「默认会话」**：网页端有 `session_key` 概念（每专家每用户一个默认线程）；App 走 `thread_id` 显式指定更简单，不用管 session_key。

---

## 9. 可复用资产

- 构建配置：AGP 8.7.3 / Kotlin 2.1.0 / Gradle 8.11.1 / JDK 17，Compose BOM 2024.12.01，OkHttp 4.12 + kotlinx-serialization 1.7.3
- 依赖缓存：`~/.gradle/caches`（首次构建联网拉一次，之后离线可出包）
- SDK：`$ANDROID_HOME`（platform 35、build-tools 35、platform-tools/adb）
