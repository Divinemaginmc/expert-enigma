package com.wangzan101.vexia_zovex.core.run

import java.security.SecureRandom
import kotlin.random.Random
import kotlin.random.asKotlinRandom

/**
 * Messaging channels绑定机主时用的Pairing code和PairingInstructions,各渠道共用一份:
 * - 码:从 [ALPHABET](去掉了易混的 I", "O", "0", "1)里均匀取 [length] 个字符;Discord", "Slack 6 位,Telegram 9 位(进 /start 深链)。
 * - Discord", "Slack:Settings页教User私信 [command](`!pair 码`);收的时候 `!pair`", "`/pair`", "`pair` 带码or只发码都认([matches])。
 *   Pairing之后再收到这类Instructions([isPairingCommand])不当成任务。
 * - Telegram:用 `t.me/<bot>?start=码` 深链,Bot收到的是 `/start 码`([startPayload]);Pairing后再收到 `/start` 也不当成任务([isStartCommand])。
 */
object ChannelPairing {
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    /** Settings页教User发的Instructions前缀。 */
    const val COMMAND = "!pair"
    /** Pairing code长度:Discord", "Slack 让User手打,6 位;Telegram 放在深链里,9 位。 */
    const val CODE_LENGTH = 6
    const val TELEGRAM_CODE_LENGTH = 9
    const val START = "/start"

    /** Pairing后仍按PairingInstructions处理(不当任务)的前缀:Settings页教的那个,和斜杠写法。 */
    private val COMMAND_PREFIXES = listOf("$COMMAND ", "/pair ")
    /** 收Pairing code时还认的Don’t send符号的写法。 */
    private const val BARE_PREFIX = "pair "

    fun generate(length: Int = CODE_LENGTH, random: Random = SecureRandom().asKotlinRandom()): String =
        buildString(length) { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** Settings页Show", "Copy给User的那句Instructions。 */
    fun command(code: String): String = "$COMMAND $code"

    fun isPairingCommand(text: String): Boolean {
        val t = text.trim()
        return COMMAND_PREFIXES.any { t.startsWith(it, ignoreCase = true) }
    }

    /** 一条Messages里的Pairing code:去掉Instructions前缀(`!pair`", "`/pair`", "`pair`),None前缀就是整条;空Messages为 null。 */
    fun parse(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val prefix = (COMMAND_PREFIXES + BARE_PREFIX).firstOrNull { t.startsWith(it, ignoreCase = true) }
        return if (prefix == null) t else t.substring(prefix.length).trim()
    }

    /** 这条Messages带的是不是 [expected] 这个码(不分LargeSmall写)。 */
    fun matches(text: String, expected: String): Boolean {
        if (expected.isBlank()) return false
        return parse(text)?.equals(expected.trim(), ignoreCase = true) == true
    }

    /** Telegram `/start 码`(or `/start@Bot 码`)里的码;不是 /start or没带码为 null。 */
    fun startPayload(text: String): String? {
        val trimmed = text.trim()
        if (!trimmed.startsWith(START)) return null
        val parts = trimmed.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0]
        if (cmd != START && !cmd.startsWith("$START@")) return null
        return parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** Pairing后收到的 Telegram `/start`(带Don’t send码)是Pairing的回声,不当任务。 */
    fun isStartCommand(text: String): Boolean = startPayload(text) != null || text == START
}
