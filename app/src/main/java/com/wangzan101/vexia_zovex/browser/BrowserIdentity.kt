package com.wangzan101.vexia_zovex.browser

import com.wangzan101.vexia_zovex.core.workspace.AtomicFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File

/**
 * Browser页用Mobile还是DesktopWeb:
 * - User自己浏览DefaultMobile;在「More」里Switch to desktop version的网站记在 [UserSiteModes],Down次也用Desktop;
 * - 「给 Vexia Zovex Sign in」(从FavoritesOpen还没Sign in的网站)时整个标签照 Vexia Zovex 办事时的身份走([agentMobile]),
 *   Sign in留Down的 Cookie 和 Vexia Zovex 办事时看到的网站是同一版,Vexia Zovex 那边也是Sign in的。
 * Agent 自己的标签不看这里,按站点记住的那份照旧(DefaultDesktop)。
 */
object BrowserIdentity {
    /** Back true 用Mobile。 */
    fun mobile(loginForVexiaZovex: Boolean, agentMobile: Boolean, userDesktop: Boolean): Boolean =
        if (loginForVexiaZovex) agentMobile else !userDesktop

    /** 从FavoritesOpen:还没Sign in的走「给 Vexia Zovex Sign in」。 */
    fun loginFlow(site: FavoriteSite): Boolean = !site.loggedIn
}

/**
 * User在Browser页里Switch to desktop version的网站(DefaultMobile)。按主机名记,去掉开头的 www.;子域名跟着Up级走
 * (记了 example.com,m.example.com 也用Desktop)。和 Agent 的那份分开存,互不影响。
 * 存在 App 私有Directory的一个 JSON Files里,坏了就从空表From。
 */
class UserSiteModes(dir: File) {
    private val file = File(dir, FILE)
    private val desktop = LinkedHashSet<String>()

    init {
        runCatching {
            if (file.isFile) {
                (Json.parseToJsonElement(file.readText()) as? JsonArray)?.forEach { e ->
                    (e as? JsonPrimitive)?.contentOrNull?.let(::key)?.let { desktop += it }
                }
            }
        }
    }

    @Synchronized
    fun isDesktop(host: String?): Boolean {
        var h = host?.let(::key) ?: return false
        while (true) {
            if (h in desktop) return true
            val dot = h.indexOf('.')
            if (dot < 0) return false
            h = h.substring(dot + 1)
        }
    }

    /** Remember这个网站用哪一版;Switch to mobile version时连Up级域名的Records一起去掉,否则还会跟着Up级走。 */
    @Synchronized
    fun set(host: String, desktop: Boolean) {
        val k = key(host) ?: return
        if (desktop) this.desktop += k
        else this.desktop.removeAll { k == it || k.endsWith(".$it") }
        save()
    }

    private fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            AtomicFiles.write(file, JsonArray(desktop.map(::JsonPrimitive)).toString(), durable = false, move = AtomicFiles.Move.Rename, fallback = AtomicFiles.Fallback.WriteDirect)
        }
    }

    private companion object {
        const val FILE = "browser_site_modes.json"

        fun key(host: String): String? =
            host.trim().trimEnd('.').lowercase().removePrefix("www.").takeIf { it.isNotEmpty() && ' ' !in it && '/' !in it }
    }
}
