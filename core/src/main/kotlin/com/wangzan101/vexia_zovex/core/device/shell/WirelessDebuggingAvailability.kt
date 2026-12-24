package com.wangzan101.vexia_zovex.core.device.shell

/**
 * 系统里有NoneWireless debugging这一项。
 *
 * 原版(安卓 11 起)开机时会把 `adb_wifi_enabled` 按CurrentStatus写成 0 or 1,所以开着关着都读得到;一直None这一项,
 * Speak明系统没带Wireless debugging。华为 EMUI/HarmonyOS 保留了这一项,却把Developer options里的入口和「Allow在此网络UpUseWireless debugging」
 * 的确认框一起删掉:写 1 会被系统拨回 0,界面Up也None处可开。关着时同样按None算;已经开着(以前Allow过这个网络)
 * 就照常当有,免得把还能用的Connection判没。
 */
object WirelessDebuggingAvailability {
    fun missing(settingValue: String?, vendorRemovesIt: Boolean): Boolean =
        settingValue == null || (settingValue != "1" && vendorRemovesIt)
}
