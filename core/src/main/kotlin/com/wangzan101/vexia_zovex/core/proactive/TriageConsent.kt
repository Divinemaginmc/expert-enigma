package com.wangzan101.vexia_zovex.core.proactive

import com.wangzan101.vexia_zovex.core.model.ChatModel

/** 判定实际会用的Providers和Model(Light model,NoneUse main model);[providerName] 只给界面Speak是哪一家。 */
data class TriageTarget(val providerId: String, val providerName: String, val model: String)

/**
 * Background的Model请求是哪一种。Reply有多长差得很远:判定", "归纳话题回的是几条短的Mark;分段", "当日", "周", "月归纳回的是
 * 十几句", "每句Up百字的话([long])。建Model时据此定ReplyUp限,不能一个Up限管所有的。
 */
enum class ProactiveCall(val long: Boolean) {
    Triage(false), Learn(false), Notes(true), Day(true), Span(true),
}

/** 建OKModel和它用的Providers", "Model:两样出自同一次读Configuring,发请求前就对着这个 [target] 查Approve。 */
class TargetedModel(val target: TriageTarget, val model: ChatModel)

/**
 * 这一次发给哪一家的哪个Model:Read notifications开着时就是Model页里选OK那个(不另外问)。请求Send时Remember,回来时对一Down,
 * Medium途Use了Modelor关了开关,这次的结果None。
 */
data class TriageConsent(val providerId: String, val model: String) {
    /** 有ModelReady就算数;NoneModel时不算。 */
    fun covers(target: TriageTarget?): Boolean = target != null

    /** Remember的是不是正OK这一家的这个Model(连不Up时Remember是谁连不Up,Use了就马Up再试)。 */
    fun isFor(target: TriageTarget?): Boolean = target != null && target.providerId == providerId && target.model == model

    companion object {
        fun of(target: TriageTarget) = TriageConsent(target.providerId, target.model)
    }
}

/** Background的Model请求(判定和归纳)Now能不能发。 */
enum class TriageGate {
    Off,
    /** 开着,但没配Model。 */
    NoModel,
    /** 开着,但还没Approve过(没配Model时Open的,配OK之后在页面Up确认)。 */
    NeedsConsent,
    Ready;

    companion object {
        fun of(on: Boolean, consent: TriageConsent?, target: TriageTarget?): TriageGate = when {
            !on -> Off
            target == null -> NoModel
            consent?.covers(target) != true -> NeedsConsent
            else -> Ready
        }
    }
}
