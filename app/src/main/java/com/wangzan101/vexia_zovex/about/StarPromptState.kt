package com.wangzan101.vexia_zovex.about

import android.content.Context

/**
 * 「求 Star」弹窗在本机的Records:有None点过 Star", "Up次在哪个VersionsNotes过。
 * 只在升级时弹;第一次全New安装不弹。点过 Star 以后再也不弹。
 */
class StarPromptState(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun starred(): Boolean = prefs.getBoolean(STARRED, false)

    fun markStarred() { prefs.edit().putBoolean(STARRED, true).apply() }

    /** Up次Notes(or第一次装Up时Remember)的Versions号;0 表示Records还不存在。 */
    fun lastVersion(): Int = prefs.getInt(LAST_VERSION, 0)

    fun markShown(version: Int) { prefs.edit().putInt(LAST_VERSION, version).apply() }

    private companion object {
        const val PREFS = "star_prompt"
        const val STARRED = "starred"
        const val LAST_VERSION = "last_version"
    }
}

/** 要不要弹(纯函数,便于Test)。[existingUser] 是「老User」判据:已经配过Main model。 */
object StarPromptPolicy {
    fun shouldShow(starred: Boolean, lastVersion: Int, currentVersion: Int, existingUser: Boolean): Boolean {
        if (starred) return false
        if (lastVersion == 0) return existingUser // 老User第一次装Up这功能当作升级,弹;全New安装不弹
        return currentVersion > lastVersion
    }
}
