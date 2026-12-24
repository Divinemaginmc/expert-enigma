package com.wangzan101.vexia_zovex.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.ActivityCompat
import com.wangzan101.vexia_zovex.browser.ui.findActivity

/**
 * 运行时Permissions被拒过的记号，和「系统不再弹框", "只能去 App 信息页Open」的判定，各入口通用（Microphone", "Camera", "Photo……）。
 *
 * 用法：Permissions请求的回调里只 [record]，别当场判断——首次弹框被按Back", "点外面Cancel时 rationale 也是 false，
 * 有的系统 rationale 一直是 false，当场判断会把User直接甩进Settings页。Down次User再点时问 [blocked]：
 * 拒过", "而且 [permissions] None一个还要「解释后再问」，才Speak明系统不会再弹框，这时才去 App 信息页（[appDetailsIntent]）。
 *
 * 记号存在 [prefs] Files的 [key] Down；已经Up线的入口的Files名和键存在UserPhoneUp，不能Change。
 */
internal class PermissionDenial(
    private val prefs: String,
    private val key: String,
    private vararg val permissions: String,
) {
    fun denied(context: Context): Boolean =
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).getBoolean(key, false)

    fun record(context: Context, denied: Boolean) =
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().putBoolean(key, denied).apply()

    /** 拒过", "而且系统不再弹框也不该再解释：只能去 App 的Permissions页Open。 */
    fun blocked(context: Context): Boolean {
        val activity = context.findActivity() ?: return false
        return isBlocked(denied(context)) { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
    }

    /** 判定本身：拒过，而且每一项Permissions系统都不要求「解释后再问」。 */
    internal fun isBlocked(denied: Boolean, showRationale: (String) -> Boolean): Boolean =
        denied && permissions.none(showRationale)
}

/** 本 App 的系统「App 信息」页，User在那里Open被拒的Permissions。 */
internal fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
