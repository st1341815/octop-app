#!/usr/bin/env python3
"""Mock Octop 服务端 —— 只为在模拟器里把 App 的「登录后页面」跑出来看排版。

用法： python3 mock_octop.py [port]
模拟器里把「内网地址」填 http://10.0.2.2:<port>，用户名/密码随便填。
"""
import json
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 18090
NOW = int(time.time())  # 服务端 last_active 是 epoch 秒
MIN = 60
HOUR = 3600
DAY = 86400

AGENTS = [
    {
        "agent_id": "a1",
        "name": "小8",
        "description": "AI 编程实战导师，上下文管理 / 任务分解 / 调试 / 代码审查",
        "color": "#2563EB",
        "state": "running",
        "unread_count": 2,
        "last_active": NOW - 3 * MIN,
        "welcome_message": "你好，我是小8。",
        "default_model": "openai/gpt-4o",
        "kind": "expert",
    },
    {
        "agent_id": "a2",
        "name": "暖通报价专家",
        "description": "中央空调 / 地暖 / 新风 报价单与方案生成",
        "color": "#059669",
        "state": "running",
        "unread_count": 0,
        "last_active": NOW - 2 * HOUR,
        "welcome_message": "",
        "default_model": "anthropic/claude-sonnet-4",
        "kind": "expert",
    },
    {
        "agent_id": "a3",
        "name": "运维值班",
        "description": "飞牛 NAS / Docker / 反代 排障",
        "color": "#D97706",
        "state": "running",
        "unread_count": 0,
        "last_active": NOW - 3 * DAY,
        "default_model": "openai/gpt-4o-mini",
        "kind": "expert",
    },
    {
        "agent_id": "t1",
        "name": "交付小组",
        "description": "多人协作团队：需求 → 设计 → 实现 → 验收",
        "color": "#7C3AED",
        "state": "running",
        "unread_count": 0,
        "last_active": NOW - 20 * MIN,
        "kind": "team",
        "members": [{"name": "小8"}, {"name": "架构师"}, {"name": "测试"}],
    },
]

THREADS = {
    "a1": [
        {
            "thread_id": "th1",
            "title": "帮我看下这段 Kotlin 的协程泄漏",
            "last_active": NOW - 3 * MIN,
            "created_at": NOW - 2 * HOUR,
            "turn_active": False,
            "unread_count": 2,
            "pinned": True,
            "model_ref": "openai/gpt-4o",
        },
        {
            "thread_id": "th2",
            "title": "CLAUDE.md 怎么写才有用",
            "last_active": NOW - 5 * HOUR,
            "created_at": NOW - DAY,
            "turn_active": False,
            "unread_count": 0,
            "pinned": False,
        },
        {
            "thread_id": "th3",
            "title": "长会话上下文压缩策略",
            "last_active": NOW - 2 * DAY,
            "created_at": NOW - 3 * DAY,
            "turn_active": False,
            "unread_count": 0,
            "pinned": False,
            "model_ref": "anthropic/claude-sonnet-4",
        },
    ],
    "a2": [
        {
            "thread_id": "th21",
            "title": "三室两厅 中央空调 报价",
            "last_active": NOW - 2 * HOUR,
            "created_at": NOW - 2 * HOUR,
            "turn_active": False,
            "unread_count": 0,
            "pinned": False,
        }
    ],
    "a3": [],
    "t1": [
        {
            "thread_id": "tht1",
            "title": "v1.2 迭代排期",
            "last_active": NOW - 20 * MIN,
            "created_at": NOW - DAY,
            "turn_active": False,
            "unread_count": 0,
            "pinned": False,
        }
    ],
}

