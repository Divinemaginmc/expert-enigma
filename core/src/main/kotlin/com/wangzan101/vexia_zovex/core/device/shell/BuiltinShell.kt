package com.wangzan101.vexia_zovex.core.device.shell

import kotlinx.coroutines.flow.StateFlow

/**
 * Built-in helper(经本机「Wireless debugging」", "Computeror su 以 shell 身份拉起的特权进程)此刻的Status。
 * 界面", "Settings页和任务入口都只看它;Pairing", "Connection", "看门狗的实现各自把结果写成这几种之一。
 */
sealed interface BuiltinShellStatus {
    /** 还Not paired过(or解除了Pairing):要走一遍Steer。 */
    data object NotPaired : BuiltinShellStatus

    /** Pairing过,但Wireless debugging is off:Open后会Automatic连Up。 */
    data object WirelessDebuggingOff : BuiltinShellStatus

    /** 正在Pairing", "Connectionor启动助手。 */
    data object Connecting : BuiltinShellStatus

    data object Running : BuiltinShellStatus

    /** Error:[reason] Speak明是哪一类,[fix] 是一键修复走哪条路。 */
    data class Failed(val reason: BuiltinShellFailure, val fix: BuiltinShellFix = reason.defaultFix) : BuiltinShellStatus
}

/** Error的类别。文案在界面层;这里只区分「User该做什么」不同的情况。 */
enum class BuiltinShellFailure(val defaultFix: BuiltinShellFix, val duringPairing: Boolean) {
    /** Wrong or expired pairing code。 */
    WrongCode(BuiltinShellFix.RePair, duringPairing = true),
    /** Pairing窗口在填码前关掉了(找不到PairingPort)。 */
    PairingWindowClosed(BuiltinShellFix.RePair, duringPairing = true),
    /** 没连 Wi-Fi:Wireless debugging打不开or连不Up。 */
    NoWifi(BuiltinShellFix.OpenWifi, duringPairing = false),
    /** Vexia Zovex 替UserTurn on Wireless debugging,系统马Up又关掉了:这个 Wi-Fi 还没被AllowWireless debugging,要User亲手Open一次并Allow。 */
    WifiNotAllowed(BuiltinShellFix.OpenWirelessDebugging, duringPairing = false),
    /** 连不Up本机的Wireless debugging。 */
    ConnectFailed(BuiltinShellFix.Retry, duringPairing = false),
    /** ADB 目标不是本机自己的Address:Calls方错误,不是会自己Restore的网络故障。 */
    NotLocal(BuiltinShellFix.Retry, duringPairing = false),
    /** Paired的Grant不认了(太久没用被系统Undo,orUser在系统里删了)。 */
    AuthorizationRevoked(BuiltinShellFix.RePair, duringPairing = false),
    /** Pairing用的钥匙存着却读不出来了:Device只认那一把,不能悄悄Use,要Pair again(Pairing时才UseNew钥匙)。 */
    KeyUnreadable(BuiltinShellFix.RePair, duringPairing = false),
    /** 连Up了,助手却没能启动or交接。 */
    HelperStartFailed(BuiltinShellFix.Retry, duringPairing = false),
    /**
     * Via USB 启动命令起的助手停了(多半是Phone重启过),又Not paired过Wireless debugging,Vexia Zovex 自己起不来:
     * Run the start command again。不往Wireless debugging引:有的Phone根本None能用的Wireless debugging。
     */
    UsbHelperStopped(BuiltinShellFix.RunUsbCommand, duringPairing = false),
    /** Open了「用 root 启动」,su 却Refuse了:不再自己去问,等User点Retry(Retry时 su 会再弹一次Grant)。 */
    RootDenied(BuiltinShellFix.Retry, duringPairing = false),
    /** su 没回话(Grant弹框没人点):同样等User点Retry。 */
    RootNoAnswer(BuiltinShellFix.Retry, duringPairing = false),
    /** Open了「用 root 启动」,PhoneUp却找不到 su 了(root 被去掉了):关掉这一项,or去PairingWireless debugging。 */
    RootUnavailable(BuiltinShellFix.RePair, duringPairing = false),
    /** su 答应了,却切不到 shell 身份:这种 su 起不了助手,SwitchWireless debuggingorComputer。 */
    RootNoShellUid(BuiltinShellFix.RePair, duringPairing = false),
    /** PhoneUp还没装 Shizuku。 */
    ShizukuNotInstalled(BuiltinShellFix.Retry, duringPairing = false),
    /** Shizuku 装了但Server没跑起来(比如重启后还没激活)。 */
    ShizukuNotRunning(BuiltinShellFix.Retry, duringPairing = false),
    /** Shizuku 跑着,还没给 Vexia Zovex Grant。 */
    ShizukuPermissionNeeded(BuiltinShellFix.Retry, duringPairing = false),
    /** 经 Shizuku 调起助手,却没能绑定or交接过来。 */
    ShizukuBindFailed(BuiltinShellFix.Retry, duringPairing = false),
    Unknown(BuiltinShellFix.Retry, duringPairing = false),
}

