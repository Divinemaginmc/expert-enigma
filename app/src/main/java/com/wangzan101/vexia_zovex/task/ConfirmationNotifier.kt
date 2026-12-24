package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.core.model.takeWhole
import com.wangzan101.vexia_zovex.core.cap.phonedata.PHONE_DATA
import com.wangzan101.vexia_zovex.core.cap.root.ROOT_CONFIRM_APP
import com.wangzan101.vexia_zovex.i18n.tr
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.task.alertQuietly
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import com.wangzan101.vexia_zovex.core.tool.PACKAGE_NAME_RE

/**
 * 确认卡片和NotificationsUp的Text。字段都是Model写的:只当Plain text用(不解析任何Mark);
 * Use行", "行分隔符压成空格,去掉控制字符", "零宽字符和Text方向控制符;
 * 字段里的「·」和冒号Use成别的符号,拼不出假的「· 金额:」一类字段。
 */
object ConfirmationCopy {
    /** Collapse时那一行里ContentShow的字数。 */
    const val CONTENT_MAX = 60
    /** Expand的卡片和Notifications里Content最多Show的字数(和申报时的Up限一致)。 */
    const val DETAIL_MAX = 200
    /** 确认卡片Up的Speak明:只有花钱的ActionsNeeded your OK,每次Approve just this once。 */
    val NOTE: String get() = tr(R.string.confirm_note)

    fun actionLabel(action: IrrevAction): String = when (action) {
        IrrevAction.send -> tr(R.string.chat_send)
        IrrevAction.pay -> tr(R.string.confirm_pay)
        IrrevAction.delete -> tr(R.string.confirm_delete)
        IrrevAction.order -> tr(R.string.confirm_order)
        IrrevAction.submit -> tr(R.string.confirm_submit)
        IrrevAction.other -> tr(R.string.confirm_other)
    }

    /** Root command不在哪个 App 里:卡片TitleSpeak是 Root command,「在哪里」Speak整部Phone,命令整条Show(会Change动东西的才问)。 */
    private fun root(r: ConfirmationRequest) = r.app == ROOT_CONFIRM_APP

    fun title(r: ConfirmationRequest) = tr(R.string.confirm_title, if (root(r)) tr(R.string.confirm_root) else actionLabel(r.action))

    /** Collapse的一行:「在 <App 名> · 对象:<对谁> · Content:<前 60 字> · 金额:<多少>」;空的字段不写。 */
    fun body(r: ConfirmationRequest, appName: String): String = fields(r, appName, CONTENT_MAX).joinToString(" · ")

    /** Expand的卡片和NotificationsLarge字:一行一个字段,ContentShow完整(最多 200 字)。 */
    fun detail(r: ConfirmationRequest, appName: String): String = fields(r, appName, if (root(r)) Int.MAX_VALUE else DETAIL_MAX).joinToString("\n")

    /** 任务板给前台看的确认Speak明。Tools自己申报时 app 是Capabilities编号,不当作Apply名。 */
    fun deskPrompt(r: ConfirmationRequest, appLabel: (String) -> String): String {
        if (r.app == "vexia_zovex:$PHONE_DATA") {
            // PhoneDataWrite 的对象是「app Actions Package名」。
            val parts = r.target.split(' ', limit = 4)
            val pkg = parts.getOrNull(2)?.takeIf(PACKAGE_NAME_RE::matches)
            if (parts.first() == "app" && pkg != null) {
                val name = plain(appLabel(pkg))
                when (parts[1]) {
                    "clear_data" -> return tr(R.string.confirm_clear_app_data, name)
                    "uninstall" -> return tr(R.string.confirm_uninstall_app, name)
                }
            }
        }
        val name = r.app.takeIf(PACKAGE_NAME_RE::matches)?.let(appLabel)?.takeUnless { it == r.app }
        return (listOf(title(r)) + fields(r, name, DETAIL_MAX)).joinToString(" · ")
    }

    private fun fields(r: ConfirmationRequest, appName: String?, contentMax: Int): List<String> {
        val content = plain(r.content).let { if (it.length > contentMax) it.takeWhole(contentMax) + "…" else it }
        // Tools自己申报时 app 可能是Capabilities编号(`vexia_zovex:gallery` 这类,见 [deskPrompt]),不是Apply名:appLabel 读不到Show名时原样给回来,这一项不写
        val app = if (root(r)) tr(R.string.confirm_root_where) else appName?.takeUnless { CAPABILITY_ID.containsMatchIn(it) }?.let(::plain)
        return listOfNotNull(
            app?.let { tr(R.string.confirm_in_app, it) },
            plain(r.target).takeIf { it.isNotEmpty() }?.let { tr(R.string.confirm_target, it) },
            content.takeIf { it.isNotEmpty() }?.let { tr(R.string.confirm_content, it) },
            r.amount?.let(::plain)?.takeIf { it.isNotEmpty() }?.let { tr(R.string.payment_amount, it) },
        )
    }

