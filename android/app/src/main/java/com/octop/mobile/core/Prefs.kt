package com.octop.mobile.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** 网络模式：自动 = 先探内网再探外网；内网/外网 = 手动钉死。 */
enum class NetMode(val label: String) {
    AUTO("自动"),
    LAN("内网"),
    WAN("外网"),
}

/** 思考过程展示方式：折叠（默认）/ 默认展开 / 不显示。 */
enum class ThinkMode(val label: String) {
    FOLDED("折叠"),
    EXPANDED("展开"),
    HIDDEN("不显示"),
}

/** 外观：跟随系统（默认）/ 浅色 / 深色。 */
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

class Prefs(context: Context) {
    private val app = context.applicationContext
    private val plain: SharedPreferences =
        app.getSharedPreferences("octop_prefs", Context.MODE_PRIVATE)

    // token 进 Keystore 加密存储；Keystore 异常时（换机恢复、系统 bug）退回普通存储——
    // 宁可降级，也不能让 App 起不来。
    private val secure: SharedPreferences = try {
        val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            app,
            "octop_secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (t: Throwable) {
        app.getSharedPreferences("octop_secure_fallback", Context.MODE_PRIVATE)
    }

    var lanUrl: String
        get() = plain.getString("lan_url", DEFAULT_LAN_URL) ?: DEFAULT_LAN_URL
        set(v) = plain.edit().putString("lan_url", clean(v)).apply()

    var wanUrl: String
        get() = plain.getString("wan_url", "") ?: ""
        set(v) = plain.edit().putString("wan_url", clean(v)).apply()

    var netMode: NetMode
        get() = runCatching {
            NetMode.valueOf(plain.getString("net_mode", "AUTO") ?: "AUTO")
        }.getOrDefault(NetMode.AUTO)
        set(v) = plain.edit().putString("net_mode", v.name).apply()

    /** AUTO 模式最近一次探活的地址（记住，下次先试它） */
    var lastGoodBase: String
        get() = plain.getString("last_good_base", "") ?: ""
        set(v) = plain.edit().putString("last_good_base", v).apply()

    /** 当前生效的基础地址。AUTO 先用记住的地址，没记住就退回内网。 */
    fun activeBase(): String = when (netMode) {
        NetMode.LAN -> lanUrl
        NetMode.WAN -> wanUrl.ifBlank { lanUrl }
        NetMode.AUTO -> lastGoodBase.ifBlank { lanUrl }
    }

    // 读也兜住：换机恢复/系统升级后 Keystore 里的密文解不开会抛异常，
    // 不能因为读 token 崩在启动路径上——抛了就按「未登录」处理。
    var token: String
        get() = runCatching { secure.getString("token", "") ?: "" }.getOrDefault("")
        set(v) {
            runCatching { secure.edit().putString("token", v).apply() }
        }

    var username: String
        get() = plain.getString("username", "") ?: ""
        set(v) = plain.edit().putString("username", v).apply()

    var displayName: String
        get() = plain.getString("display_name", "") ?: ""
        set(v) = plain.edit().putString("display_name", v).apply()

    /** 后台保持连接（前台服务）。默认开。 */
    var keepAlive: Boolean
        get() = plain.getBoolean("keep_alive", true)
        set(v) = plain.edit().putBoolean("keep_alive", v).apply()

    /** 思考过程展示方式。默认折叠。 */
    var thinkMode: ThinkMode
        get() = runCatching {
            ThinkMode.valueOf(plain.getString("think_mode", "FOLDED") ?: "FOLDED")
        }.getOrDefault(ThinkMode.FOLDED)
        set(v) = plain.edit().putString("think_mode", v.name).apply()

    /** 外观（深/浅色）。默认跟随系统。 */
    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(plain.getString("theme_mode", "SYSTEM") ?: "SYSTEM")
        }.getOrDefault(ThemeMode.SYSTEM)
        set(v) = plain.edit().putString("theme_mode", v.name).apply()

    val isLoggedIn: Boolean get() = token.isNotBlank()

    fun logout() {
        token = ""
        lastGoodBase = ""
    }

    /**
     * 地址归一化：去空白/尾斜杠；**没写协议就按主机补**——
     * 内网私有地址补 http://（192.168.1.10:8089），其它补 https://（octop.example.com:8443）。
     * 不补的话 OkHttp 会抛 "Expected URL scheme 'http' or 'https'"，
     * 用户看到的是一句莫名其妙的英文报错。
     */
    private fun clean(url: String): String = normalize(url)

    companion object {
        /** 首选项默认值：示例地址，用户按自己的服务器改（别写死真实地址）。 */
        const val DEFAULT_LAN_URL = "http://192.168.1.10:8089"

        /** 公开给「测试连接」用：输入框里的原始文本还没走 setter，probe 前也要归一化。 */
        fun normalize(url: String): String {
            val u = url.trim().trimEnd('/')
            if (u.isEmpty()) return ""
            if (u.startsWith("http://", true) || u.startsWith("https://", true)) return u
            val host = u.substringBefore('/').substringBefore(':')
            val isPrivate = host == "localhost" || host.startsWith("127.") || host.startsWith("192.168.") ||
                host.startsWith("10.") || (host.startsWith("172.") && host.split('.').getOrNull(1)?.toIntOrNull()
                ?.let { it in 16..31 } == true)
            return (if (isPrivate) "http://" else "https://") + u
        }
    }
}