enum class BuiltinShellFix {
    /** 用Paired的钥匙再连一次。 */
    Retry,
    /** 重New走Pairing那一步。 */
    RePair,
    /** 去系统的 Wi-Fi Settings。 */
    OpenWifi,
    /** 去Developer options里亲手Turn on Wireless debugging。 */
    OpenWirelessDebugging,
    /** 再运行一次 USB 启动命令(界面给出命令和Copy按钮)。 */
    RunUsbCommand,
}

/**
 * 助手停了以后靠什么再起来,取决于它Up次是怎么起的。停了时往哪儿Quoted户", "OK页和Settings页怎么Speak,都看它。
 */
enum class HelperRestart {
    /** 还没Settings过。 */
    None,
    /** Pairing过Wireless debugging:Vexia Zovex 自己经它再起;Phone重启后Turn on Wireless debugging就行(能替UserOpen时连这一步也None)。 */
    Wireless,
    /**
     * 只用 USB 启动命令起过", "Not paired过Wireless debugging:Vexia Zovex 自己起不来,停了(比如Phone重启后)要再运行一次命令。
     * 有的PhoneNone能用的Wireless debugging,只能走这条路,所以这时不NotesTurn on Wireless debugging。
     */
    UsbCommand,
    /**
     * 用 USB 启动命令起过,命令顺带Open了本机 `adb tcpip` Port,Vexia Zovex 的钥匙也被认了:到Down次重启前,
     * 助手停了", "Vexia Zovex Update了,Vexia Zovex 都自己经这个Port起助手;重启后Port关了,再运行一次命令。
     */
    LocalPort,
    /** 经 Shizuku 起助手:不需要Wireless debuggingorComputer命令。 */
    Shizuku,
}

/** 找「使Pair with a codeDevice」窗口公布的PairingPort(本机 mDNS)的结果。 */
sealed interface PairingDiscovery {
    data object Idle : PairingDiscovery
    data object Searching : PairingDiscovery
    data class Found(val port: Int, internal val otherPorts: List<Int> = emptyList()) : PairingDiscovery
}

/**
 * Built-in helper对界面的API type。实现负责Pairing(mDNS 找Port", "6 位码)", "Connection本机 adbd", "拉起并看住助手;
 * 所有结果都Pass [status] 反映出来,动作本身不抛异常。
 */
interface BuiltinShellControl {
    val status: StateFlow<BuiltinShellStatus>
    val pairingDiscovery: StateFlow<PairingDiscovery>

    /** Pairing过Wireless debugging(Vexia Zovex 能自己经它起助手", "跑命令)。助手也可能是ComputerVia USB 起的,所以在运行不等于Pairing过。 */
    val paired: Boolean get() = status.value != BuiltinShellStatus.NotPaired

    /** 助手停了以后靠什么再起来(见 [HelperRestart])。 */
    val restart: HelperRestart get() = when {
        status.value == BuiltinShellStatus.Failed(BuiltinShellFailure.UsbHelperStopped) -> HelperRestart.UsbCommand
        paired -> HelperRestart.Wireless
        else -> HelperRestart.None
    }

    /** UserOpen了「用 root 启动」且此刻能用:看门狗先经 su 起助手(Status是Connecting时,界面Speak正In use root 启动)。 */
    val rootStart: Boolean get() = false

    /** 此刻优先走 Shizuku 起助手(Shizuku Ready)。 */
    val shizukuStart: Boolean get() = false

    /** From找PairingPort(User正在去Open pairing)。重复CallsNone害:还在找就从这时起重New计时。 */
    fun startDiscovery()
    fun stopDiscovery()

    /** 用 6-digit pairing codePairing,OK后接着Connection并启动助手。[port] 为空时用找到的PairingPort。 */
    suspend fun startPairing(code: String, port: Int? = null)

    /** 用Paired的钥匙Reconnect并启动助手。 */
    suspend fun retry()

    /** DeletePairing钥匙", "停掉助手", "Undo助手给 Vexia Zovex 的Grant;之后Status是 [BuiltinShellStatus.NotPaired]。 */
    suspend fun unpair()
}

/** Pairing code:6 digits。User可能带空格", "横线or全角数字,一并规范掉;不是 6 digits就Back null。 */
object PairingCode {
    const val LENGTH = 6

    /** Input法可能打出的各种横线:半角", "全角", "连字号", "短横", "长横。 */
    private const val DASHES = "-－‐‑–—"

    fun normalize(input: String): String? {
        val digits = input.filterNot { it.isWhitespace() || it in DASHES }
            .map { c -> if (c in '０'..'９') '0' + (c - '０') else c }
            .joinToString(" ")
        return digits.takeIf { it.length == LENGTH && it.all { c -> c in '0'..'9' } }
    }

    /** 手动Input的Port:1–65535。 */
    fun port(input: String): Int? = input.trim().toIntOrNull()?.takeIf { it in 1..65535 }
}
