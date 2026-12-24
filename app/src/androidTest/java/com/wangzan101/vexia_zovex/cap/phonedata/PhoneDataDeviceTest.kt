package com.wangzan101.vexia_zovex.cap.phonedata

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.cap.phone.a11y.DeviceSupport
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.long
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phone data直读直写", "录系统Sound", "接手User屏Up的 App:在真机Up过一遍(需要Built-in helper)。
 * 读的每一类要么读到,要么如实报缺什么;写只做Clipboard这种能还原的。
 */
@RunWith(AndroidJUnit4::class)
class PhoneDataDeviceTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as VexiaZovexApp
    private fun args(vararg p: Pair<String, Any>) = JsonObject(p.associate { (k, v) -> k to if (v is Number) JsonPrimitive(v) else JsonPrimitive(v.toString()) })
    private fun JsonObject.ok() = this["ok"]?.jsonPrimitive?.content == "true"

    @Test fun grantsAndReadsEveryKind() = runBlocking<Unit> {
        DeviceSupport.shell()
        val missing = app.phoneData.grantAll()
        Log.i(TAG, "grant missing=$missing status=${app.phoneData.status()}")
        val kinds = listOf(
            "sms" to args("limit" to 3), "call_log" to args("limit" to 3), "contacts" to args("limit" to 3),
            "calendar" to args("limit" to 3), "health" to args("type" to "steps"), "media" to args("limit" to 3),
            "clipboard" to args(), "device_status" to args(), "location" to args(), "app_usage" to args("limit" to 3),
            "app_storage" to args("limit" to 3),
            "apps" to args("query" to "settings"), "system_setting" to args("target" to "screen_brightness"),
            "notifications" to args("limit" to 3),
        )
        val failed = mutableListOf<String>()
        for ((kind, a) in kinds) {
            val r = app.phoneData.read(kind, a)
            Log.i(TAG, "read $kind -> ${r.toString().take(600)}")
            if (!r.ok()) failed += "$kind:${r["error"]}"
        }
        Log.i(TAG, "read failures=$failed")
        // 这几类在授完权后必须读得到
        for (k in listOf("device_status", "apps", "system_setting", "clipboard")) assertTrue("$k failed: $failed", failed.none { it.startsWith("$k:") })
    }

    @Test fun appStorageReadsAndRanksInstalledPackages() = runBlocking<Unit> {
        DeviceSupport.shell()

        val result = app.phoneData.read("app_storage", args("limit" to 500))
        Log.i(TAG, "app_storage -> ${result.toString().take(2000)}")
        assertTrue(result.toString(), result.ok())

        val rows = result["apps"]?.jsonArray.orEmpty().map { it.jsonObject }
        assertTrue("expected installed package storage rows", rows.isNotEmpty())
        assertTrue("expected Vexia Zovex in the current-user package scan", rows.any {
            it["package"]?.jsonPrimitive?.content == app.packageName
        })
        assertTrue("results must be ranked by total bytes", rows.zipWithNext().all { (a, b) ->
            a["total_bytes"]!!.jsonPrimitive.long >= b["total_bytes"]!!.jsonPrimitive.long
        })
    }

    /**
     * 读已装Apply的Permissions被收回后照样补Up再读到,不把只有 Vexia Zovex 一项的列表当结果。
     * 收回运行时Permissions会杀掉 App 进程,所以「ReadApply列表」这类厂商Permissions要在跑Test前由Computer收回:
     * `adb shell pm revoke <Package名> com.android.permission.GET_INSTALLED_APPS`(系统None这项Permissions时Skipped这一步);
     * 「Use情况访问」在Test里先读一次(Remember设过了)再关掉,看Retry时会不会再设。
     */
    @Test fun appListReadsRecoverAfterPermissionsAreRevoked() = runBlocking<Unit> {
        DeviceSupport.shell()
        val pm = app.packageManager
        val pkg = app.packageName
        val vendor = runCatching { pm.getPermissionInfo(GET_INSTALLED_APPS, 0) }.isSuccess
        val vendorGranted = app.checkSelfPermission(GET_INSTALLED_APPS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val launcher = pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }.distinct()
        Log.i(TAG, "before: vendorPermission=$vendor granted=$vendorGranted installed=${pm.getInstalledApplications(0).size} launcher=${launcher.size}")

        assertTrue(app.phoneData.read("app_usage", args("limit" to 1)).ok())
        DeviceSupport.sh("appops set --user ${android.os.Process.myUid() / 100_000} $pkg GET_USAGE_STATS ignore")

        for (kind in listOf("app_storage", "apps")) {
            val r = app.phoneData.read(kind, args("limit" to 500, "type" to "all"))
            Log.i(TAG, "$kind after revoke -> ${r.toString().take(600)}")
            assertTrue(r.toString(), r.ok())
            val others = r["apps"]?.jsonArray.orEmpty().count { it.jsonObject["package"]?.jsonPrimitive?.content != pkg }
            assertTrue("$kind must list apps other than Vexia Zovex: $r", others > 0)
        }
        if (vendor) assertTrue("vendor app-list permission granted again", app.checkSelfPermission(GET_INSTALLED_APPS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    @Test fun clipboardRoundTrip() = runBlocking<Unit> {
        DeviceSupport.shell()
        val before = app.phoneData.read("clipboard", args())
        val w = app.phoneData.write("clipboard", args("value" to "vexia_zovex-device-test"))
        Log.i(TAG, "clipboard write -> $w")
        assertTrue(w.toString(), w.ok())
        val r = app.phoneData.read("clipboard", args())
        assertTrue(r.toString(), r.toString().contains("vexia_zovex-device-test"))
        Log.i(TAG, "clipboard before=$before")
    }

    @Test fun recordsSystemAudio() = runBlocking<Unit> {
        DeviceSupport.shell()
        val r = app.phoneData.read("system_audio", args("seconds" to 3))
        Log.i(TAG, "system_audio -> $r")
        assertTrue(r.toString(), r.ok())
    }

    @Test fun takesAndReturnsUserApp() = runBlocking<Unit> {
        val shell = DeviceSupport.shell()
        DeviceSupport.resetScreens()
        DeviceSupport.sh("am start -W --display 0 -a android.settings.SETTINGS")
        Thread.sleep(1500)
        val agent = DeviceSupport.newAgent()
        try {
            val took = agent.screen.takeUserApp()
            Log.i(TAG, "take -> $took")
            assertTrue(took.toString(), took is ActionResult.Ok)
            val snap = agent.screen.snapshot()
            Log.i(TAG, "adopted package=${snap.packageName}")
            assertEquals("com.android.settings", snap.packageName)
            val back = agent.screen.presentToUser()
            Log.i(TAG, "present -> $back main=${DeviceSupport.mainScreenState(shell)}")
            assertTrue(back.toString(), back is ActionResult.Ok)
        } finally {
            agent.release()
            // Settings留在User屏Up时,后面的Test在Virtual display开Settings会被当成「User正In use」拒掉
            DeviceSupport.resetScreens()
        }
    }

    private companion object { const val TAG = "PhoneDataDeviceTest" }
}
