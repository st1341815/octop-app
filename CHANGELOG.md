# 变更记录

> 开发口径记录（症状 / 根因 / 实测数据 / 踩坑），最新在顶部。

### v1.1.14 — 底部输入栏三个控件对齐到同一水平线

症状：底部输入栏里「附件按钮 / 输入框 / 发送按钮」不在同一条水平线上。

根因：`ChatInputBar` 的 Row 用 `Alignment.Bottom` 对齐，但三者高度不同 —— 附件按钮 44dp、`OutlinedTextField`
最小高度 56dp、发送/停止按钮 46dp → 底边齐、中心线不齐，视觉上错位。

改法：
- 对齐改 `Alignment.CenterVertically`（三者垂直中心线对齐）。
- 附件按钮从 `IconButton` 换成 `Box(44dp) + clickable`（M3 IconButton 有 48dp 最小触控区，会跟 44dp 的发送键错开）；
- 发送 / 停止按钮 46dp → 44dp，跟附件按钮同尺寸；
- 附件禁用态 tint 手动给 `text3`（原来 IconButton 的 disabled 自动变淡没了）。

### v1.1.13 — 深浅色手动切换（跟随系统 / 浅色 / 深色）

背景：v1.1.11 起有两套 Blueprint 配色，但 `OctopTheme` 只读 `isSystemInDarkTheme()` —— App 内没有开关，
想换只能去系统设置里改。

改法：
- `core/Prefs.kt`：新增 `ThemeMode`（`SYSTEM` 默认 / `LIGHT` / `DARK`）+ `prefs.themeMode`（key `theme_mode`，读坏兜底 SYSTEM）。
- `ui/Theme.kt`：`OctopTheme(themeMode = ThemeMode.SYSTEM)` —— 只有 SYSTEM 走 `isSystemInDarkTheme()`，另两档硬钉。
- `ui/ThemeSwitch.kt`（新）：`LocalThemeMode` / `LocalSetThemeMode` 两个 CompositionLocal；`ThemeModeButton`
  顶栏图标随当前档变（BrightnessAuto / LightMode / DarkMode），点开菜单三选一、当前项打 ✓；
  `ThemeModeSelector` 给设置对话框用（FilterChip，跟网络模式同款）。
- `MainActivity`：`themeMode` 是 Compose state，注入两个 Local；切换时写 `prefs.themeMode` → 立即换色，重启后保持。
- 入口三处：专家列表顶栏（刷新按钮左边）、登录页右上角、设置对话框「外观」一节（点保存生效）。

### v1.1.12 — 深色模式下专家回复正文改纯白

症状：深色蓝图主题里专家回复正文吃的是 `text` 的蓝白 #E8F1FA，看着偏灰，要求改白。

改法：
- `BlueprintColors` 新增 `replyText` token：Dark = `#FFFFFF`，Light = `#0F2A44`（与 `text` 同，浅色不动）。
- `MarkdownText` 的 Prose 段显式用 `Blueprint.colors.replyText` —— 原来是 `Text` 不设 color，
  继承外层 onSurface（= text）。代码块 `codeText` / 思考过程 / 状态行等次要文字不动。

实测：模拟器深色聊天页取色，#FFFFFF 出现在正文区域（`ui-dark-chat-112.png`）。

### v1.1.11 — 换上 Blueprint 配色（方案 E：深蓝图纸 / 图纸白）

背景：UI 重设计的 5 个方案里选了 E（Blueprint，渲染图在 `generated/octop-android-redesign/`）。
这一版只落**配色 + 形状 + 网格底纹**，页面结构和交互不动。

- `ui/Theme.kt` 重写：
  - 新增 `BlueprintColors`（23 个语义 token）+ `BlueprintDark` / `BlueprintLight` 两套取值，
    经 `LocalBlueprintColors` 暴露成 `Blueprint.colors`；对照表在
    `generated/octop-android-redesign/README.md`。
  - M3 `colorScheme` 由 Blueprint 色板映射：`primary` = 标注黄（#FFC857 / #F2B33D）、
    `onPrimary` = #12233A、`surface` = 顶栏/输入栏色。**`outline` 故意给 text3** ——
    项目里把 `outline` 当三级文字用（「草稿 · 仅供参考」），给 `line` 会看不清。
  - `Shapes` 全套归零（0 圆角，直角硬边）。
  - 新增 `Modifier.blueprintGrid(colors)`：26px 网格底纹，画在容器自己的绘制层。
- `AppNav`：`NavHost` 自带 background + 网格；三屏 `Scaffold` 改 `containerColor = Color.Transparent`、
  `TabRow` 透明，让网格透出来。
- 用户气泡改成方案 E 的「黄底块」：`bubbleBg / bubbleLine / bubbleText`（直角 + 1px 黄边），
  不再用 `primary` 大面积填充（黄色只做标注）。
- 前景型强调统一走 `accentText`（浅色下是压深的赭黄 #8A5200，否则浅底黄字 1.9:1 看不清）：
  流式光标、未读角标、云端连接名、附件 tint、打字指示。
