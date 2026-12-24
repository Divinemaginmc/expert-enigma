package com.wangzan101.vexia_zovex.cap.phone.setup

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellFix
import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import com.wangzan101.vexia_zovex.core.device.shell.PairingChannelHealth
import com.wangzan101.vexia_zovex.core.device.shell.PairingDiscovery
import com.wangzan101.vexia_zovex.core.device.shell.PhoneSetupFlow
import com.wangzan101.vexia_zovex.cap.phone.shell.SystemIntents
import com.wangzan101.vexia_zovex.setup.PairingCodeReceiver

/** PairingNotifications此刻该Show什么。 */
sealed interface PairingNotice {
    /**
     * 带Input框的「Enter pairing code」;[error] 是Up一次Failed的原因和怎么办,Input框照样留着。
     * [quiet] 为真时只放进Notifications栏", "不响不弹:还没找到Pairing窗口时先备OK(见 [of])。
     */
    data class EnterCode(val port: Int?, val error: String? = null, val quiet: Boolean = false) : PairingNotice
    data object Working : PairingNotice
    data object Done : PairingNotice
    /** Pairing后没能连Up:回 Vexia Zovex 看怎么处理。 */
    data class Problem(val title: String) : PairingNotice

    companion object {
        /**
         * 只在User正在Pairing的这段Time里用([PairingCoordinator] 开着时)。找到Pairing窗口才弹Input框;
         * 还在找时先在Notifications栏里静静放一个(Don’t sendPort,Pairing时再找):系统可能在切到系统Settings后冻结Background的 Vexia Zovex,
         * 等找到窗口再发就发不出去了,UserDown拉Notifications栏要能找到它;
         * Pairing阶段的Error(码不对", "过期", "窗口关了)留在Notifications里重填;要Pair again的Error(Pairing失效)找到Pairing窗口后也给Input框,
         * 和None障碍读码认的一样(PairingScreen.attempt),还在找时同样先静静备OK;别的Error请User回 Vexia Zovex。
         */
        fun of(status: BuiltinShellStatus, discovery: PairingDiscovery): PairingNotice? {
            val port = (discovery as? PairingDiscovery.Found)?.port
            return when (status) {
                BuiltinShellStatus.Running -> Done
                BuiltinShellStatus.Connecting -> Working
                is BuiltinShellStatus.Failed -> when {
                    status.reason.duringPairing -> EnterCode(port, PhoneSetupCopy.notifyRetry(status.reason))
                    status.fix == BuiltinShellFix.RePair && port != null -> EnterCode(port)
                    status.fix == BuiltinShellFix.RePair && discovery == PairingDiscovery.Searching -> EnterCode(null, quiet = true)
                    else -> Problem(PhoneSetupCopy.failure(status.reason).title)
                }
                BuiltinShellStatus.NotPaired, BuiltinShellStatus.WirelessDebuggingOff -> when (discovery) {
                    is PairingDiscovery.Found -> EnterCode(discovery.port)
                    PairingDiscovery.Searching -> EnterCode(null, quiet = true)
                    PairingDiscovery.Idle -> null
                }
            }
        }

        /** None障碍在读Pairing code时,填码Notifications晚这么久再弹,多半已经配Up了,不打扰。 */
        const val AUTO_READ_GRACE_MS = 5_000L
        /** 填码Notifications弹出后没人填,依次隔这么久再弹一次;最多 [MAX_REALERTS] 次,不刷屏。 */
        val REALERT_MS = listOf(8_000L, 20_000L, 40_000L)
        val MAX_REALERTS = REALERT_MS.size

        /** Send [notice] 前等多久。None障碍没开时找到Pairing窗口就弹,不等;静静备OK那个也不等(要赶在进程被冻结之前)。 */
        fun delayBefore(notice: PairingNotice, autoRead: Boolean): Long =
            if (notice is EnterCode && autoRead && !notice.quiet) AUTO_READ_GRACE_MS else 0L

        /** 已经再提醒过 [sent] 次,Down一次隔多久;null 表示不再提醒。 */
        fun realertAfter(notice: PairingNotice, sent: Int): Long? = if (notice is EnterCode && !notice.quiet) REALERT_MS.getOrNull(sent) else null

        /**
         * [PairingCoordinator] 跟着StatusUpdateNotifications时的一次计算:这时该Show哪条,Show完是否不再跟。
         * 填了码", "PairingNot started yet([submitted])时一律是「正在Pairing」,也不在这时Until(助手原本就在运行也一样,PairingFrom后Status还会变);
         * 「Pair again」时运行Medium的旧Status不算配OK([PhoneSetupFlow.effectiveStatus]),助手在运行", "又不在Pair again才Until。
         */
        fun follow(
            status: BuiltinShellStatus,
            discovery: PairingDiscovery,
            repairing: Boolean,
            submitted: Boolean,
        ): Pair<PairingNotice?, Boolean> =
            if (submitted) Working to false
            else of(PhoneSetupFlow.effectiveStatus(status, repairing), discovery) to (status == BuiltinShellStatus.Running && !repairing)
    }
}

