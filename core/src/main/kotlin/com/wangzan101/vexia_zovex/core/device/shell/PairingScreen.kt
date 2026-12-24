package com.wangzan101.vexia_zovex.core.device.shell

/** 从系统Pairing窗口Up读到的Pairing code和Port;没读到or有歧义时为 null。 */
data class PairingScreenReading(val code: String?, val port: Int?)

/** 用读到的码去Pairing;[port] 为空时用找到的PairingPort。 */
data class PairingAttempt(val code: String, val port: Int?)

/**
 * 从一个窗口的AllText里认出Pairing code和「IP:Port」。只看Text的Look,不靠控件 id", "界面Languageor某种布局:
 * Pairing code是整段Text恰OK 6 digits(Medium间可以有空格);Port取「IPv4:Port」or「[IPv6]:Port」里冒号后的数字。
 * 同一窗口里出现两个不同的码orPort就当没读到,宁可退回让User手动填。
 */
object PairingScreen {
    private val CODE = Regex(" ""\d{6}" "")
    private val IPV4_PORT = Regex(" ""(?<![\w.:])(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3}):(\d{1,5})(?![\w.:])" "")
    private val IPV6_PORT = Regex(" ""\[[0-9A-Fa-f]*:[0-9A-Fa-f:.]*(?:%[\w.]+)?]:(\d{1,5})(?![\w.:])" "")

    fun read(texts: List<String>): PairingScreenReading {
        val codes = texts.mapNotNull { t -> t.filterNot { it.isWhitespace() }.takeIf { CODE.matches(it) } }.toSet()
        val ports = texts.flatMap(::ports).toSet()
        return PairingScreenReading(codes.singleOrNull(), ports.singleOrNull())
    }

    private fun ports(text: String): List<Int> {
        val v4 = IPV4_PORT.findAll(text)
            .filter { m -> (1..4).all { m.groupValues[it].toInt() <= 255 } }
            .map { it.groupValues[5] }
        val v6 = IPV6_PORT.findAll(text).map { it.groupValues[1] }
        return (v4 + v6).mapNotNull { p -> p.toIntOrNull()?.takeIf { it in 1..65535 } }.toList()
    }

    /**
     * 该不该拿读到的码去Pairing:有码", "有Port(屏Up读到,orPairing window found)", "这个码没试过,
     * 而且助手正等着Pairing(不在PairingMedium", "None已经OK了)。码不对时同一个码不会再试,等Pairing窗口UseNew码。
     */
    fun attempt(
        reading: PairingScreenReading,
        portFound: Boolean,
        status: BuiltinShellStatus,
        tried: Set<String>,
    ): PairingAttempt? {
        val code = reading.code ?: return null
        if (code in tried) return null
        if (reading.port == null && !portFound) return null
        val waiting = when (status) {
            BuiltinShellStatus.NotPaired, BuiltinShellStatus.WirelessDebuggingOff -> true
            is BuiltinShellStatus.Failed -> status.reason.duringPairing || status.fix == BuiltinShellFix.RePair
            BuiltinShellStatus.Connecting, BuiltinShellStatus.Running -> false
        }
        return if (waiting) PairingAttempt(code, reading.port) else null
    }
}