HISTORY = {
    "th1": [
        {
            "id": "m1",
            "role": "user",
            "content": [{"type": "text", "text": "帮我看下这段 Kotlin 的协程泄漏，用 viewModelScope 会不会有问题？"}],
        },
        {
            "id": "m2",
            "role": "assistant",
            "content": [
                {"type": "thinking", "thinking": "先看生命周期：viewModelScope 在 onCleared 时取消……"},
                {
                    "type": "text",
                    "text": "用 viewModelScope 本身没问题，它在 ViewModel 销毁时会自动 cancel。\n\n真正容易漏的是这三处：\n1. 在 withContext 里起的子协程没跟着取消\n2. 回调里用了 GlobalScope\n3. Flow 的 collect 没换成 collectLatest",
                },
            ],
        },
        {
            "id": "m3",
            "role": "user",
            "content": [{"type": "text", "text": "那第三点怎么改？"}],
        },
        {
            "id": "m4",
            "role": "assistant",
            "content": [
                {
                    "type": "text",
                    "text": "把 `collect` 换成 `collectLatest`，新值来了就取消上一次还在跑的收集块：\n\n```kotlin\nviewModelScope.launch {\n    state.collectLatest { s -> render(s) }\n}\n```\n\n这样连快速点击导致的重复渲染也一起解决了。",
                }
            ],
        },
    ],
    "th2": [
        {
            "id": "m21",
            "role": "user",
            "content": [{"type": "text", "text": "CLAUDE.md 怎么写才有用？"}],
        },
        {
            "id": "m22",
            "role": "assistant",
            "content": [
                {
                    "type": "text",
                    "text": "三条原则：只写「会改变 AI 行为」的事实、给可执行的命令、别写成 README。\n\n长度控制在 100 行以内，超了就挪到子文档里让它自己去读。",
                }
            ],
        },
    ],
    "th3": [
        {
            "id": "m31",
            "role": "user",
            "content": [{"type": "text", "text": "长会话上下文压缩有什么策略？"}],
        }
    ],
    "th21": [
        {
            "id": "m211",
            "role": "user",
            "content": [{"type": "text", "text": "三室两厅 120 平，中央空调报价"}],
        },
        {
            "id": "m212",
            "role": "assistant",
            "content": [
                {
                    "type": "text",
                    "text": "按 120㎡ 三室两厅估算：主机 1 台（5HP）+ 内机 4 台，总价约 3.6~4.2 万。明细见下表……",
                }
            ],
        },
    ],
    "tht1": [
        {
            "id": "mt1",
            "role": "user",
            "content": [{"type": "text", "text": "v1.2 迭代排期怎么定？"}],
        }
    ],
}

MODELS = [
    {
        "provider_name": "openai",
        "provider_display_name": "OpenAI",
        "model": "gpt-4o",
        "name": "GPT-4o",
    },
    {
        "provider_name": "anthropic",
        "provider_display_name": "Anthropic",
        "model": "claude-sonnet-4",
        "name": "Claude Sonnet 4",
    },
]


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("[mock] %s %s\n" % (self.command, self.path))

    def _send(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Octop-Token", "mock-token-2")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        # 聊天 WebSocket：只做握手 + 挂着不断开，让 App 的状态显示「在线」
        if (self.headers.get("Upgrade") or "").lower() == "websocket":
            import base64
            import hashlib

            key = self.headers.get("Sec-WebSocket-Key", "")
            acc = base64.b64encode(
                hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()
            ).decode()
            self.wfile.write(
                (
                    "HTTP/1.1 101 Switching Protocols\r\n"
                    "Upgrade: websocket\r\n"
                    "Connection: Upgrade\r\n"
                    "Sec-WebSocket-Accept: %s\r\n\r\n" % acc
                ).encode()
            )
            self.wfile.flush()
            try:
                while self.rfile.read(1):
                    pass
            except Exception:
                pass
            return
        p = urlparse(self.path)
        path, q = p.path, p.query
        if path == "/api/health":
            return self._send({"ok": True, "version": "mock-0.0.1"})
        if path == "/api/auth/me":
            return self._send({"username": "demo", "display_name": "演示账号", "role": "admin"})
        if path == "/api/agents":
            return self._send(AGENTS)
        if path == "/api/bridge/connections":
            return self._send([])
        if path == "/api/providers/resolved":
            return self._send(MODELS)
        parts = [x for x in path.split("/") if x]
        # /api/agents/{aid}/threads
        if len(parts) == 4 and parts[:2] == ["api", "agents"] and parts[3] == "threads":
            return self._send(THREADS.get(parts[2], []))
        # /api/agents/{aid}/threads/{tid}/history
        if len(parts) == 6 and parts[3] == "threads" and parts[5] == "history":
            tid = parts[4]
            return self._send(
                {
                    "thread_id": tid,
                    "messages": HISTORY.get(tid, []),
                    "has_more": False,
                    "turn_active": False,
                    "history_loading": False,
                }
            )
        return self._send({"error": {"code": "NOT_FOUND", "message": "mock 没有这个路由: " + path}}, 404)

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n:
            self.rfile.read(n)
        path = urlparse(self.path).path
        if path == "/api/auth/login":
            return self._send(
                {
                    "access_token": "mock-token-1",
                    "user": {"username": "demo", "display_name": "演示账号", "role": "admin"},
                }
            )
        if path.endswith("/read") or path.endswith("/cancel"):
            return self._send({"ok": True})
        if path.startswith("/api/agents/") and path.endswith("/threads"):
            return self._send({"thread_id": "th_new"})
        return self._send({"ok": True})


if __name__ == "__main__":
    srv = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    print("mock octop on 127.0.0.1:%d" % PORT, flush=True)
    srv.serve_forever()
