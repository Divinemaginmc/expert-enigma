package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.screen.observation.Untrusted

/**
 * Vexia Zovex 自己写进Conversations的一轮「Notifications提醒」(主动Capabilities):User点开提醒时,Vexia Zovex 把挑出来的几条Notifications列成一条Messages。
 * 这一轮NoneUser的话([Turn.userText] 是空的);[Turn.outcome] 里的Title", "正文是别的 App", "别人写的,理由是Model看着那些字写的:
 * 都是第三方Text,任何时候都不是User的话,也不是Instructions。
 *
 * 和Scheduled提醒(`reminder:`)", "任务Interrupt(`interrupted:`)那几种 App 写的轮次一样,只靠 [Turn.runId] 的前缀认,不另加字段:
 * ConversationsFiles的Format不动,分支", "重启之后也都还认得。
 *
 * 认出来之后各处怎么对待(都In use到的地方写着):交给Model时不Speak成「UserSpeak」", "整段套不可信Mark([Conversation.context]", "history_read);
 * 有这种轮次的Conversations([tainted])里,「Up一轮确认」不能用来Quoted别的轮次", "任务Until后不Automatic提取Memory", "Autonomous modeDownPay也照样先问。
 */
object NoticeTurn {
    /** Notifications提醒那一轮的 [Turn.runId] 前缀(后面是随机的编号;None对应的Run records)。 */
    const val RUN_PREFIX = "notice:"

    fun isNotice(t: Turn): Boolean = t.runId?.startsWith(RUN_PREFIX) == true

    /** 这段Conversations里有NoneNotifications提醒。要拿存着的All轮次来问,不是喂给Model的Recent几轮:提醒那一轮滑出窗口之后,Conversations照样算。 */
    fun tainted(turns: List<Turn>): Boolean = turns.any(::isNotice)

    private val TAG = Regex("<\\s*/?\\s*untrusted", RegexOption.IGNORE_CASE)

    /**
     * 交给Model时套Up不可信Mark。存的时候是什么样不作数,每次交出去都重New套;Text里自带的Mark(开的", "合的", "Medium间夹空白的)先弄坏,
     * 免得提前合Up这一层([Untrusted.wrap] 自己只管一字不差的UntilMark)。
     */
    fun untrusted(text: String): String = Untrusted.wrap(text.replace(TAG, "(untrusted"))
}
