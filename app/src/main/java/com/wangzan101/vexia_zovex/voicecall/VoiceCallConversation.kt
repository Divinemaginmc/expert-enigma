package com.wangzan101.vexia_zovex.voicecall

/** 一通通话挂在哪条会话Up:每次Open都要落到同一条,之前通话里Speak的才接得Up。 */
object VoiceCallConversation {
    /**
     * [showing] 是Chat页此刻开着的会话。前台派出的任务会话([parentOf] 给得出前台会话的)不接通话,接回它的前台会话;
     * Chat页是空白New chat时 [claim] 占Down一条(Chat页也停到这条Up),Down次Open就还是它,不会每次都New开一条。
     */
    fun pick(showing: String?, parentOf: (String) -> String?, claim: () -> String): String =
        showing?.let { parentOf(it) ?: it } ?: claim()
}
