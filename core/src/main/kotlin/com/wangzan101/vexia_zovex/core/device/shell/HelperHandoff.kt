package com.wangzan101.vexia_zovex.core.device.shell

import com.wangzan101.vexia_zovex.core.device.adb.AdbConnectPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 助手进程把 Binder 交给 Vexia Zovex 时双方共用的约定:provider 的方法名和 Bundle 键", "助手的进程名", "启动命令,
 * 以及 Vexia Zovex 一侧收Down之前要过的检查。
 */
object HelperHandoff {
    const val SHELL_UID = 2000
    private const val PER_USER_RANGE = 100_000
    private const val FIRST_APP_UID = 10_000
    private const val LAST_APP_UID = 19_999
    const val METHOD_ATTACH = "attach"
    const val HELPER_CLASS = "com.wangzan101.vexia_zovex.shell.HelperMain"

    // 助手 → Vexia Zovex
    const val KEY_NONCE = "nonce"
    const val KEY_BINDER = "binder"
    const val KEY_UID = "uid"
    const val KEY_PID = "pid"
    const val KEY_APK = "apk"
    /** 助手把 Vexia Zovex 拉起来的Records(见 [HelperRestoreReport]);没拉过时Don’t send。 */
    const val KEY_RESTORED_AT = "restoredAt"
    const val KEY_RESTORES = "restores"
    const val KEY_GAVE_UP_AT = "restoreGaveUpAt"

    // Vexia Zovex → 助手
    const val KEY_ACCEPTED = "accepted"
    const val KEY_NEXT = "next"
    const val KEY_TOKEN = "token"
    const val KEY_REASON = "reason"

    fun authority(packageName: String) = "$packageName.helper"

    /** 助手的进程名(app_process 的 --nice-name);同时用来认出旧的助手实例。 */
    fun processName(packageName: String) = "$packageName:helper"

    /**
     * 经 adbd 的 exec: Server执行的命令(adbd 用 `sh -c` 跑它)。流一关,adbd 就把 sh 那一组进程都杀掉,
     * 所以助手用 setsid 另起会话;sh 再 `read` 等着,直到 App 收到交接后关流,
     * 免得 setsid 还没Worked sh 就退出", "助手被连带杀掉。
     *
     * 口令不进Command line(同为 shell 的进程能读 /proc/<pid>/cmdline):App 开流后写一行 [stdinLine],
     * sh 读进变量,再用内建 echo 经管道交给助手;助手的StandardInput是这条管道,不是 adb 的流。
     * [certPin] 是 Vexia Zovex 签名证书的指纹,不是秘密,放在参数里。
     */
    fun command(apkPath: String, packageName: String, appUid: Int, certPin: String): String =
        "read n; (echo \"\$n\" | CLASSPATH=${quote(apkPath)} setsid app_process /system/bin " +
            "--nice-name=${quote(processName(packageName))} $HELPER_CLASS ${quote(packageName)} $appUid ${quote(certPin)} " +
            ">/dev/null 2>&1 &); read _"

    fun stdinLine(nonce: String): ByteArray = "$nonce\n".toByteArray(Charsets.UTF_8)

    const val ROOT_UID = 0

    /**
     * 助手以 root(uid 0)跑着时要降成 shell 另起:安卓建Virtual display等API type核对「Package名属于Calls方 uid」,root 名DownNonePackage;
     * Vexia Zovex 的交接也只收 shell。adbd 是 root 时Wireless debugging起的助手", "Shizuku 的 root 模式起的 UserService 都按这一条走。
     */
    fun mustDropRoot(uid: Int): Boolean = uid == ROOT_UID

    /**
     * 不经 sh", "直接起助手的参数(另起会话,口令照旧经StandardInput一行交过去,CLASSPATH 由Calls方放进环境)。
     * 起出来的若还是 root,助手入口自己再降成 shell 起一次(见 [mustDropRoot])。
     */
    fun helperArgs(packageName: String, appUid: Int, certPin: String): List<String> =
        listOf("setsid", "app_process", "/system/bin", "--nice-name=${processName(packageName)}", HELPER_CLASS, packageName, appUid.toString(), certPin)

    /**
     * 经 su 起助手时交给 `su 2000 -c` 的命令:先打一行 `id -u`,App 读到 2000(su 答应了", "也切到了 shell 身份)才写口令;
     * 之后和 [command] 一样(口令走StandardInput,App 收到交接后关流)。su 没答应时一行也None,口令就不写出去。
     */
    fun rootCommand(apkPath: String, packageName: String, appUid: Int, certPin: String): String =
        "id -u; " + command(apkPath, packageName, appUid, certPin)

