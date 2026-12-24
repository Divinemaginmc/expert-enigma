package com.wangzan101.vexia_zovex.cap.phone.shell

import com.wangzan101.vexia_zovex.core.device.shell.HelperLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import com.wangzan101.vexia_zovex.shell.IVexiaZovexShell

/**
 * Built-in helper的Connection。助手进程常驻,不跟着解绑Until:解绑时让它撤掉这次的Change动([IVexiaZovexShell.releaseAll]),
 * 效果与ServerUntil相同;再绑Scheduled直接用手里的 Binder。None助手时请看门狗起一个。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BuiltinShellConnection(hub: HelperHub, need: () -> Unit) : ShellBinding {
    // 单线程:Undo和Down一次发布按先后执行;Undo是同步 binder Calls,不放主线程
    private val link = HelperLink(
        hub.shell,
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1)),
        release = { it.releaseAll() },
        need = need,
    )

    override val shell: StateFlow<IVexiaZovexShell?> get() = link.shell
    override val dropped: StateFlow<Boolean> get() = link.dropped
    override fun bind() = link.bind()
    override fun unbind() = link.unbind()
    override fun reconnect() = link.reconnect()
}
