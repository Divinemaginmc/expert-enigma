package com.wangzan101.vexia_zovex.core.device

/**
 * This phone是什么:厂商", "型号", "系统Versions", "Supported的 ABI(按Preferences排序),都From系统公开的 Build 字段。
 * 反馈模板", "Diagnostics", "Compatibility self-check都从同一份取(app 一侧见 `DeviceProfiles.identity`)。
 */
data class DeviceIdentity(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdk: Int,
    val abis: List<String>,
) {
    /** 机型,见 [modelName]。 */
    val modelName: String get() = modelName(manufacturer, model)

    companion object {
        /** 机型:型号里已带厂商名时只写型号,否则写「厂商 型号」。 */
        fun modelName(manufacturer: String, model: String): String =
            if (model.startsWith(manufacturer, ignoreCase = true)) model.trim() else "$manufacturer $model".trim()
    }
}
