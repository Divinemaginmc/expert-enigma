package com.wangzan101.vexia_zovex.proactive

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.miniapp.NoticeFeedDispatcher
import com.wangzan101.vexia_zovex.miniapp.NoticeFeedListener
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 主动Capabilities和Mini appsNotificationsData source共用的Notifications监Listen。组件Default是停用的,主动CapabilitiesOpen", "or开了Notifications类Data source时才启用
 * (见 [ListenerComponent];系统「Notification access」列表里才有 Vexia Zovex)。
 * 这里只把系统回调转给 [ProactiveRuntime];New到的Notifications先交一份给Mini apps的Data source分发(不看主动Capabilities开没开)。
 * 主动Capabilities关着", "它的运行时又还没建过时不为这些回调把它建起来(见 [runtimeOrNull])。
 */
class NoticeListenerService : NotificationListenerService() {
    private val app get() = application as VexiaZovexApp

    /** 主动Capabilities开着,or运行时已经建过(开过又关了)时给它;否则 null——这时它本来也什么都不读。 */
    private fun runtimeOrNull(): ProactiveRuntime? =
        if (app.proactiveCreated || FeatureFlags.get(app).proactive()) app.proactive else null

    override fun onListenerConnected() {
        current = this
        val runtime = runtimeOrNull()
        if (runtime != null) {
            runtime.onConnected(this)
            return
        }
        // None运行时:原来是它看到没在看守就请系统解绑;Now只剩NotificationsData source要不要连着这一条(要读登记,放到Background)
        app.appScope.launch(Dispatchers.IO) {
            if (current === this@NoticeListenerService && !NoticeFeedListener.keepBound(app)) unbindQuietly()
        }
    }

    override fun onListenerDisconnected() {
        if (current === this) current = null
        // 断开之后不能再调这个监Listen的任何方法;之后只能由 [ProactiveRuntime] 经静态的 requestRebind 请系统重绑
        runtimeOrNull()?.onDisconnected(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        // Mini apps的Data source:只入队", "在Background办,出什么错都吞掉,不耽误", "不挡Down面主动Capabilities那一份
        if (sbn != null) runCatching { NoticeFeedDispatcher.post(this, sbn) }
        if (sbn != null) runtimeOrNull()?.onPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        // User点开", "划掉", "Clear:已经看过了,从收件箱里去掉;App 自己撤回", "超时等不算
        if (sbn != null && reason in SEEN_REASONS) runtimeOrNull()?.onSeen(sbn.key, reason)
    }

    /** 请系统解绑;只在连着时有效,不在连着时Calls会抛异常,这里吞掉。Back请求有NoneSend去。 */
    fun unbindQuietly(): Boolean = runCatching { requestUnbind() }.isSuccess

    /**
     * Notifications栏里现有的Notifications;读不出来为 null——系统可能给 null,也可能抛异常(还没连Up", "刚断开)。
     * 读不出来和「Notifications栏是空的」要分开:前者这次补收等于没做,还得再试。
     */
    fun activeOrNull(): Array<StatusBarNotification>? = runCatching { activeNotifications }.getOrNull()

    /** 系统给这条Notifications排的重要程度(NotificationManager.IMPORTANCE_*);读不出来(还没连Up", "系统没给)为 null。 */
    fun importanceOf(key: String): Int? = runCatching {
        val ranking = Ranking()
        if (currentRanking.getRanking(key, ranking)) ranking.importance else null
    }.getOrNull()

    companion object {
        val SEEN_REASONS = setOf(REASON_CLICK, REASON_CANCEL, REASON_CANCEL_ALL)

        /**
         * 此刻连着的那一个(连Up时记", "断开时清)。主动Capabilities的运行时晚于连Up才建时从这里接过来;
         * Turn off Vexia Zovex 时None运行时也能经它请系统解绑。
         */
        @Volatile var current: NoticeListenerService? = null
            private set
    }
}
