package com.wangzan101.vexia_zovex.cap.phone.shell

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import java.lang.reflect.Method

/**
 * 按屏号唤醒一块屏所在的Show组(power group),别的组不动。两种用法:
 * - 主屏(DEFAULT_DISPLAY):解锁前点亮User的屏,见 [DeviceUnlockInput.wake]。
 * - Vexia Zovex 自己的Virtual display(自成一组):锁屏", "主屏灭时系统把这组一起放睡,InputDispatcher 把它当 non-interactive,
 *   注入的触摸被静默丢掉;按屏报UserActions([DisplayAwake])唤不醒已经睡Down的组,Don’t send屏号的唤醒只点亮主屏。
 *   只唤醒Virtual display这一组,主屏保持黑着。见 [DisplayAwake.beforeUse]。
 *
 * AOSP 从安卓 16 起在 IPowerManager Up有
 * `wakeUpWithDisplayId(long time, int reason, String details, String opPackageName, int displayId)`
 * (安卓 13–15 只有Don’t send屏号的 4 参 `wakeUp`,它只唤醒Default组),要 DEVICE_POWER,shell 有。组已经醒着时系统那边什么都不做。
 * 不按系统Versions判断,只按方法签名找:厂商移植了就用;找不到", "CallsErrorBack false。
 */
internal object DisplayWake {
    /** PowerManager.WAKE_REASON_APPLICATION(Hide常量) */
    const val WAKE_REASON_APPLICATION = 2
    private const val TAG = "VexiaZovexShell"

    private val SIGNATURE = arrayOf<Class<*>>(Long::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
        String::class.java, String::class.java, Int::class.javaPrimitiveType!!)

    /** IPowerManager Up带屏号的唤醒方法;None(旧Versions", "厂商Change过签名)为 null。 */
    fun method(cls: Class<*>): Method? = cls.methods.firstOrNull {
        it.name == "wakeUpWithDisplayId" && it.parameterTypes.contentEquals(SIGNATURE)
    }

    /**
     * 解锁前点亮主屏:先走带屏号的唤醒,但它不抛异常不等于屏亮了(厂商的旧 wakeUp 里可能另有处理,带屏号的这条没接Up)。
     * 在 [settleMs] 内按 [mainOn] 看主屏真亮了才算;没亮就照旧走 [legacy](WakeLock 等全局唤醒,屏已亮时None副作用)。
     */
    fun wakeMain(perDisplay: () -> Boolean, mainOn: () -> Boolean, legacy: () -> Boolean,
        sleep: (Long) -> Unit, settleMs: Long = MAIN_SETTLE_MS, pollMs: Long = MAIN_POLL_MS): Boolean {
        if (perDisplay()) {
            var waited = 0L
            while (true) {
                if (mainOn()) return true
                if (waited >= settleMs) break
                sleep(pollMs); waited += pollMs
            }
        }
        return legacy()
    }

    const val MAIN_SETTLE_MS = 400L
    const val MAIN_POLL_MS = 50L

    /** 用 [method] 唤醒 [displayId] 所在的组;OK true,None这个方法orCallsError false(不退回别的唤醒)。 */
    fun wake(power: Any?, method: Method?, opPackageName: String, now: Long, displayId: Int): Boolean {
        if (power == null || method == null) return false
        return try {
            method.invoke(power, now, WAKE_REASON_APPLICATION, "vexia_zovex:wake", opPackageName, displayId)
            true
        } catch (t: Throwable) {
            VexiaZovexLog.w(TAG, "wakeUpWithDisplayId($displayId) failed", t)
            false
        }
    }
}