- 代码块 / 状态色接入 Blueprint：`CodeBlock` 用 `codeBg/codeText`（不再写死 #1E1E1E），
  `connColor` 改四态（ok / warn / err / text3），未读 `Badge` 黄底深字。
- 其余显式圆角（16/12/10/20/8dp）统一归零。

对比度（WCAG AA ≥ 4.5:1）：Dark text 13.9 / text2 8.3 / text3 5.0；Light text 13.1 / text2 5.3 / text3 4.7。

第二批（同一版内，顶栏 / 列表 / 输入栏也换成方案 E 的线框 + mono 标注）：

- `AgentListScreen`：顶栏改成 `OCTOP / AGENTS`（mono 小标）+「专家」标题；`TabRow` 换成自绘方框页签
  （选中 = 黄底 + accentInk 字，未选 = 透明 + line 边）；`AgentCard` 从 `Card` 改成
  `border(line) + background(card)` 直角线框，头像 44dp 圆形 → 34dp 方形，状态行用 mono。
- `ThreadListScreen`：副标题 `会话` → `THREADS · 03`（mono），线程卡去掉 `Card` 改线框。
- `ChatScreen`：顶栏标题 titleLarge + SemiBold，连接状态前置 `●` 且 mono；assistant 消息左侧加一条
  `lineStrong` 竖线 + mono 专家名；打字指示 `…` → `▍`；发送 / 停止按钮从 `FilledIconButton` 换成
  直角方块（黄底 accentInk 图标，禁用时 line + text3）。
- `LoginScreen`：顶部加 `OCTOP / LOGIN` mono 小标。

实测（模拟器 emulator-5554 / Android 14 / 1080×2400，配 `tools/mock_octop.py` 假服务端跑登录后三屏）：

- 没有 admin 密码进不去真服务端 → mock 只实现 `/api/health`、`/api/auth/login`、`/api/agents?scope=mine`、
  `threads`、`history`、`/api/providers/resolved` + WS 握手（101 后挂着不断开，App 才显示「● 已连接」）。
  模拟器里内网地址填 `http://10.0.2.2:18090`。
- **坑 1**：`probe()` 判活是 `body.contains("\"ok\":true")` → mock 必须输出**紧凑 JSON**
  （`separators=(",",":")`），带空格的 `{"ok": true}` 会判「内网不通」。
- **坑 2**：`last_active` 服务端是 **epoch 秒**（`now_ts() = int(time.time())`）；mock 给毫秒 → 全显示「刚刚」。
- 截图取色核对（PIL）与 Theme.kt 一致：浅色 #EEF3F8 背景 / #FAFCFE 卡片 / #F7FAFD 面板 / #E4EDF6 代码块 /
  #FFF4DA 用户气泡；深色 #0C2438 / #0B2338 / #0A1E30 / #24343B；网格线 #182F42（0x0D 白叠深色底）。
- 三屏 + 团队页签（成员行）+ 云端空态 + 代码块「复制」+「已思考 39 字」折叠 均正常。

### v1.1.10 — 图片可以点开看大图 + 保存到相册

症状：v1.1.9 把会话里的图片显示出来了，但**点不动**——不能放大、不能下载。

根因：**不是 bug，是没做**。`ImageThumb` 就是个静态 `Image`，`MessageAttachment` / `MessageItem` 也没有任何
点击回调，全屏查看器和「保存」这两个能力从来没写过。网页端能点开是因为它有 lightbox + 下载链接。

改法（新增 `ui/ImageViewer.kt`）：
- **点击放大**：`ImageThumb` 加 `onClick`，`MessageAttachment` / `MessageItem` 一路上抛到 `ChatScreen`
  的 `viewer: Attachment?` 状态 → 弹 `Dialog(usePlatformDefaultWidth = false)` 全屏黑底看图。
  手势：双指缩放（1x~6x）+ 拖动 + 双击 1x/2.5x 切换；顶栏是 关闭 / 文件名 / 保存。
  用户自己发的图、assistant 内联图、工具产出的图（v1.1.9 那条链路）现在都点得开。
- **保存**：字节还是走带 token 的 `api.fetchBytes(a.bytesPath(agentId))`（`/media/preview`），
  不能交给系统图片库直接下。
  - Android 10+：`MediaStore.Images` + `RELATIVE_PATH = Pictures/Octop` + `IS_PENDING` 两段式写入，
    **不需要任何存储权限**；写失败会把占位行删掉。
  - Android 8/9（minSdk 26）：落到应用自己的外部目录 `getExternalFilesDir(Pictures)/Octop`（也不用权限），
    Toast 里给出完整路径。
- 全屏解码用 2048 下采样（列表缩略图是 512 / 产出图 720），放大后不糊。

注意：图片字节必须带 `Authorization` 头，所以「分享」只能走应用内（要做的话是保存后再用 FileProvider 发 intent），
这一版只做保存 + Toast。

### v1.1.9 — 会话里「产出的图片」不显示

症状：专家在会话里发的图（截图 / 生成图 / `send_file_to_user` 交付的文件），网页端能看到，手机端一条都不显示。