    /** 「Start from a computer」的ScriptFiles名,放在 App 的外部FilesDirectory里(ComputerVia USB debugging以 shell 身份读它)。 */
    const val USB_SCRIPT = "usb-start.sh"

    /** 主User的外部存储在 shell 里也叫 /sdcard;给User看的命令用这个短写法。别的User照实际路径写。 */
    private const val PRIMARY_STORAGE = "/storage/emulated/0/"

    /**
     * ComputerUp要跑的那条命令。[scriptPath] 是Script在PhoneUp的实际路径。
     * 先 `adb tcpip` Open本机 adb Port(到Down次重启前一直开着,adbd 重启时会带走正在跑的助手),等 adbd 回来再起助手;
     * 助手起来后 Vexia Zovex 让这个Port认Down自己的钥匙,之后助手停了", "Vexia Zovex Update了都能自己经它再起。
     * `adb tcpip` Back时 adbd 往往还没重启,`wait-for-device` 会马Up放行", "Down一条撞Up「closed」:先停 3 秒
     * (bash", "zsh", "PowerShell 都认 `sleep 3`)。`adb tcpip` 不成也不拦着:用分号连,照旧起助手。
     */
    fun usbCommand(scriptPath: String): String =
        "adb tcpip ${AdbConnectPort.TCPIP_PORT}; sleep 3; adb wait-for-device; " + usbScriptCommand(scriptPath)

    /** 只起助手", "不动本机Port的那一段(Script里Notes「再运行一次」时也用它)。 */
    fun usbScriptCommand(scriptPath: String): String =
        "adb shell sh " + (if (scriptPath.startsWith(PRIMARY_STORAGE)) "/sdcard/" + scriptPath.removePrefix(PRIMARY_STORAGE) else scriptPath)

    /**
     * ComputerVia USB debugging跑的启动Script:起的是和 [command] 同一个助手", "同样的参数,口令Use成 [nonce](写在Script里,见 [HandoffNonces.usbNonce])。
     * adb shell 的会话一Until(命令跑完", "拔线),adbd 就把它那一组进程杀掉:助手用 nohup IgnoreHang up信号,再用 setsid 另起会话,放到Background的子 shell 里起
     * (子 shell 退出后它归 init 管),StandardOutput和错误丢掉,不再连着 adb 的流;Script再等一会儿让 setsid Worked,
     * 看助手进程还在就Speak一句「正在启动」,不在(多半是口令过期or Vexia Zovex 不认)就请UserOpen Vexia Zovex 再跑一次。
     * 多数Phone这样起助手后拔线也能Resume用;部分系统会在拔线时Stop助手,这时插回USB cable再跑一次本命令即可Restore,Script不保证拔线后一定能用。
     * 只用安卓原版 sh 和 toybox 里有的命令。不是 shell 身份(没经 adb 跑)时不起:Vexia Zovex 只收 shell 交来的助手。
     */
    fun usbScript(apkPath: String, packageName: String, appUid: Int, certPin: String, nonce: String, scriptPath: String): String {
        val name = quote(processName(packageName))
        val again = usbCommand(scriptPath)
        return " ""
            |#!/system/bin/sh
            |# Written by Vexia Zovex. Starts Vexia Zovex's phone helper from a computer: $again
            |if [ "${'$'}(id -u)" != "$SHELL_UID" ]; then
            |  echo "Run this from a computer over USB: $again"
            |  exit 1
            |fi
            |if [ ! -f ${quote(apkPath)} ]; then
            |  echo "Vexia Zovex was updated or reinstalled. Open Vexia Zovex once, then run this command again."
            |  exit 1
            |fi
            |n=${quote(nonce)}
            |(echo "${'$'}n" | CLASSPATH=${quote(apkPath)} nohup setsid app_process /system/bin --nice-name=$name $HELPER_CLASS ${quote(packageName)} $appUid ${quote(certPin)} >/dev/null 2>&1 &)
            |sleep 2
            |if pidof $name >/dev/null 2>&1; then
            |  echo "Vexia Zovex helper starting... Open Vexia Zovex to confirm phone control is ready."
            |  echo "On most phones it keeps running after you unplug the cable. After a phone restart, or if phone control stopped after unplugging, plug in and run this command again."
            |else
            |  echo "Vexia Zovex helper did not start. Open Vexia Zovex once, then run this command again."
            |  exit 1
            |fi
            |" "".trimMargin()
    }

