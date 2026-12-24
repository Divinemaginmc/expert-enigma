package com.wangzan101.vexia_zovex.assistant

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.wangzan101.vexia_zovex.cap.phone.PhoneServices

/**
 * Vexia Zovex 是不是安卓的Default数字助理(系统里的「助理」角色),和去哪里设。这个角色普通 App 不能自己申请,
 * 只能由User在系统Settings里选;Built-in helper(shell 身份)连着时可以替User一步设OK,和User在Settings里选是同一个System command。
 */
object AssistantRole {
    fun held(context: Context): Boolean = runCatching {
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }.getOrDefault(false)

    /**
     * 系统里选Default数字助理的那一页:先「辅助与Voice input」,None就「DefaultApply」,都NoneOpenSettings首页。
     * 各家把这一项放的Location不同,能Open哪一页就Open哪一页。
     */
    fun settingsIntent(context: Context): Intent = listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)
        .map { Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        .first { it.resolveActivity(context.packageManager) != null || it.action == Settings.ACTION_SETTINGS }

    fun command(packageName: String) = "cmd role add-role-holder ${RoleManager.ROLE_ASSISTANT} $packageName"

    /** 经Built-in helper设成Default数字助理;Back设OK了None。 */
    suspend fun setByShell(context: Context): Boolean {
        runCatching { PhoneServices.of(context).shellManager.commandRunner.exec(command(context.packageName)) }
        return held(context)
    }
}
