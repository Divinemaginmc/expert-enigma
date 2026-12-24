package com.wangzan101.vexia_zovex.core.cap.web

import com.wangzan101.vexia_zovex.core.screen.uistate.PageDialog

/** 页面弹框的回话:Browser等着这一句才让页面接着跑。各实现只会被Calls一次。 */
interface DialogReply {
    /** Confirm;[text] 只有Input框弹框(prompt)用。 */
    fun accept(text: String?)
    fun dismiss()
}

sealed interface DialogAnswer {
    /** 此刻None等回话的弹框。 */
    data object NoDialog : DialogAnswer
    /** [textIgnored]:给了Text,但这个弹框不是Input框弹框,Text没用Up。 */
    data class Answered(val dialog: PageDialog, val accepted: Boolean, val textIgnored: Boolean) : DialogAnswer
}

/**
 * 一个标签Up等回话的页面弹框(alert", "confirm", "prompt", "Leave页面确认)。
 * 弹框出现时只Remember来,不替User点:标签在Background", "Model这一步没处理也一直挂着,Down次Reading the screen照样看得到,直到 [answer] or [close]。
 * Remember不占任何线程:Browser那边只是停住这个页面的Script,界面线程照常。
 * 同一时刻页面只会有一个弹框;万一又来一个(别的框架),旧的按Cancel回掉,只留New的。线程安全。
 */
class PageDialogs {
    private var pending: Pair<PageDialog, DialogReply>? = null

    /** 此刻等回话的弹框;None为 null。 */
    val current: PageDialog? @Synchronized get() = pending?.first

    fun open(dialog: PageDialog, reply: DialogReply) {
        val old = synchronized(this) { pending.also { pending = dialog to reply } }
        old?.second?.dismiss()
    }

    /** 回话并清掉;None等回话的弹框时什么都不做。 */
    fun answer(accept: Boolean, text: String?): DialogAnswer {
        val (dialog, reply) = synchronized(this) { pending.also { pending = null } } ?: return DialogAnswer.NoDialog
        val prompt = dialog.kind == PageDialog.PROMPT
        if (!accept) reply.dismiss()
        else reply.accept(if (prompt) text ?: dialog.defaultText.orEmpty() else null)
        return DialogAnswer.Answered(dialog, accept, textIgnored = text != null && (!prompt || !accept))
    }

    /** 标签关掉", "页面Use走时:按Cancel回掉,免得页面一直停着。 */
    fun close() {
        val old = synchronized(this) { pending.also { pending = null } }
        old?.second?.dismiss()
    }
}