/** 系统里已有的一个Pairing频道;[userSet] 是User自己Change过它的重要程度。 */
data class ChannelSnapshot(val id: String, val importance: Int, val userSet: Boolean)

/** Pairing频道怎么处理:[Create] New [id](High优先级);[Use] 用已有的 [id],[health] 是它Now的Look。 */
sealed interface ChannelPlan {
    val id: String
    val health: PairingChannelHealth

    data class Create(override val id: String) : ChannelPlan {
        override val health: PairingChannelHealth get() = PairingChannelHealth.Ready
    }

    data class Use(override val id: String, override val health: PairingChannelHealth) : ChannelPlan
}

/**
 * Pairing频道的Choose(纯函数,便于Test)。频道的重要程度建OK后 App Change不了:
 * 旧Versions建得不够High", "User也没动过,就New codeNew id 重建;User自己调Lowor关掉的不Change回去,交给Steer页Notes。
 */
object PairingChannel {
    /** 用过的频道 id,越往后越New;New装的直接用Last一个。 */
    val IDS = listOf("pairing_code", "pairing_alert")
    /** EarlierVersions的频道,见到就删,免得Settings里多一项。 */
    const val LEGACY = "pairing"

    fun plan(existing: List<ChannelSnapshot>): ChannelPlan {
        val current = existing.filter { it.id in IDS }.maxByOrNull { IDS.indexOf(it.id) }
            ?: return ChannelPlan.Create(IDS.last())
        val newer = IDS.getOrNull(IDS.indexOf(current.id) + 1)
        return when {
            current.importance == NotificationManager.IMPORTANCE_NONE -> ChannelPlan.Use(current.id, PairingChannelHealth.Off)
            current.importance >= NotificationManager.IMPORTANCE_HIGH -> ChannelPlan.Use(current.id, PairingChannelHealth.Ready)
            current.userSet -> ChannelPlan.Use(current.id, PairingChannelHealth.Lowered)
            newer != null -> ChannelPlan.Create(newer)
            else -> ChannelPlan.Use(current.id, PairingChannelHealth.Lowered)
        }
    }
}

/**
 * PairingNotifications:High优先级", "带Sound和振动(勿扰时Listen系统的),在系统Settings的Pairing窗口Up方弹出来;
 * Input框用 RemoteInput,UserNoneLeavePairing窗口。Input的码交给 [PairingCodeInput]。
 */
object PairingNotifier {
    const val KEY_CODE = "pairing_code"
    const val EXTRA_PORT = "pairing_port"
    private const val ID = 4401
    private const val DONE_TIMEOUT_MS = 8_000L
    /** 填码Notifications最多留这么久(和找Pairing窗口的时长一样),App 被杀了也不会一直挂着。 */
    private const val INPUT_TIMEOUT_MS = 10 * 60_000L
    private const val TAG = "VexiaZovexPairing"
    /**
     * 静静备OK填码Notifications单放一组", "只让组摘要出声:组里None摘要,它就不响不弹(minSdk 29 Up的Mute办法,
     * 和 AndroidX 的 setSilent 在旧系统Up的How-tos一样)。不另建Low优先级频道:有的系统把Low优先级Notifications折进「不重要的Notifications」,不OK找。
     */
    private const val QUIET_GROUP = "pairing_quiet"

