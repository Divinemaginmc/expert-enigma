package com.wangzan101.vexia_zovex.core.device.shell

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 经Paired的Wireless debuggingConnection,以 shell 身份跑一条命令,Back它的Output。Connection断了就抛异常。 */
fun interface ShellCommandRunner {
    suspend fun exec(command: String): String
}

/**
 * Phone control的几项Capabilities:DefaultOpen(ConnectionReady时 Vexia Zovex 自己补Up),都能在Settings里关掉,解除Pairing时一并收回。
 * [RestoreAfterReboot] 和 [AutoWirelessDebugging] 用的是同一份修Change系统Settings的Grant(都只用来Turn on Wireless debugging),
 * 两项都关掉才收回。
 */
enum class RecoveryCapability {
    Accessibility, BatteryWhitelist, RestoreAfterReboot,
    /** 要重New启动Built-in helper", "Wireless debugging却关着时替UserOpen(见 [WirelessDebuggingAutoOn])。 */
    AutoWirelessDebugging;

    /** 要靠修Change系统Settings的Grant。 */
    val writesSecureSettings: Boolean get() = this == RestoreAfterReboot || this == AutoWirelessDebugging
}

/**
 * 每项Capabilities的两件事分开记:[applied] 是 Vexia Zovex 已经替User在系统里Open", "此刻有效的;
 * [declined] 是User亲手关掉的,之后不再Turn on for me。两边都None的就是「没动过」,按DefaultOpen。
 */
data class RecoveryConsent(
    val applied: Set<RecoveryCapability> = emptySet(),
    val declined: Set<RecoveryCapability> = emptySet(),
) {
    /** User要不要这一项:没亲手关掉就是要(开关Show的就是它)。 */
    fun wants(c: RecoveryCapability): Boolean = c !in declined

    fun isApplied(c: RecoveryCapability): Boolean = c in applied

    /** User要", "却还没Worked的几项:Connection一Ready就补Up。 */
    val pending: List<RecoveryCapability> get() = RecoveryCapability.entries.filter { wants(it) && !isApplied(it) }

    fun chose(c: RecoveryCapability, on: Boolean): RecoveryConsent = copy(declined = if (on) declined - c else declined + c)

    fun withApplied(c: RecoveryCapability, on: Boolean): RecoveryConsent = copy(applied = if (on) applied + c else applied - c)
}

interface RecoveryConsentStore {
    val consent: StateFlow<RecoveryConsent>
    fun save(consent: RecoveryConsent)
}

sealed interface PermissionResult {
    data object Done : PermissionResult
    /** Phone control isn’t set upOK,None能用的Connection。 */
    data object NoRunner : PermissionResult
    /** [detail] 是系统给的原因(哪条命令", "系统怎么Speak),一路带到Settings页和Diagnostics里。 */
    data class Failed(val detail: String) : PermissionResult
}

/** 这几项Capabilities对应的 shell 命令(原版 pm / cmd deviceidle / settings 的写法)。 */
object PermissionCommands {
    const val WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS"
    const val READ_ACCESSIBILITY = "settings get secure enabled_accessibility_services"
    const val EXIT_MARK = "__vexia_zovex_exit="

    fun accessibilityService(pkg: String): String {
        // Package名(applicationId)可能带后缀(并存安装的Versions),Server类却仍在 App 的命名空间里:Package名是类名前缀时用简写,否则写完整类名
        val service = "com.wangzan101.vexia_zovex.a11y.VexiaZovexAccessibilityService"
        return "$pkg/${if (service.startsWith("$pkg.")) service.removePrefix(pkg) else service}"
    }
    fun grantWriteSecureSettings(pkg: String) = "pm grant $pkg $WRITE_SECURE_SETTINGS"
    fun revokeWriteSecureSettings(pkg: String) = "pm revoke $pkg $WRITE_SECURE_SETTINGS"
    fun whitelistAdd(pkg: String) = "cmd deviceidle whitelist +$pkg"
    fun whitelistRemove(pkg: String) = "cmd deviceidle whitelist -$pkg"

    /** 写回整张Accessibility service列表。空了就删掉这一项并关总开关,免得留Next match空字符串。 */
    fun writeAccessibility(list: String): List<String> =
        if (list.isEmpty()) listOf("settings delete secure enabled_accessibility_services", "settings put secure accessibility_enabled 0")
        else listOf("settings put secure enabled_accessibility_services ${quote(list)}", "settings put secure accessibility_enabled 1")

    fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /** exec Server拿不到退出码:在Output末尾补一行Mark。pm", "cmd Error时多半只在Output里写一句,不能只看有NoneOutput。 */
    fun checked(command: String): String = "$command 2>&1; echo $EXIT_MARK\$?"

    fun exitCode(output: String): Int? =
        output.lineSequence().map { it.trim() }.lastOrNull { it.startsWith(EXIT_MARK) }?.removePrefix(EXIT_MARK)?.toIntOrNull()

