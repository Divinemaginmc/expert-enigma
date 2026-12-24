package com.wangzan101.vexia_zovex.core.eval

/**
 * 屏Up看得出的障碍:Sign in墙", "人机Verify各自的字样(Sign in框", "CAPTCHAInput", "Sign in again按钮……)。
 * 评测只在屏Up真有这种字样时才认ModelReport的障碍([RunFacts.takeoverBarrier]),不只ListenModelSpeak。
 */
object BarrierSignals {
    private val SIGNALS = mapOf(
        "login" to listOf(
            "GetCAPTCHA", "SendCAPTCHA", "短信CAPTCHA", "请InputPassword", "PasswordSign in", "CAPTCHASign in", "Phone号Sign in", "扫码Sign in",
            "Sign in again", "欢迎Sign in", "Sign in后View", "sign in", "log in",
        ),
        "captcha" to listOf("人机Verify", "Security check", "滑块Verify", "拖动滑块", "请DoneVerify", "Verify您是真人", "captcha", "verify you are human", "not a robot"),
    )

    /** [texts](一屏的元素Text)里有 [kind] 这种障碍的字样;不认识的障碍种类为 false。 */
    fun shows(kind: String, texts: List<String>): Boolean {
        val words = SIGNALS[kind] ?: return false
        val text = texts.joinToString("\n").lowercase()
        return words.any { it in text }
    }
}
