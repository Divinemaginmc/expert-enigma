package com.wangzan101.vexia_zovex.settings

import android.content.Context
import android.content.SharedPreferences
import com.wangzan101.vexia_zovex.core.device.shell.A11yLoss
import com.wangzan101.vexia_zovex.core.device.shell.A11yLossRecord
import com.wangzan101.vexia_zovex.core.device.shell.AccessibilityRepair
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryCapability
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryConsent
import com.wangzan101.vexia_zovex.core.device.shell.RecoveryConsentStore
import com.wangzan101.vexia_zovex.core.device.shell.RestoreOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 「Phone control」那几项Capabilities的Records,以及Up次开机AutomaticRestore的结果。开机广播和Settings页在同一进程里看同一份。
 *
 * 每项两个布尔Value:原来的键(如 `accessibility`)记「已Worked」,含义和以前一样(以前只在命令OK后写 true);
 * `<键>_declined` 记「User亲手关掉」。旧Versions只有前一个键:写着 false 的分不出是没动过还是关掉过,
 * 一律当没动过——New键不存在就是没关掉过,所以升级None另做迁移,这几项会在ConnectionReady时按DefaultOpen。
 */
class RecoverySettings(private val prefs: SharedPreferences) : RecoveryConsentStore {
    private val _consent = MutableStateFlow(read())
    override val consent: StateFlow<RecoveryConsent> = _consent.asStateFlow()

    private val _lastRestore = MutableStateFlow(readOutcome())
    val lastRestore: StateFlow<RestoreOutcome?> = _lastRestore.asStateFlow()

    private val _lastA11yLoss = MutableStateFlow(readLoss())
    /** Up一次 Vexia Zovex 启动时发现Accessibility service被拿掉or没绑定(Diagnostics用)。 */
    val lastA11yLoss: StateFlow<A11yLossRecord?> = _lastA11yLoss.asStateFlow()

    /** Vexia Zovex 的Accessibility service连Up过:之后启动时没连Up才算问题,从没Settings过的不算。 */
    var accessibilitySeen: Boolean
        get() = prefs.getBoolean(A11Y_SEEN, false)
        set(v) { if (v != accessibilitySeen) prefs.edit().putBoolean(A11Y_SEEN, v).apply() }

    /** User在系统Settings里亲手关掉了 Vexia Zovex 的Accessibility service:不再替他写回,直到他自己再Open(见 [AccessibilityRepair])。 */
    val accessibilityUserOff = object : AccessibilityRepair.UserOffStore {
        override var value: Boolean
            get() = prefs.getBoolean(A11Y_USER_OFF, false)
            set(v) { if (v != value) prefs.edit().putBoolean(A11Y_USER_OFF, v).apply() }
    }

    fun recordA11yLoss(record: A11yLossRecord) {
        prefs.edit().putString(A11Y_LOSS, record.loss.name).putLong(A11Y_LOSS_AT, record.atMs).apply()
        _lastA11yLoss.value = record
    }

    private fun readLoss(): A11yLossRecord? {
        val loss = prefs.getString(A11Y_LOSS, null)?.let { n -> A11yLoss.entries.firstOrNull { it.name == n } } ?: return null
        return A11yLossRecord(loss, prefs.getLong(A11Y_LOSS_AT, 0))
    }

    @Synchronized override fun save(consent: RecoveryConsent) {
        val restore = RecoveryCapability.RestoreAfterReboot
        val restoreChanged = consent.isApplied(restore) != _consent.value.isApplied(restore)
        prefs.edit().apply {
            for ((c, key) in KEYS) {
                putBoolean(key, consent.isApplied(c))
                putBoolean(key + DECLINED, !consent.wants(c))
            }
            if (restoreChanged) remove(LAST_RESTORE)
        }.commit()
        _consent.value = consent
        // Open againor关掉后,旧的开机结果不再Speak明问题
        if (restoreChanged) _lastRestore.value = null
    }

    fun recordRestore(outcome: RestoreOutcome) {
        prefs.edit().putString(LAST_RESTORE, outcome.name).commit()
        _lastRestore.value = outcome
    }

    private fun read() = RecoveryConsent(
        applied = KEYS.filter { (_, key) -> prefs.getBoolean(key, false) }.keys,
        // Settings里不再有这几项的开关:一律要,以前亲手关掉的也按要处理
        declined = emptySet(),
    )

    private fun readOutcome(): RestoreOutcome? =
        prefs.getString(LAST_RESTORE, null)?.let { n -> RestoreOutcome.entries.firstOrNull { it.name == n } }

    companion object {
        private const val PREFS = "builtin_shell_recovery"
        private val KEYS = mapOf(
            RecoveryCapability.Accessibility to "accessibility",
            RecoveryCapability.BatteryWhitelist to "battery_whitelist",
            RecoveryCapability.RestoreAfterReboot to "restore_after_reboot",
            RecoveryCapability.AutoWirelessDebugging to "auto_wireless_debugging",
        )
        private const val DECLINED = "_declined"
        private const val LAST_RESTORE = "last_restore"
        private const val A11Y_SEEN = "a11y_seen"
        private const val A11Y_USER_OFF = "a11y_user_off"
        private const val A11Y_LOSS = "a11y_loss"
        private const val A11Y_LOSS_AT = "a11y_loss_at"

        /** 产品里的那份(由 [com.wangzan101.vexia_zovex.cap.phone.PhoneServices] 建)读写的PreferencesFiles。 */
        fun prefs(context: Context): SharedPreferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
