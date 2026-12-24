package com.wangzan101.vexia_zovex.cap.phonedata

import com.wangzan101.vexia_zovex.core.device.shell.BuiltinShellStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Built-in helper每次连Up(变成运行Medium),就经它把Phone data的Permissions一次补齐,Settings页写的「可以直接读」才是真的。
 * 平时用到某类Data时照旧先补再读([ShellBroker.ensure]),这里只是提前做完;补不Up的不管,原来经界面的路照样走。
 */
internal object PhoneDataAutoGrant {
    suspend fun watch(status: Flow<BuiltinShellStatus>, grant: suspend () -> Unit) {
        status.distinctUntilChanged().collect { s ->
            if (s == BuiltinShellStatus.Running) runCatching { grant() }
        }
    }
}