根因（两个独立的口子，都要堵）：
1. **history 解析把 tool 行整行丢掉**。`send_file_to_user` / 截图 / 生成图 的产物不在 assistant 正文里，
   而是单独一条 `role=tool` 行：`content: [{type:"tool_result", name:"send_file_to_user",
   output:"<JSON 字符串，带 preview_url / workspace_path>"}]`。服务端在 history 里已经把这些
   块补好了 `preview_url`（`/api/agents/{id}/media/preview?source=…`，`_enrich_history_tool_media`），
   网页端就是靠它渲染文件卡片。而 App 的 `historyEntryToMessage()` 开头
   `if (role == "system" || role == "tool") return null` —— 整行丢，图自然没了。
   另外 `image_url` 之类的内联图片块也走 `else -> {} // image_url 等忽略`。
2. **WS 的 `attachment` 帧没处理**。流式过程中，服务端对交付型工具会额外推
   `{"type":"attachment","kind":"image","url":"/api/agents/…/media/preview?…","filename":"x.png"}`
   （`iter_dashboard_attachment_frames`）。`ChatController.onFrame` 的 `when` 里没有这个分支 → 被丢弃，
   所以连"这一轮刚生成的图"也要等重新进会话才可能看到（而历史那边又丢了）。

改法：
- `Models.kt`
  - `Attachment` 加 `urlPath`（服务端算好的相对预览路径）+ `bytesPath(agentId)`：
    有 `urlPath` 就用它；`file://` 或绝对路径走 `media/preview?source=…`；否则仍按工作区路径拼。
    （工具产出的是绝对路径 / file:// URL，客户端拼不出工作区相对路径。）
  - 新增 `mediaBlocksFromToolOutput()` / `toolEntryAttachments()`：解析 tool_result 的 JSON 输出，
    取 image / file / video / audio 块 → 附件；**只认交付型工具**（`send_file`、`send_file_to_user`、
    `desktop_screenshot`、`mobile_screenshot`、`generate_image`、`generate_video`，对齐网页端
    `MEDIA_PUSH_TOOL_BASES`）或输出里带 `octop_delivery` 标记的——其它工具输出里的媒体块是给模型看的，
    搬上界面只是噪音（`read_file` 的 `[image offloaded: …]` 文本因此仍不显示）。
  - `historyEntryToMessage()`：tool 行不再一律丢，带交付媒体的转成 `role=attachment`（只有图片/文件块）；
    assistant 的内联 `image` 块也收进 attachments。
- `ChatController.kt`：`onFrame` 加 `"attachment"` 分支 → `onAttachmentFrame()`，
  按 `url` 建附件气泡，同 url 去重（多帧 / 重连重放）。
- `ChatScreen.kt`：`MessageItem` 加 `role=attachment` 分支（整块铺开、不套气泡）；
  assistant 气泡也渲染 attachments；图片字节改走 `a.bytesPath(agentId)`；
  产出的图单独用 720 下采样（512 铺满整宽太糊），缩略图缓存键带上尺寸。

实测（`thr_01MAQC4BQAK7XTH37F55XE2HMC`，126 条历史）：
- 解析出 10 张产出图（overview / A-terminal / … / tokens.png），全部带 `preview_url`；
- `GET /api/agents/ZJRYZS/media/preview?source=file%3A%2F%2F%2F…tokens.png&mime_type=image%2Fpng`
  带 token 返回 `200 image/png 249759 B`（与磁盘文件等大），客户端 `fetchBytes` 这条路通。

### v1.1.8 — 专家页新增「团队」「云端」两个页签

需求：手机上只能看到专家列表，系统里的**团队**（多专家协作）和**云端**（对端 Octop 的专家/团队）看不到，也没有入口。

改法：
- 专家页顶部加三页签 `TabRow`：**专家 / 团队 / 云端**（对齐网页端对话页的 scope 分组）。
  - **专家 / 团队**：同一个 `GET /api/agents?scope=mine` 响应，按 `kind`（`expert` | `team`）分组。
    团队本身就是一条 agent 行（`agent_id` 即团队 id，`/api/agents/{id}/threads` 与专家通用），
    所以团队点进去的会话列表 / 聊天 / 模型切换 / 附件全部复用现有链路，**没有新增后端接口**。
    团队卡片多一行「成员：…」（服务端只对 `kind=team` 下发 `members`）。
  - **云端**：`GET /api/bridge/connections` 拿云端协同连接，再对**已连接**的连接调
    `GET /api/bridge/connections/{id}/agents` 拿对端专家/团队；按连接分段展示，
    段头是连接名 + 已连接/未连接。单条连接拉取失败只在该段显示错误，不炸整页；
    未连接的连接不发请求（隧道必然失败），只显示「未连接」。
    没配云端协同 → 空态「还没有云端协同」；账号没有 bridge 权限 → 403 单独文案提示。
- 云端专家的 `agent_id` 是 `bridge:{connection_id}:{remote_agent_id}`：服务端中间件
  （`api/middleware/bridge_proxy.py`）把 `/api/agents/bridge:…/…` 透明代理到对端，
  `/api/agents/{id}/chat/ws` 的 WS 也走 `_bridge_chat_ws` → 会话/历史/发消息不用另写协议。
- 路由参数 encode/decode：`bridge:cid:aid` 带冒号，`nav.navigate` 前 `Uri.encode`、落地页 `Uri.decode`，
  避免冒号被当成 scheme 分隔符。
