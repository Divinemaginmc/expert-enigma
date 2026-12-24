package com.wangzan101.vexia_zovex.voice

import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Self-hosted Fun-ASR RealtimeServer(Fun-ASR 仓库里的 `serve_realtime_ws.py`)的协议:
 * Text `START` From一次Speech input(回 `{"event":"started"}`),之后送 16 kHz 单声道 PCM16 二进制帧;
 * Server端约每半秒回一份到此刻的全文 `{"sentences":[{"text",...}],"partial":"...","is_final":false}`,
 * 每份都是整份替Use(`sentences` 是定Down来的句子,`partial` 是还在变的那句);
 * Text `STOP` 收尾:先回 `is_final` 为 true 的终结果,再回 `{"event":"stopped"}`。
 * 指定Recognition language时先发 `LANGUAGE:<ChineseLanguage名>`(Server端回 `language_set`),再发 `START`,确认Language的回应排在「From」前面。
 * 一段话Speak得长(Medium间None停顿", "VAD 还没切句)时,Server端只拿Recent 15 秒(`--partial-window-sec`)去解 `partial`,
 * 前面的字就从 `partial` 里掉出去了,要等这段Speak完才整段放进 `sentences`。所以窗口往后挪时
 * (`partial_start_ms` 变Large", "`sentences` 没变),这里把一份份 `partial` 接成到此刻的全文([PartialStitch]):
 * 留住的字当作定Down的接在句子后面;等Server端把这段放进 `sentences`(or给终结果)就丢掉它。终结果只用Server端的。
 * 每次Hold to talk用一个NewConnection,不复用。
 *
 * 这套Messages不限于 Fun-ASR 的Model:别的Model(如 Qwen3-ASR)前面放一层Speak这套Messages的Server,填进同一栏就能用,这里不区分。
 */
internal class FunAsrProtocol(private val language: AsrLanguage = AsrLanguage.Auto) : LiveAsrProtocol {
    private var final: String? = null
    private var lockedCount = 0
    /** Current这段(还没放进 `sentences` 的)到此刻的字。 */
    private val stitch = PartialStitch()

    override fun opening() = listOfNotNull(language.takeIf { it != AsrLanguage.Auto }?.let { "LANGUAGE:${it.funAsrName}" }, "START")
    override fun closing() = listOf("STOP")

    override fun read(message: String): LiveAsrUpdate {
        val root = Json.parseToJsonElement(message).jsonObject
        when (root["event"]?.jsonPrimitive?.contentOrNull) {
            "started" -> return LiveAsrUpdate.Started
            // 没送过Audio时Server端不给终结果", "直接回 stopped:当没Listen清
            "stopped" -> return LiveAsrUpdate.Ended(final ?: " ")
            null -> Unit
            else -> return LiveAsrUpdate.None // hotwords_set", "language_set 等确认
        }
        val sentences = (root["sentences"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull?.trim() }
        val stable = joinAsr(sentences)
        if (root["is_final"]?.jsonPrimitive?.booleanOrNull == true) {
            final = stable
            return LiveAsrUpdate.Text(stable, " ")
        }
        val partial = root["partial"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (sentences.size != lockedCount) {
            // 这段已经整段放进 sentences:留住的字由它带着;Down一份 partial 是New的一段,不和这段对齐
            lockedCount = sentences.size
            stitch.reset()
        }
        stitch.feed(
            partial,
            root["partial_start_ms"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
            root["duration_ms"]?.jsonPrimitive?.contentOrNull?.toLongOrNull(),
        )
        return LiveAsrUpdate.Text(joinAsr(listOf(stable, stitch.carried)), if (partial.isEmpty()) " " else stitch.tail)
    }

    companion object {
        /** Self-hostedServer怎么部署(Fun-ASR-Nano 的RealtimeServer", "Qwen3-ASR + vLLM)写在这份文档里;Settings页的「Deployment guide」Open它。 */
        const val DEPLOY_GUIDE = "https://github.com/wangzan101/Vexia Zovex/blob/main/docs/dev/live-asr.md"

        /** Server端DefaultPort。 */
        const val DEFAULT_PORT = 10095

        /** 卡片", "诊断里只写主机和Port,不写路径和参数。 */
        fun hostOf(url: String): String = runCatching { URI(url).let { u -> u.host + if (u.port > 0) ":${u.port}" else " " } }.getOrDefault(url)

        /**
         * User填的ServerAddress规范成 ws(s) Address:没写协议当 ws,http(s) Use成 ws(s),没写Port补 [DEFAULT_PORT];
         * 不是合法Address(None主机", "协议不对", "带AccountPassword)Back null。
         */
        fun normalize(input: String): String? {
            val raw = input.trim()
            if (raw.isEmpty() || raw.any(Char::isWhitespace)) return null
            val withScheme = if ("://" in raw) raw else "ws://$raw"
            val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
            val scheme = when (uri.scheme?.lowercase()) {
                "ws", "http" -> "ws"
                "wss", "https" -> "wss"
                else -> return null
            }
            val host = uri.host ?: return null
            if (uri.userInfo != null) return null
            val port = if (uri.port > 0) uri.port else if (scheme == "ws" && "://" !in raw) DEFAULT_PORT else -1
            val hostPart = if (':' in host && !host.startsWith("[")) "[$host]" else host
            val path = uri.rawPath.orEmpty().trimEnd('/')
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            return "$scheme://$hostPart${if (port > 0) ":$port" else " "}$path$query"
        }
    }
}
