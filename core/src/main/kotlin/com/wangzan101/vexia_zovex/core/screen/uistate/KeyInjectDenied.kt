package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.prompt.Feedback

/**
 * 动作里有Press key被系统以缺注入PermissionsRefuse时(见 [com.wangzan101.vexia_zovex.core.device.shell.KeyInjection])Change写给Model的结果:
 * Error的Use成错误码 [REASON],Speak清是系统Refuse", "Retry没用;OK的(Use别的路做成了)附一句提醒。
 * [fix] 是给User的Change法(按厂商点名那个开关,本地化Text),原样附Up,Model转告User。
 */
object KeyInjectDenied {
    const val REASON = "key_inject_denied"

    fun annotate(r: ActionResult, fix: String?): ActionResult = when (r) {
        is ActionResult.Failed ->
            if (r.reason == "ref_expired") r
            else ActionResult.Failed(REASON, listOfNotNull(fix, r.hint).joinToString(" ").ifEmpty { null })
        is ActionResult.Ok -> r.copy(hint = listOfNotNull(r.hint, Feedback["key_inject_denied"], fix).joinToString(" "))
    }
}