- 云端专家的模型列表改从对端取（`GET /api/bridge/connections/{id}/providers/resolved`），
  否则下拉里全是本地 provider，选完发给对端的 `model_ref` 对不上。
- `OctopApp.cloudAgents` 缓存云端列表，`agentById()` 两处都找（会话页标题 / 欢迎语要用）。

实测（本机 `127.0.0.1:8089`）：
- `GET /api/agents?scope=mine` 返回 7 条，其中 `B9QDNS kind=team`（带 `members`）；`GET /api/agents/B9QDNS/threads` 正常返回团队线程 → 团队走原链路成立。
- `GET /api/bridge/connections` 返回 `[]`（本机未配云端协同）→ 云端页走空态。

### v1.1.7 — 闪退：`ForegroundServiceDidNotStopInTimeException`（保活服务超时未停止）

崩溃原文（v1.1.5 / Android 17 SDK 37）：
```
android.app.RemoteServiceException$ForegroundServiceDidNotStopInTimeException:
  A foreground service of type dataSync did not stop within its timeout:
  ComponentInfo{com.octop.mobile/com.octop.mobile.svc.KeepAliveService}
```

根因：保活服务用的是 `foregroundServiceType="dataSync"`。
**Android 15（API 35）起 `dataSync` 前台服务有 6 小时 / 24h 的时长上限**；到点系统回调
`Service.onTimeout(startId, fgsType)`，给几秒宽限后若服务还没 `stopSelf()`，
系统就直接抛这个 `RemoteServiceException` 把进程干掉（用户看到的就是闪退）。
旧代码没重写 `onTimeout`，也没在上限内停 → 后台挂久了必崩（「经常闪退」的一个隐藏来源）。

改法：
- 保活服务类型从 `dataSync` 换成 **`specialUse`**（长期保活自建服务的长连接，没有 6h 时长上限）：
  - `AndroidManifest.xml`：`<service android:foregroundServiceType="specialUse">` + 子类型
    `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="…"/>`；
    权限 `FOREGROUND_SERVICE_DATA_SYNC` → `FOREGROUND_SERVICE_SPECIAL_USE`。
  - `KeepAliveService.onStartCommand`：`ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`（API 34+）。
- 同时重写 `onTimeout(startId, fgsType)`（API 35）和 `onTimeout(startId)`（API 34），
  里面 `stopSelf()` 兜底：万一还有别的限时类型 / 厂商限制，也只是断连不崩进程。

说明：`specialUse` 是给「无法归到其它类型但用户可见、有明确用途」的前台服务用的；侧载自用没问题，
若将来上架应用商店需在控制台填写使用理由。

### v1.1.6 — 专家列表过滤「已停用」的专家

症状：手机上专家列表里出现一个已经关掉的专家（`state=stopped`，界面显示「已停止」），点进去也用不了。

根因：`GET /api/agents?scope=mine` 会把**所有**专家都返回（含 `last_state=stopped` 的）；
服务端启动时 `if row.last_state == "stopped": continue`，也就是停用的专家不会被拉起，发消息会直接得 `AGENT_NOT_RUNNING`；
而手机端没有「启动专家」的入口 → 这一项在手机上是个死条目。

改法：
- `Api.agents()` 过滤 `state == "stopped"`（要重新启用请去网页端「专家」页启动）。
- 顺手把剩下几种状态的文案本地化：`running 运行中 / starting 启动中 / stopping 停止中 / failed 启动失败 / error 异常 / created 未启动`，不再把英文原值直接显示给用户。

### v1.1.5 — 自动模式（AUTO）在外网连不上：解析逻辑修复

症状：网络模式选「自动」时，人在外网访问不了（选「内网/外网」却能通）。根因全在 `Api.resolveBase()` 的 AUTO 分支：

- **旧逻辑串行探三次**：上次成功地址 → 内网（和上一条常常是同一个地址，等于白探一遍）→ 才轮到外网。每次 5s 超时 → 外网首次解析要 10~15 秒，界面像「连不上」。
- **全部探活失败时 `else -> lan` 且被当成功结果写进 `prefs.lastGoodBase`**：一次瞬时抖动（进电梯/切网）就把「上次成功地址」覆盖成内网地址，然后从外网连时先白探它 5 秒，且结果还被缓存 60 秒，期间所有请求都往内网打、全失败。
- **切网不重探**：`ConnectivityManager.onAvailable` 触发重连时没有 `invalidateBase()`，60 秒缓存里的旧地址（多是从家里带来的内网地址）先被用一次。
- **请求失败不换地址**：`request()` 遇到 `IOException` 直接把「连不上服务器」抛给用户，不重新解析、不重试。
- 另有一类配置原因（不是代码 bug）：外网地址留空时 AUTO 没有任何外网候选，只能打回内网；v1.1.4 起默认内网地址是占位 `192.168.1.10:8089`，全新安装/清数据后不填真实地址也会两个候选全不通。