    /**
     * 什么时候重写「Start from a computer」Script:助手来了or走了,以及口令被整体作废([HandoffNonces.resets],如解除Pairing)时;
     * Send的Value是此刻助手在不在。后一种助手可能一直不在,不跟着它重写的话Script里留的就是作废的口令。
     */
    fun usbScriptWrites(helper: Flow<Any?>, resets: Flow<Int>): Flow<Boolean> = combine(helper, resets) { h, _ -> h != null }

    /**
     * 此刻该写的Script:助手连着([connected])就写Don’t send口令的 [usbStub],也不去要口令;否则写带New口令的 [usbScript]。
     * [certPin]", "[nonce] 只在要写带口令的Script时才取。
     */
    fun usbFile(
        connected: Boolean, apkPath: String, packageName: String, appUid: Int, certPin: () -> String, nonce: () -> String, scriptPath: String,
    ): String =
        if (connected) usbStub(packageName, scriptPath)
        else usbScript(apkPath, packageName, appUid, certPin(), nonce(), scriptPath)

    /** 助手已连着时UseUp的Script:Don’t send口令,只Speak一句。进程不在了(比如Phone重启过", "Vexia Zovex 还没Open)就请User先Open Vexia Zovex。 */
    fun usbStub(packageName: String, scriptPath: String): String {
        val name = quote(processName(packageName))
        return " ""
            |#!/system/bin/sh
            |# Written by Vexia Zovex. The phone helper is connected, so this file holds no start code.
            |if pidof $name >/dev/null 2>&1; then
            |  echo "Vexia Zovex helper is already running. Nothing to do."
            |else
            |  echo "Vexia Zovex helper is not running. Open Vexia Zovex once, then run this command again: ${usbCommand(scriptPath)}"
            |  exit 1
            |fi
            |" "".trimMargin()
    }

    /** 签名证书(DER)的 SHA-256 指纹;多个签名者时排序后用逗号连起来。None证书Back null。 */
    fun certPin(certs: List<ByteArray>?): String? {
        if (certs.isNullOrEmpty()) return null
        return certs.map { c -> MessageDigest.getInstance("SHA-256").digest(c).joinToString(" ") { "%02x".format(it) } }
            .sorted().joinToString(",")
    }

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    enum class CallerClass { Root, Shell, ShellOtherUser, OrdinaryApp, Other }

    /** 只保留排查交接所需的Calls方类别,不把具体 UID 写进诊断。 */
    fun callerClass(uid: Int): CallerClass {
        val appId = uid % PER_USER_RANGE
        return when {
            uid == ROOT_UID -> CallerClass.Root
            uid == SHELL_UID -> CallerClass.Shell
            appId == SHELL_UID -> CallerClass.ShellOtherUser
            appId in FIRST_APP_UID..LAST_APP_UID -> CallerClass.OrdinaryApp
            else -> CallerClass.Other
        }
    }

    enum class Reject {
        /** Calls方不是 shell(uid 2000)。 */
        NotShell,
        /** 助手自报的 uid/pid 和 Binder 看到的Calls方对不Up。 */
        IdMismatch,
        /** 助手跑的不是Current安装的这份 APK(Vexia Zovex Update过):让它退出,重New起一个。 */
        StaleApk,
        NoBinder,
        BadNonce,
        /** Binder 所在的进程不是来交接的那个。 */
        BinderElsewhere,
    }

    /** 不碰 Binder 就能做的检查;PassBack null。口令另由 [HandoffNonces] 核对。 */
    fun check(
        callingUid: Int, callingPid: Int, reportedUid: Int, reportedPid: Int,
        helperApk: String?, appApk: String, hasBinder: Boolean,
    ): Reject? = when {
        callingUid != SHELL_UID -> Reject.NotShell
        reportedUid != callingUid || reportedPid != callingPid -> Reject.IdMismatch
        helperApk != appApk -> Reject.StaleApk
        !hasBinder -> Reject.NoBinder
        else -> null
    }
}

/** Current启动尝试的交接Refuse;New启动", "OK交接or解除Pairing后不再展示Up一次的原因。 */
class HandoffDiagnostics {
    @Volatile var lastRejection: String? = null
        private set

