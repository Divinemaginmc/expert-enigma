package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.core.device.access.AppAccessState
import com.wangzan101.vexia_zovex.core.proactive.NoticeDecision
import com.wangzan101.vexia_zovex.core.proactive.NoticeFilter
import com.wangzan101.vexia_zovex.core.proactive.NoticeInbox
import com.wangzan101.vexia_zovex.core.proactive.NoticeRecord

/**
 * 「App access」那份Settings此刻的Look:[blocked] 是禁用了的Package名。
 * 「App access」读不出来时名单按空的算", "照常放行(与任务一致)。
 */
data class AppGate(val blocked: Set<String>) {
    companion object {
        /** 从「App access」存着的那份来。 */
        fun of(state: AppAccessState) = AppGate(state.blocked)
    }
}

/** 「App access」里禁用的 App 在主动Capabilities里的Look:不归纳;禁用之后,已经收Down的一并去掉。都在 ProactiveRuntime 那条串行协程Up调。 */
internal object BlockedApps {
    /** 这个 App 的NotificationsNow能不能读(Package名这一关,在读Content之前)。 */
    fun readable(pkg: String, allowed: Set<String>, gate: AppGate): Boolean =
        NoticeFilter.decidePackage(pkg, allowed, gate.blocked) == NoticeDecision.Keep

    /** 这条NotificationsNow收不收(清洗", "拆OK之后再过一遍)。 */
    fun admits(r: NoticeRecord, allowed: Set<String>, gate: AppGate): Boolean =
        NoticeFilter.decide(r, allowed, gate.blocked) == NoticeDecision.Keep

    /** 这个 App Now能不能归纳:勾选了", "没在「App access」里禁用", "不是 Vexia Zovex 自己。 */
    fun learnEligible(pkg: String, allowed: Set<String>, blocked: Set<String>): Boolean =
        pkg in allowed && pkg !in blocked && !NoticeFilter.isSelf(pkg)

    /**
     * 禁用的 App 变了([blocked] 是Now的整份):它们的Records从收件箱里去掉(判定结果", "提醒跟着收件箱走),
     * 正在发的判定请求是它们的就Cancel,待归纳的事件去掉", "正在发的归纳请求Cancel(归纳那边按 [learnEligible] 认),
     * 它们存着的Notifications原文和归纳出的句子也去掉。
     */
    fun purge(blocked: Set<String>, inbox: NoticeInbox, triage: TriageRunner, learn: LearnRunner) {
        inbox.removePackages { it !in blocked }
        triage.dropApps { it !in blocked }
        learn.forgetApps(blocked)
    }

    /** 「App access」变了([gate] 是Now的):按禁用的那份清一遍([purge]),再让判定重New看一遍——先清后看,禁用的不会又Send去。 */
    fun accessChanged(gate: AppGate, inbox: NoticeInbox, triage: TriageRunner, learn: LearnRunner) {
        purge(gate.blocked, inbox, triage, learn)
        triage.poke()
    }
}
