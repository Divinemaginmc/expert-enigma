package com.wangzan101.vexia_zovex.core.safety.gate

/** 目标 App None法Restore到 Vexia Zovex 的屏幕,把原因交给Model。 */
class TargetAppRestoreFailed(val packageName: String, message: String) : Exception(message) {
    internal companion object { const val CODE = "target_app_restore_failed" }
}
