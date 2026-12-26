# Octop for Android

![release](https://img.shields.io/badge/release-v1.1.11-blue)
![platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3ddc84)
![lang](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff)

**Octop 专家会话的 Android 原生客户端。**

手机浏览器跑长对话容易断流、丢字、切后台就断；这个 App 直接接 Octop 的 WebSocket：
**OkHttp WS + 心跳 + 指数退避重连 + 重连后回拉 history 增量补偿**，把「手机上和专家对话」做稳。

单 Activity + Jetpack Compose，一份 Gradle 工程，**只出 debug APK**（自用，不做签名分发），
范围刻意克制：不做好友/审批卡片/语音输入，只做「连接稳 + 对话顺」。

---

## 功能

- **登录**：用户名 + 密码 → `POST /api/auth/login`；token 存 `EncryptedSharedPreferences`（Keystore AES-256，异常自动降级，不让 App 起不来），响应头 `X-Octop-Access-Token` 走滑窗续签。
- **网络模式**：`自动 / 内网 / 外网` 三选一。自动模式**并行**探 `GET /api/health`（上次成功地址 → 内网 → 外网，去重后一起探，最多等 5s）选活地址并记住（成功缓存 60s；全不通的兜底值只缓存 5s、不覆盖「上次成功地址」）；切网立即作废重探；请求遇到网络错误自动换地址重试一次。两个地址随时可改。
- **专家列表（三页签：专家 / 团队 / 云端）→ 会话列表 → 会话页**：只列运行中的项（`last_state=stopped` 的停用专家不显示，手机端也没法把它拉起来）；新建 / 删除会话；历史消息向上翻页（`GET .../history?limit&offset`），正文实时流式到达。
  - **专家 / 团队**：同一个 `GET /api/agents?scope=mine`，按 `kind` 分组；团队与专家共用会话链路，卡片多一行成员名单。
  - **云端**：`GET /api/bridge/connections` → 逐条 `GET /api/bridge/connections/{id}/agents`，按云端协同连接分段列出对端的专家和团队（`agent_id` 形如 `bridge:{cid}:{aid}`，服务端透明代理到对端）；未连接的连接只显示「未连接」。
- **思考过程**：折叠（默认）/ 默认展开 / 不显示 三档；展开限高可滚动，标注「草稿 · 仅供参考」。
- **模型切换**：顶栏下拉选模型（`GET /api/providers/resolved`），选中即生效（本轮 `user_turn` 带 `model` 覆盖）并写回线程（`PATCH .../threads/{id}` 粘性，换端也认）。
- **附件**：图片 / 文件上传（≤ 20 MB）→ 作为 content block 随消息发送；图片气泡里显示缩略图（按最长边 512 下采样，内存缓存按字节封顶 8 MB）。
- **点开看大图 / 保存**：会话里任意图片（自己发的、专家产出的）点一下 → 全屏查看（双指缩放 1x~6x、拖动、双击放大），顶栏「保存」写进相册 `Pictures/Octop`（Android 10+ 走 MediaStore，不要权限；8/9 落应用外部目录）。
- **会话里产出的图片/文件**：专家用 `send_file_to_user` / 截图 / 生成图交付的东西，历史里在 tool 行的 `tool_result`（带 `preview_url`），流式时是 WS 的 `attachment` 帧 —— 两条都接上了，整块铺开显示（720 下采样）；其它工具输出里的媒体块不显示（噪音）。
- **断线补偿**：WS 断线指数退避重连；连上后按 `turn_active` + 一次 history 回拉补齐断线期间的消息。
- **保活**：前台服务（`specialUse`）+ 通知渠道，切后台 / 锁屏不断流（不用 `dataSync`：Android 15+ 有 6h/24h 上限，到点会崩）。
- **崩溃留痕**：未捕获异常把堆栈写到 `filesDir/crashes/`，下次启动弹窗显示，一键复制。

## 截图

> 截图暂不随仓库发布（自用设备上的真实会话内容不适合公开）。自己 `./gradlew assembleDebug` 装到手机上，界面和 README 描述一致。

## 技术栈

- Kotlin 17 / Android SDK 35（minSdk 26 = Android 8.0）
- Jetpack Compose（Material 3、`collectAsStateWithLifecycle`）
- OkHttp（REST + WebSocket）、kotlinx.serialization
- 手写 DI（`OctopApp` 一个容器：`prefs` / `api` / `chat`），无第三方框架

## 构建

环境：**JDK 17** + **Android SDK**（platform 35 / build-tools 35）。

```bash
cd android
echo "sdk.dir=/path/to/android-sdk" > local.properties     # 或用 ANDROID_HOME
./gradlew assembleDebug
# → android/app/build/outputs/apk/debug/app-debug.apk
```

> 覆盖安装报「与已安装的应用签名不同」，基本只有一个原因：**用了另一把 debug 证书**。
> AGP 默认用 `$HOME/.android/debug.keystore`，换过 HOME / CI / 沙箱就会生成新证书。
> 想固定住证书，在 `android/local.properties` 里加 `debugKeystore=/绝对路径/debug.keystore`
> （build 脚本会把它应用到 debug signingConfig；不配就还是走 AGP 默认）。

想让构建顺手把 APK 归档到别处（并从 `build/` 移走、按 `octop-android-client-v<版本>-debug.apk` 命名，644）：
在 `android/local.properties` 里加一行 `apkArchiveDir=/你的/归档目录`（或设环境变量 `APK_ARCHIVE_DIR`，
配 `0` 关闭）。`assembleDebug` 末尾的 `archiveDebugApk` 任务负责搬，没配就留在 `build/` 下。

安装：

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

或者直接下载 [Releases](../../releases) 里的 `octop-android-client-vX.Y.Z-debug.apk`（覆盖安装即可，数据不动）。

## 配置（登录页）

填 Octop 服务地址 + 用户名 + 密码，并选网络模式：

| 场景 | 地址怎么写 |
|---|---|
| 内网直连 NAS | `http://192.168.1.10:8089` |
| 外网（Cloudflare 代理） | `https://<你的域名>:8443` |

注意：

- 地址**不带协议会自动补**：私有网段（`127.` / `10.` / `192.168.` / `172.16-31.` / `localhost`）补 `http://`，其它补 `https://`。
- 走 Cloudflare 代理时**端口必须是 CF 支持的那个**（443 / 2053 / 2083 / 2087 / 2096 / 8443 之一，配的是哪个填哪个）——填错端口会「连上 anycast 然后超时」。
- 外网地址可以留空（= 只用内网）；内网地址默认 `http://192.168.1.10:8089`。

## 目录结构

```
android/
└─ app/src/main/java/com/octop/mobile/
   ├─ MainActivity.kt          # 单 Activity + Compose 入口
   ├─ OctopApp.kt              # 手写 DI 容器（prefs / api / chat）
   ├─ core/Prefs.kt            # 双地址 + 网络模式 + 思考模式；token 走 Keystore
   ├─ core/CrashLog.kt         # 未捕获异常落盘 + 下次启动弹窗
   ├─ data/Api.kt              # REST：登录/专家/会话/历史/模型/上传；滑窗续签、内外网探活
   ├─ data/Models.kt           # 数据模型 + history 行 → UI 模型
   ├─ data/ChatController.kt   # 会话状态机：历史分页、发送、去重、重连补偿、模型、附件
   ├─ net/ChatSocket.kt        # WebSocket（心跳、退避重连、content blocks 发送）
   ├─ svc/KeepAliveService.kt  # 前台服务保活
   └─ ui/                      # Login / Agents / Threads / Chat / Markdown / Theme
docs/design-v1.0.md            # 方案 + 接口对照
CHANGELOG.md                   # 每个版本的根因与实测记录
```

## 已知限制

- **只出 debug 包**（未签名）：自用可以，分发给别人需自建签名。
- **审批卡片不做**：命中工具审批时只显示一条提示，需去网页端处理。
- 语音输入、多专家并发会话、MFA / 两步验证登录：未做。
- 附件上限 20 MB（客户端硬编码；整文件读进内存上传）。
- 历史翻页按服务端「投影行数」推进（一页 50 行里可能大量是工具结果行，所以一次点击会连翻多页再出内容）。

## 版本

- 当前：**v1.1.11** — 换上 Blueprint 配色（深蓝图纸 / 图纸白，两套主题 + 26px 网格底纹）+ 线框顶栏 / 列表 + mono 标注
- 完整变更记录：[CHANGELOG.md](CHANGELOG.md)
- 下载：[Releases](../../releases)