    /** 确保有一个Pairing频道,Back要用的那个(Steer页据此Notes", "Open它的Settings页)。 */
    fun ensureChannel(context: Context): ChannelPlan {
        val nm = context.getSystemService(NotificationManager::class.java)
        val existing = PairingChannel.IDS.mapNotNull { id ->
            nm.getNotificationChannel(id)?.let { ChannelSnapshot(id, it.importance, it.hasUserSetImportance()) }
        }
        val plan = PairingChannel.plan(existing)
        if (plan is ChannelPlan.Create) {
            nm.createNotificationChannel(
                NotificationChannel(plan.id, PhoneSetupCopy.CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                    enableVibration(true)
                    setShowBadge(false)
                },
            )
        }
        (PairingChannel.IDS + PairingChannel.LEGACY).filter { it != plan.id }.forEach { id ->
            if (nm.getNotificationChannel(id) != null) nm.deleteNotificationChannel(id)
        }
        return plan
    }

    fun show(context: Context, notice: PairingNotice) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = ensureChannel(context).id
        val open = PendingIntent.getActivity(
            context, 0, Intent().setClassName(context, SystemIntents.MAIN_PAGE_CLASS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(open)
        when (notice) {
            is PairingNotice.EnterCode -> {
                val input = RemoteInput.Builder(KEY_CODE).setLabel(PhoneSetupCopy.NOTIFY_INPUT_LABEL).setAllowFreeFormInput(true).build()
                // RemoteInput 要往 Intent 里填结果,必须是可变的
                val reply = PendingIntent.getBroadcast(
                    context, 1,
                    Intent(context, PairingCodeReceiver::class.java).apply { notice.port?.let { putExtra(EXTRA_PORT, it) } },
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                val action = Notification.Action.Builder(null, PhoneSetupCopy.NOTIFY_ACTION, reply)
                    .addRemoteInput(input)
                    .setAllowGeneratedReplies(false)
                    .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                // 锁着屏也能直接填,不先要求解锁
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) action.setAuthenticationRequired(false)
                val text = notice.error ?: PhoneSetupCopy.NOTIFY_ENTER_TEXT
                b.setContentTitle(PhoneSetupCopy.NOTIFY_ENTER_TITLE)
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setOngoing(true)
                    // 每次发都要响铃", "弹出,Package括没人填时的再次提醒和填错后的Notes
                    .setOnlyAlertOnce(false)
                    .setTimeoutAfter(INPUT_TIMEOUT_MS)
                    .addAction(action.build())
                if (notice.port != null) b.setSubText(PhoneSetupCopy.NOTIFY_WINDOW_FOUND)
            }
            PairingNotice.Working -> b.setContentTitle(PhoneSetupCopy.NOTIFY_WORKING).setOngoing(true).setOnlyAlertOnce(true)
                .setProgress(0, 0, true)
            PairingNotice.Done -> b.setContentTitle(PhoneSetupCopy.NOTIFY_DONE_TITLE).setContentText(PhoneSetupCopy.NOTIFY_DONE_TEXT)
                .setAutoCancel(true).setOnlyAlertOnce(true).setTimeoutAfter(DONE_TIMEOUT_MS)
            is PairingNotice.Problem -> b.setContentTitle(notice.title).setContentText(PhoneSetupCopy.NOTIFY_PROBLEM_TEXT).setAutoCancel(true)
        }
        // 静静备OK那个:放进Notifications栏,不响不弹(High优先级频道Up也是,minSdk 29 None setSilent)
        if (notice is PairingNotice.EnterCode && notice.quiet) b.setOnlyAlertOnce(true).setGroup(QUIET_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        // 没Allow notifications时系统会丢掉它;Steer页在Pairing这一步先请UserAllow
        runCatching { nm.notify(ID, b.build()) }.onFailure { VexiaZovexLog.w(TAG, "pairing notification not posted", it) }
        // Send去了也可能不弹:总开关", "频道的重要程度都记一句(厂商另外的「悬浮Notifications」开关读不到)
        if (!nm.areNotificationsEnabled()) VexiaZovexLog.w(TAG, "notifications are off for Vexia Zovex; the pairing notice is dropped")
        else nm.getNotificationChannel(channel)?.let { if (it.importance < NotificationManager.IMPORTANCE_HIGH) Log.i(TAG, "pairing channel importance ${it.importance}; it won't pop up") }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}