改动（`data/Api.kt`、`net/ChatSocket.kt`）：
- **候选去重 + 并行探活**：AUTO 把 `lastGoodBase / lan / wan` 去重后 `async` 一起探，按优先级取第一个活的 → 外网解析从 10~15s 降到最多 5s（外网 1~2s 就绪）。
- **探活结果分「成功/兜底」两类**：只有成功才 `prefs.lastGoodBase = 解析结果`；全不通只回内网兜底、`alive=false`，缓存 **5 秒**（`FAIL_CACHE_MS`）而不是 60 秒。
- **切网即重探**：`ChatSocket` 的 `NetworkCallback.onAvailable` 里先 `api.invalidateBase()` 再重连。
- **请求失败自动重试一次**：`request()` 拆出 `requestOnce()`，捕到 `java.io.IOException`（含超时）→ `invalidateBase()` → 重新解析地址再试一次，第二次还失败才抛给调用方（最多 1 次，不会循环）。
- 版本 `versionName 1.1.5` / `versionCode 10`。

构建/签名（同日修复）：
- v1.1.4 / v1.1.5 首次上传的 APK 是用**换过 HOME 后 AGP 新生成的 debug 证书**签的（`$HOME/.android/debug.keystore`），
  与 v1.1.1–v1.1.3 的证书（SHA-256 `13677ef5…c113f`）不同 → 覆盖安装报「与已安装的应用签名不同」。
- 修法：`android/local.properties`（gitignored）加一行 `debugKeystore=<原 debug.keystore 绝对路径>`，
  `app/build.gradle.kts` 的 `signingConfigs.getByName("debug")` 读它并把 `storeFile` 钉死；
  v1.1.4 / v1.1.5 的 APK 已用原证书**重新构建并替换**到 release（版本号没变），可直接覆盖安装。

说明：`uploadAttachment()` / `fetchBytes()` 这次没加重试（前者一趟 multipart 失败重发可能重复上传，后者失败本来就降级成文件名）；网络切换后它们下一次调用会走新的 `baseUrl()`。

### v1.1.4 — 开源发布前的脱敏

功能零变化，只把仓库/安装包里属于个人部署现场的东西换成了通用示例：

- 默认地址与示例占位换成通用值：`Prefs.DEFAULT_LAN_URL` = `http://192.168.1.10:8089`，`NetworkUi.SAMPLE_LAN/SAMPLE_WAN` = `http://192.168.1.10:8089` / `https://octop.example.com:8443`，`network_security_config.xml` 注释同步。
- 文档里原来写的真实内网 IP、公网域名、证书 CN、线程 id、模型 ref、专家 id、本机绝对路径 → 全部改成 `192.168.1.10` / `<你的域名>` / `provider-x/model-x` 这类占位。
- `shots/` 截图不再随仓库发布（截图里是真实会话与真实地址）。
- 升级后**已登录的设备不受影响**（地址存在本地 prefs 里）；全新安装需要自己填服务器地址。

### v1.1.3 — 「加载更早的消息」翻不动 / 点几次出现空行

用户反馈：会话里点「加载更早的消息」只出一小段，再点就空转，永远到不了最早。**是 bug，不是设计。**

根因：**服务端分页 offset 的单位是「投影行数」，客户端却拿「已显示的消息条数」当 offset。**
- 服务端 `GET .../history?limit=50&offset=N`：按 `thread_messages` 表 `seq DESC` 取 50 **行**（`infra/db/repos/thread_messages.py: page()`），这 50 行里绝大多数是 `role=tool` 的工具结果、以及只调工具的中间 assistant 轮——客户端 `historyEntryToMessage` 把 tool/system 行丢掉、空内容也丢，50 行常常只剩十几条可见。
- 客户端旧代码：`offset = st.messages.count { !it.pending }`（可见条数）。于是一页 50 行只显示了 12 条，下一次拿 offset=12 去要「第 12~61 行」——和已看过的 0~49 大面积重叠，去重后新增 0 条 → 之后每次点击 offset 都不动，原地打转。
- 实测（真机同款历史：5211 行里可见仅 185 条）：旧逻辑第一次 12 条 → 3 次点击后卡在 36 条，覆盖服务端行数 86/5211，之后永远 0 新增。
- 顺带：历史里 1314 条「只有 thinking 的中间工具轮」在思考模式设成「不显示」时，渲染成没有任何内容的空 Column → 就是用户看到的「空行」。

改法：
- `HistoryPage.rawCount`：记下响应 `messages` 数组的**原始条数**；`ChatController.historyOffset` 按它累加（首屏 = 第一页 rawCount；翻页 = 上次 offset + rawCount）。`loadHistory` / `teardown` 归零。
- 一页 50 行可能一条可见消息都没有 → `loadMoreHistory` 一次点击最多连翻 8 页（`MORE_MAX_PAGES`），凑到 ≥8 条新消息（`MORE_MIN_NEW`）或到底就停；`rawCount==0` 且 `has_more` 为真时强制收敛，不再死循环。翻页期间的重复窗口继续按 id 去重。
- `historyEntryToMessage`：assistant **带 `tool_use` 且没有正文**的中间工具轮直接不显示（它的 thinking 是调工具前的独白，不是给用户看的）。
- `MessageItem`：思考模式「不显示」且这条没有正文时不再渲染空壳（不留空行）。
- 翻页 job 独立成 `moreJob`，重连刷新 / 切会话时取消；取消时清掉「加载中」。
- 用 5211 行真实历史离线模拟新逻辑：首屏 12 条 → 第 1 次点击 +9（覆盖行 250）→ … → 第 21 次点到头（185/185 条全显示，`has_more=false` 正常收尾）。

