package com.wangzan101.vexia_zovex.cap.phone.shell

import kotlinx.coroutines.flow.StateFlow
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell

/** 到 shell 身份Server的一条Connection;[SharedShell] 按Quoted计数绑定/解绑,Calls方只看这几样。 */
interface ShellBinding {
    /** 绑定期间连着时是Server的API type,否则为 null。 */
    val shell: StateFlow<IVexiaZovexShell?>

    /** 连Up过", "仍需要,但Now断了。重New连Upor解绑后复位。 */
    val dropped: StateFlow<Boolean>

    fun bind()

    /** 解绑后不留DownVirtual display", "Mute和ClipboardChange动。 */
    fun unbind()

    /** 「Reconnect」:断开后没能Automatic连回时手动Try again。 */
    fun reconnect()
}
