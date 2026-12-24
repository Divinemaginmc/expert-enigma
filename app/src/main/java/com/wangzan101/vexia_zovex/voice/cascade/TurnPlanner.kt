package com.wangzan101.vexia_zovex.voice.cascade

/**
 * Standard通话里Other partySpeak完一句,先问计划器要不要照事先准备OKSpeak(外拨人设Phone的选句,见 calls/persona/CallPlanner)。
 * 计划器只管Speak什么,Sound由 [CascadeVoiceSession] 出;准备OK句子Pass [bind] 交给会话先合成。
 */
interface TurnPlanner {
    /** 会话接Up时调一次:[prepare] 先合成一句;已经准备OK和之后准备OK句子都交给它。 */
    fun bind(prepare: (String) -> Unit)

    /** Other partySpeak完一句,决定怎么回。Error由会话当作 [PlannedTurn.Live] 处理。 */
    suspend fun turn(heard: String): PlannedTurn

    /** 我们Speak出口的一段话(Greeting", "选播的句子", "垫话加现Think的Reply),记进计划器的通话Records。 */
    fun said(text: String)

    /** 通话Until时由建它的一方调;之后的 [turn] 一律交给Model现Think。 */
    fun close()
}

sealed interface PlannedTurn {
    /** 不出声:Other party只是应了一声,orSpeak的话跟这通PhoneNone关。 */
    data object Quiet : PlannedTurn

    /** 直接Speak准备OK这句。 */
    data class Say(val text: String) : PlannedTurn

    /** 交给Model现Think;[filler] 不空时先垫这一句。 */
    data class Live(val filler: String) : PlannedTurn
}