### v1.1.2 — 治「经常闪退」：崩溃留痕 + 两个高概率崩溃点

用户反馈手机上经常闪退，但手上没有堆栈。这一版做两件事：**把下一次崩溃的现场存下来**，并**修掉代码里两个最可能造成闪退的点**。

**① 崩溃现场留痕（`core/CrashLog.kt`）**
- `Thread.setDefaultUncaughtExceptionHandler` 把未捕获异常写到 `filesDir/crashes/crash-<时间>.txt`（时间、线程名、机型/Android 版本/App 版本 + 完整堆栈），保留最近 5 份，写完照常交回系统默认处理器退出（不吞异常）。
- 下次启动由 `AppNav` 的 `CrashReportGate` 读最近一份弹窗显示，按钮「复制并关闭」→ 复制后直接贴进对话即可；读一次就删，不会每次启动都烦。
- 装在 `OctopApp.onCreate()` 最前面（早于 `Prefs`/`Api`），启动阶段崩也能抓到。

**② 高概率崩点 1：消息 id 撞 key → LazyColumn 抛 `Key … was already used`**
- 服务端把客户端发来的 `client_pending_id` 直接当历史消息的 `id` 存。网络一抖（切网/息屏恢复/重连）：消息已落库成 `m_xxx` 但 `user` 回声帧没收到 → 本地 `m_xxx` 还是 pending 气泡；随后 `loadHistory` 把 `page.messages + pending` 拼起来 → 同 id 两个 item → Compose LazyColumn `IllegalArgumentException` 当场闪退。这条路径在「断线/重连」时反复触发，和「经常闪退」对得上。
- 修：`loadHistory` 先取 `histIds = page.messages.ids`，只保留不在历史里的 pending；`loadMoreHistory` 翻页结果按已有 id 去重（别的设备同时发消息会让 offset 窗口错位出重复）。
- 另外也在 `AppNav` 里加了崩溃弹窗，万一还有别的崩点能直接拿到堆栈。

**③ 高概率崩点 2：相册原图整张解码 → OOM**
- 附件缩略图原先 `BitmapFactory.decodeByteArray` 无采样整张解（还在主线程），`LruCache(24)` 按张数不按字节算：12MP 照片一张 ARGB_8888 ≈ 48 MB，24 张 ≈ 1 GB → 必 OOM 被系统杀。
- 修：`decodeThumb()` 先 `inJustDecodeBounds` 量尺寸，按最长边 512 取 2 的幂 `inSampleSize` 下采样；`ThumbCache` 改为按 `byteCount` 封顶 8 MB；解码挪到 `Dispatchers.IO`。

**④ 顺手**：`Prefs.token` 读写包 `runCatching` —— 换机恢复/系统升级后 Keystore 密文解不开会抛异常，不能崩在启动路径上（读失败按「未登录」处理）。

**下一步**：再用一阵，若还闪退，启动弹窗点「复制并关闭」，把堆栈贴过来 → 直接定死崩点，不用猜。

### v1.1.1 — 外网地址填错时的可诊断性