    @Synchronized fun launchStarted() { lastRejection = null }

    @Synchronized fun clear() { lastRejection = null }

    @Synchronized fun reject(why: HelperHandoff.Reject, callingUid: Int) {
        lastRejection = if (why == HelperHandoff.Reject.NotShell) {
            "${why.name}(caller=${HelperHandoff.callerClass(callingUid).name})"
        } else why.name
    }
}

/**
 * 持久化的几枚口令:[resume] 给正在跑的助手Down次交接用,[launch] 给刚从 adbd 起的New助手用,
 * [launchAt] 是 [launch] 的签发Time(开机以来的毫秒数);[usb] 写在「Start from a computer」的Script里,
 * [usbAt] 是它的签发Time(墙Up时钟的毫秒数:Script要跨过重启还能用)。
 */
data class NonceSlots(
    val resume: String? = null, val launch: String? = null, val launchAt: Long = 0,
    val usb: String? = null, val usbAt: Long = 0,
)

interface NonceStore {
    fun load(): NonceSlots
    fun save(slots: NonceSlots)
}

/**
 * Vexia Zovex Generate", "一次有效的交API type令。任何一枚被用掉,几枚都作废,并Use发一枚New的 [NonceSlots.resume] 给收Down的助手;
 * 存Down来是为了 Vexia Zovex 进程被杀后,还活着的助手拿它重New交接时New进程认得。
 * [clock] 量启动口令的时效(开机以来),[wallClock] 量「Start from a computer」口令的时效。
 */
class HandoffNonces(
    private val store: NonceStore,
    private val clock: () -> Long,
    private val wallClock: () -> Long = clock,
    private val random: () -> String = ::randomNonce,
) {
    @Synchronized
    fun issueLaunch(): String = random().also { store.save(store.load().copy(launch = it, launchAt = clock())) }

    /**
     * 写进「Start from a computer」Script的口令。手Up那枚还New(剩Down的时效超过一半)就接着用,免得Computer正在Run scripts时被Use掉;
     * 否则Use发一枚。和别的口令一样用掉一次就作废(见 [accept])。
     */
    @Synchronized
    fun usbNonce(): String {
        val s = store.load()
        val age = wallClock() - s.usbAt
        if (s.usb != null && age in 0..USB_TTL_MS / 2) return s.usb
        return random().also { store.save(s.copy(usb = it, usbAt = wallClock())) }
    }

    @Synchronized
    fun matches(nonce: String?): Boolean {
        if (nonce == null) return false
        val s = store.load()
        val age = clock() - s.launchAt
        // 启动口令只在交接Wait期内有效;没用Up的过期作废
        val launch = s.launch?.takeIf { age in 0..LAUNCH_TTL_MS }
        // Script里的口令等的是User插线跑命令,给得长一些;过期or时钟倒退都不认
        val usb = s.usb?.takeIf { wallClock() - s.usbAt in 0..USB_TTL_MS }
        return same(nonce, s.resume) or same(nonce, launch) or same(nonce, usb)
    }

    /** 口令对就用掉它并BackUse发的New口令,不对Back null。 */
    @Synchronized
    fun accept(nonce: String?): String? {
        if (!matches(nonce)) return null
        return random().also { store.save(NonceSlots(resume = it)) }
    }

    private val _resets = MutableStateFlow(0)
    /** 口令被整体作废([clear])的次数:变了就Speak明写出去的口令(如Script里那枚)都不能用了。 */
    val resets: StateFlow<Int> = _resets.asStateFlow()

    @Synchronized
    fun clear() {
        store.save(NonceSlots())
        _resets.value++
    }

    private fun same(a: String, b: String?) =
        b != null && MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    companion object {
        /** 覆盖 App 开着流等交接", "引擎再等一轮交接的总时长。 */
        const val LAUNCH_TTL_MS = 30_000L
        /**
         * 「Start from a computer」口令的时效:Script写OK后,User可能过一阵才插线跑命令(or重启后再跑一次)。
         * Vexia Zovex 每次Open", "看不到助手", "OpenSteer页时都会重写Script,用了一半就UseNew的。
         */
        const val USB_TTL_MS = 24 * 60 * 60_000L
        private val rng = SecureRandom()
        fun randomNonce(): String = ByteArray(32).also(rng::nextBytes).joinToString(" ") { "%02x".format(it) }
    }
}