    private val INVISIBLE = Regex("[\\u061C\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2069\\uFEFF]")
    private val SPACES = Regex("[\\s\\u2028\\u2029\\u0085\\u00A0\\u3000]+")
    /** Tools申报的Capabilities编号(`vexia_zovex:gallery`", "`vexia_zovex:phonedata` 这类):不是Apply名。 */
    private val CAPABILITY_ID = Regex("^vexia_zovex:")

    private fun plain(s: String) = s.replace(INVISIBLE, " ").replace(SPACES, " ")
        .filterNot { Character.isISOControl(it) }
        .replace('·', '/').replace(':', '∶').replace('：', '∶')
        .trim()
}

/** 确认关卡的醒目Notifications:和接管同一个High优先级频道,按钮「Approve」「Decline」。 */
object ConfirmationNotifier {
    /** Notifications按钮和卡片按钮带Up它,Server据此丢掉点在旧Notifications", "旧卡片Up的Answer。 */
    const val EXTRA_REQUEST = "confirmation_request"

    /** App 的Show名;读不到(没装", "Package不可见)时用Package名。 */
    fun appLabel(context: Context, packageName: String): String = if (packageName == ROOT_CONFIRM_APP) tr(R.string.confirm_root_where) else try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString().ifBlank { packageName }
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    /** 每次申报一个编号:循环每次申报都New一个WaitStatus,同一进程里的Server和界面拿到的是同一个对象。 */
    fun requestKey(state: TaskState.WaitingConfirmation): Int = System.identityHashCode(state)

    /** 按钮 Intent 的 data:每次申报", "每个按钮各不相同,系统不会把旧NotificationsUp的按钮Use成New申报的。 */
    fun intentData(key: Int, approve: Boolean, forTask: Boolean = false) =
        "vexia_zovex-confirm://request/$key/" + if (!approve) "decline" else if (forTask) "approve-task" else "approve"

    fun build(
        context: Context, channel: String, state: TaskState.WaitingConfirmation, service: Class<*>, approveAction: String, declineAction: String,
        contentIntent: PendingIntent,
        /** 几个任务同时等确认时各用一段请求码,按钮再带Up [runExtra] 标明是哪个任务的。 */
        codeOffset: Int = 0,
        runExtra: Pair<String, String>? = null,
        /** 照发但不响", "不弹横幅(Floating capsule正在Show时),见 [alertQuietly]。 */
        quiet: Boolean = false,
        /** 给了而且这次确认能选「这次任务内同类都Allow」([TaskState.WaitingConfirmation.taskWide])时多一个按钮。 */
        approveTaskAction: String? = null,
    ): Notification {
        val r = state.request
        val key = requestKey(state)
        val app = appLabel(context, r.app)
        fun button(title: Int, action: String, approve: Boolean, code: Int, forTask: Boolean = false): Notification.Action {
            val pi = PendingIntent.getService(
                context, code + codeOffset,
                Intent(context, service).setAction(action).setData(Uri.parse(intentData(key, approve, forTask))).putExtra(EXTRA_REQUEST, key)
                    .apply { runExtra?.let { (k, v) -> putExtra(k, v) } },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
            )
            return Notification.Action.Builder(null, context.getString(title), pi).apply {
                // 锁屏Up点「Approve」要先解锁
                if (approve && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAuthenticationRequired(true)
            }.build()
        }
        // 锁屏Up只露出要Approve哪一类Actions,对象和Content解锁后才看得到
        val public = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ConfirmationCopy.title(r))
            .setContentText(context.getString(R.string.confirmation_locked_hint))
            .build()
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ConfirmationCopy.title(r))
            .setContentText(ConfirmationCopy.body(r, app))
            .setStyle(Notification.BigTextStyle().bigText(ConfirmationCopy.detail(r, app)))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .addAction(button(R.string.action_approve, approveAction, true, 20))
            .apply { if (state.taskWide && approveTaskAction != null) addAction(button(R.string.confirm_allow_task, approveTaskAction, true, 22, forTask = true)) }
            .addAction(button(R.string.action_decline, declineAction, false, 21))
            .apply { if (quiet) alertQuietly() }
            .build()
    }
}
