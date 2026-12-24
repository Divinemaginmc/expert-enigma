package com.wangzan101.vexia_zovex.cap.phone.setup

import androidx.annotation.StringRes
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.device.VendorFamily
import com.wangzan101.vexia_zovex.device.DeviceProfiles

/**
 * 经调试Connection授Permissions", "Change系统SettingsError时附的一句「去哪里Change」。不少系统在「Developer options」里另有一个安全开关,
 * 关着(or开着)时 shell 身份授不了Permissions", "写不了Settings,or者重启后把授过的Permissions收回。
 * 按厂商族(Device档案 [DeviceProfiles.family])点名那个开关;认不出的给通用Notes。
 * 续加品牌:在 [hintFor] 里给那一族加一行,文案加到各Language的 strings_recovery.xml。
 */
object ShellGrantHints {
    @StringRes
    fun hintFor(family: VendorFamily = DeviceProfiles.family): Int =
        when (family) {
            // ColorOS / OxygenOS / realme UI:Developer options里的「禁止Permissions监控」
            VendorFamily.Oplus -> R.string.rec_hint_oplus
            // MIUI / HyperOS:Developer options里的「USB debugging(安全Settings)」
            VendorFamily.Xiaomi -> R.string.rec_hint_xiaomi
            else -> R.string.rec_hint_generic
        }
}
