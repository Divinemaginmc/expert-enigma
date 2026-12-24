package com.wangzan101.vexia_zovex.cap.sandbox

import com.wangzan101.vexia_zovex.core.workspace.NioFdSys
import com.wangzan101.vexia_zovex.core.workspace.WorkspaceFileGate

/** JVM Test里的关口(按路径的近似;PhoneUp是 AndroidFdSys.gate)。 */
internal val JVM_GATE = WorkspaceFileGate(NioFdSys)