    /**
     * 命令Error时给人看的原因:去掉退出码Mark和 Java Calls栈(pm Error时会把整段栈打出来),剩Down的几行连成一行;
     * 什么都没Speak时报退出码。
     */
    fun reason(output: String): String =
        output.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(EXIT_MARK) && !it.startsWith("at ") && !it.startsWith("... ") }
            .joinToString(" ")
            .ifEmpty { "exit ${exitCode(output)}" }
}

/** `enabled_accessibility_services` 是冒号分隔的组件名;组件名有「Package名/.类名」和「Package名/完整类名」两种写法。 */
object AccessibilityList {
    fun entries(raw: String?): List<String> {
        val v = raw?.trim().orEmpty()
        if (v == "null") return emptyList() // `settings get` 对没写过的项Output null
        return v.split(':').map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun contains(raw: String?, component: String): Boolean = entries(raw).any { same(it, component) }

    fun with(raw: String?, component: String): String {
        val list = entries(raw)
        return (if (list.any { same(it, component) }) list else list + component).joinToString(":")
    }

    fun without(raw: String?, component: String): String = entries(raw).filterNot { same(it, component) }.joinToString(":")

    private fun same(a: String, b: String) = expand(a) == expand(b)

    private fun expand(c: String): String {
        if ('/' !in c) return c
        val pkg = c.substringBefore('/')
        val cls = c.substringAfter('/')
        return if (cls.startsWith('.')) "$pkg/$pkg$cls" else c
    }
}

/**
 * 按User的ChooseOpenor收回这几项Capabilities。都要靠Paired的Connection(shell 身份)去Change系统Settings,[runner] 为 null 就是None yet能用的Connection。
 * User的Choose([RecoveryConsent.declined])和系统里是否Worked([RecoveryConsent.applied])分开记:
 * Open的Choose没Connection时也先Remember,等 [applyPending] 补Up;命令Error时两样都保持原样,界面如实Show。
 * 几个入口串着执行,Automatic补Up和User拨开关不会交错。
 */
class RecoveryPermissions(
    private val runner: () -> ShellCommandRunner?,
    private val store: RecoveryConsentStore,
    private val packageName: String,
) {
    private val lock = Mutex()
    private val _autoFailed = MutableStateFlow<Map<RecoveryCapability, String>>(emptyMap())

    /** Automatic补Up时Failed的几项和系统给的原因(不打扰User,只在Settings页那一项Down面Speak一句);之后OK了就去掉。 */
    val autoFailed: StateFlow<Map<RecoveryCapability, String>> = _autoFailed.asStateFlow()

    /** User拨开关:Open直接执行,不再确认;关掉马Up收回,并Remember「User亲手关掉」。 */
    suspend fun set(capability: RecoveryCapability, on: Boolean): PermissionResult = lock.withLock {
        val now = store.consent.value
        val shell = runner()
        if (shell == null) {
            return@withLock when {
                // 先Remember要,ConnectionReady时Automatic补Up;界面Notes先DoneSettings
                on -> PermissionResult.NoRunner.also { store.save(now.chose(capability, true)) }
                // 没Worked过,None要收回的
                !now.isApplied(capability) -> PermissionResult.Done.also { store.save(now.chose(capability, false)) }
                else -> PermissionResult.NoRunner
            }
        }
        val result = run(shell, listOf(capability), on)
        if (result == PermissionResult.Done) {
            store.save(store.consent.value.chose(capability, on).withApplied(capability, on))
            _autoFailed.update { it - capability }
        }
        result
    }

    /**
     * Connection刚Ready时调:把User没关掉", "也还没Worked的几项Open。不弹任何东西;Error的记进 [autoFailed],
     * Down次ConnectionReady时再试。NoneConnection就什么都不做。
     */
    suspend fun applyPending(): PermissionResult = lock.withLock {
        val shell = runner() ?: return@withLock PermissionResult.NoRunner
        var failure: PermissionResult? = null
        for (c in store.consent.value.pending) {
            val r = run(shell, listOf(c), on = true)
            if (r == PermissionResult.Done) store.save(store.consent.value.withApplied(c, true))
            else if (failure == null) failure = r
            _autoFailed.update { if (r is PermissionResult.Failed) it + (c to r.detail) else it - c }
        }
        failure ?: PermissionResult.Done
    }

    /** 一直看着Built-in helper的Status:每次变成运行Medium(Connection刚Ready)就 [applyPending]。 */
    suspend fun applyWhenRunning(status: Flow<BuiltinShellStatus>) {
        status.collect { state ->
            if (state == BuiltinShellStatus.Running) applyPending()
        }
    }

    /**
     * 解除Pairing时用:收回 Vexia Zovex 在这里Open过的每一项,外加修Change系统Settings的Grant(None论Records如何都收一次,收不存在的GrantNone害)。
     * User自己在系统里开的None障碍or白名单不是这里给的,不动。「已Worked」None论成败都Clear:Pairing没了,这些Capabilities也不再Worked;
     * User的Choose留着:再Pairing时没关掉的几项照样Turn on for me,亲手关掉的仍然关着。
     */
    suspend fun revokeAll(): PermissionResult = lock.withLock {
        val now = store.consent.value
        // 修Change系统Settings的Grant两项共用,收一次就够:只留 RestoreAfterReboot 那一条
        val granted = now.applied.filterNot { it.writesSecureSettings }.toSet() + RecoveryCapability.RestoreAfterReboot
        store.save(now.copy(applied = emptySet()))
        _autoFailed.value = emptyMap()
        val shell = runner() ?: return@withLock PermissionResult.NoRunner
        run(shell, granted.toList(), on = false)
    }

    /**
     * 让 Vexia Zovex 的Accessibility service重New运行起来(Server没在运行时用,见 [AccessibilityRepair]),别的Server一个不动:
     * 列表里None Vexia Zovex 就直接加Up;有却没绑定,就先去掉,等 [gapMs] 让系统处理完,再重读列表加回去。
     * 去掉之后一定会加回去,Medium途被Cancel也一样,免得把Server留在关着的Status;加回Error时写回原来的列表,仍报Error。不Change [RecoveryConsent]:这不是Openor收回Capabilities。
     */
    suspend fun restartAccessibility(gapMs: Long): PermissionResult = lock.withLock {
        val shell = runner() ?: return@withLock PermissionResult.NoRunner
        val me = PermissionCommands.accessibilityService(packageName)
        try {
            val current = shell.exec(PermissionCommands.READ_ACCESSIBILITY)
            // 不在列表里(被强行Stop时系统会拿掉):直接加Up;在列表里却没绑定:去掉再加回,系统才会Link again
            if (!AccessibilityList.contains(current, me)) return@withLock runAll(shell, PermissionCommands.writeAccessibility(AccessibilityList.with(current, me)))
            val removed = runAll(shell, PermissionCommands.writeAccessibility(AccessibilityList.without(current, me)))
            if (removed != PermissionResult.Done) return@withLock removed
            withContext(NonCancellable) {
                delay(gapMs)
                val now = shell.exec(PermissionCommands.READ_ACCESSIBILITY)
                val back = runAll(shell, PermissionCommands.writeAccessibility(AccessibilityList.with(now, me)))
                // 加回Error时把原来的列表(连同总开关)写回:宁可回到「有却没绑定」,也不让 Vexia Zovex 从列表里消失;
                // 写回只是兜底,这次仍按加回Error报
                // (读到的原样带着Use行;它本来就有 Vexia Zovex,with 只把它Edit成干净的列表,Content不变)
                if (back != PermissionResult.Done) runCatching { runAll(shell, PermissionCommands.writeAccessibility(AccessibilityList.with(current, me))) }
                back
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PermissionResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 每项各自执行,一项Error不挡住后面的;Back第一处Error。 */
    private suspend fun run(shell: ShellCommandRunner, capabilities: List<RecoveryCapability>, on: Boolean): PermissionResult {
        var failure: PermissionResult? = null
        for (c in capabilities) {
            val r = try {
                runAll(shell, commands(shell, c, on))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PermissionResult.Failed(e.message ?: e.javaClass.simpleName)
            }
            if (r != PermissionResult.Done && failure == null) failure = r
        }
        return failure ?: PermissionResult.Done
    }

    private suspend fun commands(shell: ShellCommandRunner, c: RecoveryCapability, on: Boolean): List<String> = when (c) {
        RecoveryCapability.RestoreAfterReboot, RecoveryCapability.AutoWirelessDebugging -> when {
            on -> listOf(PermissionCommands.grantWriteSecureSettings(packageName))
            // 另一项还要用这份Grant:只Remember关掉,不收回
            RecoveryCapability.entries.any { it != c && it.writesSecureSettings && store.consent.value.isApplied(it) } -> emptyList()
            else -> listOf(PermissionCommands.revokeWriteSecureSettings(packageName))
        }
        RecoveryCapability.BatteryWhitelist ->
            listOf(if (on) PermissionCommands.whitelistAdd(packageName) else PermissionCommands.whitelistRemove(packageName))
        RecoveryCapability.Accessibility -> {
            val current = shell.exec(PermissionCommands.READ_ACCESSIBILITY)
            val me = PermissionCommands.accessibilityService(packageName)
            PermissionCommands.writeAccessibility(if (on) AccessibilityList.with(current, me) else AccessibilityList.without(current, me))
        }
    }

    private suspend fun runAll(shell: ShellCommandRunner, commands: List<String>): PermissionResult {
        for (cmd in commands) {
            val out = shell.exec(PermissionCommands.checked(cmd))
            if (PermissionCommands.exitCode(out) != 0) return PermissionResult.Failed("$cmd: ${PermissionCommands.reason(out)}")
        }
        return PermissionResult.Done
    }
}