背景：用户手机外网报 `failed to connect to octop.example.com/… (port 8843) from … after 8000ms`。
根因不是代码：外网入口是 **Cloudflare 代理的 `octop.example.com`**，代理只转发白名单端口（443/2053/2083/2087/2096/**8443**），8843 不在里面 → 连到 CF anycast 就挂住超时。
实测 `https://octop.example.com:8443/api/health` → 200（CF 回源正常），`wss://…:8443/api/agents/<你的专家 id>/chat/ws` 握手 + subscribe + ping 全通；TLS 是 CF 边缘签的证书，OkHttp 系统信任库直接认，不用自签信任。
正确填法：`https://<你的域名>:8443`（端口 8443，不是 8843）。设置弹窗里就能改（改完自动 `invalidateBase()`），不用退出登录。

客户端顺手修的三处：
- `Prefs.clean()` **没写协议自动补**：私有地址（127./10./192.168./172.16-31./localhost）补 `http://`，其它补 `https://`。之前不补的话 OkHttp 抛 `Expected URL scheme 'http' or 'https'`。
- 登录页/设置弹窗的地址框加示例占位（`http://192.168.1.10:8089` / `https://octop.example.com:8443`），外网框下加提示「要带 https:// 和端口；端口必须是对外开放的那个（如 8443）」。
- 登录时把 OkHttp 的原文包一层：`SocketTimeoutException` → 「连接超时：… 检查地址和端口对不对。」，其它 `IOException` → 「连不上服务器：… 检查网络模式、地址和端口。」
- 「测试连接」同样先 `Prefs.normalize()` 再探（之前输入框没写协议直接探会误报不通）；`probeClient` 超时 3s → **5s**（外网走 CF 首次 DNS+TLS 抖动能到 3~4s，3s 会假阴性：实测第一次"外网 不通"、再点一次就"外网 通"）。

### v1.1.0 — 模型切换 + 附件（图片/文件）

两块新能力，都在会话页：

**① 模型切换（顶栏右侧）**
- 数据源 `GET /api/providers/resolved`（实测 19 个模型，服务端已按「供应商启用 + 模型启用 + 权限」过滤），第一项固定是「自动（跟随专家默认）」。
- 选中 → 本地立刻生效，同时 `PATCH /api/agents/{id}/threads/{tid} {"model_ref": …}` 落库（`RenameThreadBody.model_ref`；传 `null` 是「清回自动」，所以要显式发 `JsonNull`，不能省字段）。
- 本轮消息的 WS `user_turn` 帧同时带 `model` 覆盖（`UserTurnWsFrame.model`），双保险：PATCH 失败也能按所选模型跑，只是没落盘（会弹提示）。
- 新会话（thread 还没建）：先建线程 → PATCH 落模型 → 再发消息，见 `ChatController.send()`。
- 打开已有会话：从 `GET /threads` 的 `model_ref` 回读（history 接口不带这个字段）。

**② 附件（输入栏左侧回形针）**
- `ActivityResultContracts.OpenDocument()`（`*/*`）选文件 → 读字节（`OpenableColumns` 拿文件名/大小，>20 MB 直接拒）→ `POST /api/agents/{id}/upload` multipart `file` → 响应里的 `workspace_path` 挂成待发附件 chip（图片显示缩略图，可点 × 移除）。
- 发送时按服务端 `content_parts_from_dashboard_turn` 的约定发 content blocks：图片 `{type:"image", source:{type:"url", url, media_type}, preview_url, workspace_path, filename}`；其它 `{type:"file", filename, media_type, workspace_path}`。服务端只认 `workspace_path`，预览 URL 会被忽略。
- **纯附件、不带文字也能发**（`send()` 的空判断从 `text.isBlank()` 放宽到「文字和附件都空」）；`text` 为空时兜底塞一个空 text block，避免服务端收到空 content。
- 用户气泡里的图片走 `GET /api/agents/{id}/media/preview?source=…&mime_type=…` 拉字节（`Api.fetchBytes` + `BitmapFactory`，`LruCache<String,Bitmap>(24)` 缓存，滚列表不重复下载）；非图片渲染成文件名 chip。历史消息的 `inbound_attachments` 走同一套渲染。

**③ 顺带修的一个坑：回合「零输出」时界面什么都没发生**
- 症状：选了个不通的模型发消息，`…` 转一会儿消失，**界面上什么都没留下**，用户以为卡住了。
- 根因：模型调用失败时服务端把错误写成一条 `status=error` 的 assistant 消息**只入库**，WS 上不发 `error` 帧（`ws.py` 里明确注释了 live turn 上不主动发 error，避免被当成流失败气泡）。客户端流式路径不落这条消息，所以永远看不到。
- 修法：`ChatController` 加 `turnStreamed` 标记（本轮有没有收到过 token/reasoning）。`finishTurn()` 时若为 false 且当前有 thread → `loadHistory(silent = true)` 回拉一次，把服务端那条错误消息显示出来（`Models.historyEntryToMessage` 把 `status=error` 的 assistant 消息渲染成红色错误气泡）。自己已经弹过 `error` 帧的分支不触发（避免盖掉本地气泡）。

实测（emulator-5554 / Android 15 / API 35，自建 Octop `http://<nas-ip>:8089`）：
- 模型下拉：点顶栏「自动」→ 弹出 19 个模型（带供应商副标题）→ 选 `provider-x/model-x` → 顶栏变 `model-x`；服务端核对 `threads` 里 `model_ref = provider-x/model-x` ✅（新会话建线程后 PATCH 生效）。
- 发文本消息 → 正常流式（`已思考 78 字` + `Hello there, nice to meet you!`），用的是所选模型 ✅。
- 附件：回形针 → 系统文件选择器 → 选 `b.png` → 待发条出现缩略图 + `b.png` + ×；发送后服务端 history 里 user 消息 `inbound_attachments=[{filename:b.png, media_type:image/png, kind:image, workspace_path:inbound/1797833622_b.png}]` ✅；用户气泡里缩略图正常显示 ✅。
- 纯附件（不带文字）发送：history 里 user `content=[]` + `inbound_attachments` 有值，服务端正常受理 ✅。
- 零输出兜底：带图片 + 文本模型 → 服务端 `404 Model not found`（见「已知限制」的视觉模型配置坑）→ **界面自动补出红色错误气泡** ✅（修之前是静默）。
- 收尾：临时 `e2e_token` 注入代码已移除（dex 里 `e2e_token`/`TEST-ONLY` 0 命中），卸载重装确认停在登录页；两个测试会话（两个专家各一条）已 `DELETE` 清掉，上传到 `inbound/` 的测试图也删了。

### v1.0.3 — 修「切换会话时串会话」
症状：切换会话记录后，当前会话里出现别的会话的文本（整段历史或流式碎片）。

