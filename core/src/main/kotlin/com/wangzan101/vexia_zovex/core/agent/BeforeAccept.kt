package com.wangzan101.vexia_zovex.core.agent

/**
 * 一段Don’t sendCalls的Reply被当作最终Answer收Down之前的那一刻(接缝):外部在这里还能插一句,例如任务RunningUser又发来的话。
 * [Accept] 照常收Down(再去核对);[Continue] 不收,把 [note] 作为一条提醒交给Model,任务接着做。
 */
sealed interface BeforeAccept {
    data object Accept : BeforeAccept
    data class Continue(val note: String) : BeforeAccept
}
