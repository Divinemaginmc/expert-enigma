package com.wangzan101.vexia_zovex.cap.phone.skydive

import android.content.Context

/** Realtime操控里Recent在Virtual displayUpOpen过的 App(Package名,New的在前,最多 [MAX] 个),桌面页最Up面一行用它,None另要Permissions。 */
internal object SkydiveRecents {
    private const val PREFS = "skydive_recents"
    private const val KEY = "packages"
    const val MAX = 8

    fun list(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, " ").orEmpty().split(',').filter { it.isNotBlank() }

    @Synchronized
    fun add(context: Context, pkg: String) {
        val next = (listOf(pkg) + list(context).filter { it != pkg }).take(MAX)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString(",")).apply()
    }
}