根因（两处，都是缺"归属校验"）：
1. `ChatController.loadHistory()` / `loadMoreHistory()` 是异步的，回来后**直接 `_state.update` 覆盖当前会话的消息**，没有校验"这份历史还是不是当前会话的"。切会话时旧请求晚到，就把上一个会话的历史写进了新会话的界面（而且旧请求也没被取消）。
2. WebSocket 是按 agent 建的长连接，帧里服务端已经盖了 `thread_id`（`ws_hub.stamp_thread_id`，注释写明"so clients can drop cross-talk"），但客户端**没看这个字段**；切会话瞬间旧连接的残留帧（token/reasoning/user 回显）会被追加到新会话的气泡里。

修法：
- `ChatController` 引入**会话代次 `openSeq`**：`open()/close()` 自增，所有异步回调（WS 帧、连接状态、历史响应）带上发起时的 seq，回来对不上直接丢弃；`teardown()` 同时 `historyJob?.cancel()` 取消在飞的历史请求。
- `onFrame()` 增加**thread_id 闸门**：帧里的 `thread_id` 与当前会话不一致就丢弃（`thread_id` 缺失的帧如 `done` 放行）。
- `ChatSocket.onMessage()` 增加 `if (closed) return`，已关闭连接的残留帧不再上抛。
- `Api.history()` 增加响应校验：返回的 `thread_id` 与请求不一致时返回空页。
- 顺手：`loadMoreHistory()` 的 offset 改为"已确认消息数"（`count { !it.pending }`），本地 pending 气泡不再把分页偏移顶偏。

复现与验证（emulator-5554 / API 35，人为给 `Api.history` 加 2.5s 延迟模拟慢网络）：
- 旧逻辑：点 A 会话 → 返回 → 点 B 会话，**1 秒后 B 会话里显示的是 A 的消息**（A 的历史晚到覆盖了 B），再等一会儿才被 B 的历史换回来 —— 串会话复现。
- 修复后：同样操作，B 会话只显示"加载中"，随后是 B 自己的消息，**全程没有出现 A 的内容**。

### v1.0.2
思考过程展示的 5 项优化（默认仍折叠）：
- **状态化折叠标签**：流式中 `思考中…（N 字）`，完成后 `已思考 N 字`，展开时 `收起思考过程`；
- **设置项「思考过程」**：折叠（默认）/ 展开 / 不显示，存在 `Prefs.thinkMode`（key `think_mode`），入口在专家列表右上角「设置」弹窗，旁边带一句「模型草稿，仅供参考」；
- **展开时限高**：`heightIn(max = 260.dp)` + 内部 `verticalScroll`，实测容器高度正好 260dp（683px @420dpi），草稿不再把正文顶出屏幕；
- **可复制 + 草稿标注**：展开块包 `SelectionContainer`，上方一行 `草稿 · 仅供参考`；
- **流式刷新降频**：纯思考阶段 100ms 一刷，正文仍 40ms（`ChatController.scheduleFlush`）。

实测（emulator-5554 / Android 15 / API 35）：折叠 → `已思考 595 字`，点开出现 `草稿 · 仅供参考` + 260dp 限高滚动；设置切「展开」→ 所有思考块默认展开；切「不显示」→ 思考块完全不渲染、正文正常；新建会话发消息 → 回复完成后 `已思考 275 字`。
（注：当前模型**不流式下发 reasoning**，思考块在回合结束时整段到达，所以 `思考中…（N 字）` 这个中间态实测没触发过；标签逻辑两种都覆盖，换成会流式吐 reasoning 的模型即可见。）

### v1.0.1
- **App 图标换成 Octop 官方图标**：从 Octop 桌面端应用包取 `ui/images/icon_256.png`（红底白 logo 圆角块）。
  - legacy 图标：`res/mipmap-{mdpi..xxxhdpi}/ic_launcher.png`（48/72/96/144/192，Lanczos 缩放）；
  - adaptive 图标：`mipmap-anydpi-v26/ic_launcher.xml` = `drawable/ic_launcher_background.png`（官方红色渐变）+ `drawable/ic_launcher_foreground.png`（官方白色 logo，裁到 bbox 后缩到 192px@xxxhdpi，落在 66dp 安全区正中）；
  - 删掉原来手绘的 `drawable/ic_launcher_foreground.xml`（聊天气泡 + 三点）。
- **修「输入法挡住输入框」**：根因是 `targetSdk=35`，Android 15 强制 edge-to-edge，`windowSoftInputMode=adjustResize` 已被系统忽略，窗口不再因键盘缩小。
  - `MainActivity` 显式 `enableEdgeToEdge()`（各版本行为统一）；
  - `ChatScreen`：`Modifier.padding(pad).consumeWindowInsets(pad).imePadding()` —— 键盘弹出时输入栏贴在键盘上方，底部导航栏高度不重复计算；
  - `LoginScreen`：`systemBarsPadding() + imePadding()`（之前 edge-to-edge 下标题会顶到状态栏）；
  - 设置弹窗内容 `imePadding()`。
  - 实测（emulator-5554 / **Android 15** / API 35）：登录页点密码框、会话页点输入框，输入栏都落在键盘正上方（输入栏 y 从 2148 移到 1373，键盘顶 ~1450）。
