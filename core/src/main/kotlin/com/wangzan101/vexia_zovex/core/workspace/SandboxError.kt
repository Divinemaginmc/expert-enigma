package com.wangzan101.vexia_zovex.core.workspace

/** Sandbox实现报给Tools层的已知错误;[code] 原样成为Tools结果的 error(如 sandbox_network_isolation_unavailable)。 */
class SandboxError(val code: String, message: String, val recoverable: Boolean = false) : Exception(message)
