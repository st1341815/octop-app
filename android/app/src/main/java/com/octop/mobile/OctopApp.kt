package com.octop.mobile

import android.app.Application
import android.content.Context
import com.octop.mobile.core.CrashLog
import com.octop.mobile.core.Prefs
import com.octop.mobile.data.AgentSummary
import com.octop.mobile.data.Api
import com.octop.mobile.data.ChatController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class OctopApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var api: Api
        private set
    lateinit var chat: ChatController
        private set

    /** 进程级协程作用域：WebSocket 重连、流式合并都挂在这上面，Activity 重建不影响 */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 最近一次拉到的专家列表（列表页写入，其它页按 id 取名字/欢迎语）。含团队（kind=team）。 */
    var agents: List<AgentSummary> = emptyList()

    /** 最近一次拉到的云端专家/团队（云端页写入，会话页按 id 取名字/欢迎语）。 */
    var cloudAgents: List<AgentSummary> = emptyList()

    fun agentById(id: String): AgentSummary? =
        agents.firstOrNull { it.id == id } ?: cloudAgents.firstOrNull { it.id == id }

    override fun onCreate() {
        super.onCreate()
        // 最先装：越早崩（比如 Prefs 初始化）也能留下现场
        CrashLog.install(this)
        prefs = Prefs(this)
        api = Api(prefs)
        chat = ChatController(this, api, prefs, appScope)
    }
}

val Context.octopApp: OctopApp
    get() = applicationContext as OctopApp
