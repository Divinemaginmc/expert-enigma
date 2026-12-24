package com.wangzan101.vexia_zovex.cap.phone.setup

import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import com.wangzan101.vexia_zovex.core.device.VendorFamily
import com.wangzan101.vexia_zovex.core.device.shell.WirelessDebuggingAvailability
import com.wangzan101.vexia_zovex.device.DeviceProfiles

/**
 * Steer要看的系统开关,以及跳到对应Settings页的 Intent。
 * 「USB debugging」「Wireless debugging」None公开的跳转入口:进Developer options,并按原版Settings的How-tosHigh亮那一行;不认这个参数的Phone就停在Developer options顶部。
 */
object DeveloperSettings {
    /** 原版的全局Settings项;未公开常量,按Name读。 */
    const val ADB_WIFI_ENABLED = "adb_wifi_enabled"
    /** 原版Developer options里「Wireless debugging」一行的 key,用来High亮。 */
    private const val WIRELESS_DEBUGGING_KEY = "toggle_adb_wireless"
    /** 原版Developer options里「USB debugging」一行的 key。 */
    private const val USB_DEBUGGING_KEY = "enable_adb"
    private const val EXTRA_FRAGMENT_ARG_KEY = ":settings:fragment_args_key"
    private const val EXTRA_SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"

    val developerOptionsUri: Uri = Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED)
    val wirelessDebuggingUri: Uri = Settings.Global.getUriFor(ADB_WIFI_ENABLED)
    val usbDebuggingUri: Uri = Settings.Global.getUriFor(Settings.Global.ADB_ENABLED)

    fun developerOptions(cr: ContentResolver): Boolean =
        Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    /** 没写过这一项(从没开过)按关着算;读不准的Phone由Steer页的「我已经Open了」兜底。 */
    fun wirelessDebugging(cr: ContentResolver): Boolean = Settings.Global.getInt(cr, ADB_WIFI_ENABLED, 0) == 1

    /**
     * 系统里NoneWireless debugging这一项。原版(安卓 11 起)开机时总会把这项Settings按CurrentStatus写成 0 or 1,所以开着关着都读得到;
     * 一直None这一项,Speak明系统没带Wireless debugging。华为 EMUI/HarmonyOS 保留了这一项,却把Developer options里的入口和确认框一起删掉
     * (写 1 会被系统拨回 0,logcat 里是 AdbDebuggingManager 找不到 WifiDebuggingActivity),关着时同样按None算;
     * 已经开着时照常当有。读的时候Error(系统不让读)不DownConclusion,按有算。
     */
    fun wirelessDebuggingMissing(cr: ContentResolver): Boolean = runCatching {
        WirelessDebuggingAvailability.missing(
            Settings.Global.getString(cr, ADB_WIFI_ENABLED),
            vendorRemovesIt = DeviceProfiles.family == VendorFamily.Huawei,
        )
    }.getOrDefault(false)

    /**
     * 系统里打不开「Developer options」页:Skipped去的 Intent None页面接(有的RuntimeDon’t send安卓的系统Settings)。
     * 问不到(系统不让问)不DownConclusion,按有算。
     */
    fun developerOptionsPageMissing(pm: PackageManager): Boolean =
        runCatching { pm.resolveActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), 0) == null }.getOrDefault(false)

    /**
     * 把Wireless debugging开关写成Open(要有修Change系统Settings的Grant)。写入被拒(抛异常orBack false)Back false;
     * 写进去之后系统还可能马Up拨回去(见 [com.wangzan101.vexia_zovex.core.device.shell.WirelessDebuggingAutoOn]),由Calls方再读。
     */
    fun turnOnWirelessDebugging(cr: ContentResolver): Boolean = runCatching { writeWirelessDebuggingOn(cr) }.getOrDefault(false)

    /** 同 [turnOnWirelessDebugging],只是写入被拒时把异常抛出来,OK把系统给的原因带到界面Up。 */
    fun writeWirelessDebuggingOn(cr: ContentResolver): Boolean = Settings.Global.putInt(cr, ADB_WIFI_ENABLED, 1)

    fun usbDebugging(cr: ContentResolver): Boolean = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1

    /** 「关于Phone」,Versions号在这里(有的Phone在它Down面的「软件信息」里)。 */
    fun aboutPhone(): List<Intent> = listOf(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), Intent(Settings.ACTION_SETTINGS))

    fun developerOptionsPage(): List<Intent> = listOf(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Intent(Settings.ACTION_SETTINGS))

    fun usbDebuggingPage(): List<Intent> = highlighted(USB_DEBUGGING_KEY)

    fun wirelessDebuggingPage(): List<Intent> = highlighted(WIRELESS_DEBUGGING_KEY)

    private fun highlighted(key: String): List<Intent> {
        val highlight = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(EXTRA_FRAGMENT_ARG_KEY, key)
            .putExtra(EXTRA_SHOW_FRAGMENT_ARGS, Bundle().apply { putString(EXTRA_FRAGMENT_ARG_KEY, key) })
        return listOf(highlight) + developerOptionsPage()
    }

    fun wifiPage(): List<Intent> = listOf(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
}
