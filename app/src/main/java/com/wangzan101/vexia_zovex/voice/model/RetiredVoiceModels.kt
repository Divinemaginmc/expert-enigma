package com.wangzan101.vexia_zovex.voice.model

import java.net.URI
import java.time.LocalDate

/**
 * Providers已宣布Down线的Speech models,两类:
 * - [table]:旧 id → 官方替代 id,按请求的主机和Capabilities分开。VoiceDirectory加载时把存着的旧 id 一次Use掉
 *   ([VoiceCatalogStore.retireModels]);发请求前再按这张表Use一遍(转写", "Live call),兜住还没进Directory的旧Configuring。
 *   替代走另一个Read aloudAPI type的,[Retirement.ttsProtocol] 写NewAPI type,迁移时Read aloudConfiguring一起Use过去。
 * - [shutdowns]:同一API typeUpNone替代", "到期整条停掉的Model。到期前照常用;到期后Directory里去掉这项Capabilities,
 *   选着它的退回Built in(Read aloud退回系统Read aloud),并RememberName给Speech models页Notes一次;预设和ChatAccount派生也不再提供。
 * 以后再有ModelDown线往这两张表里续加。
 */
object RetiredVoiceModels {
    data class Retirement(
        val host: String, val capability: VoiceCapability, val from: String, val to: String,
        /** 替代Model的Read aloudAPI type;null 表示和旧Model同一API type,只Use id。 */
        val ttsProtocol: TtsProtocol? = null,
    )

    /** [host] Up做 [capability] 的 [ids] 从 [date] 起停用,同一API typeNone替代。 */
    data class Shutdown(val host: String, val capability: VoiceCapability, val ids: Set<String>, val date: LocalDate)

    const val OPENAI_HOST = "api.openai.com"

    /** Source:https://developers.openai.com/api/docs/deprecations */
    val table: List<Retirement> = buildList {
        // 2027-02-26 Down线;gpt-live-transcribe 是独立的Realtime转写会话,Vexia Zovex 的整段Up传走 gpt-transcribe
        listOf("gpt-4o-transcribe", "gpt-4o-mini-transcribe", "gpt-4o-mini-transcribe-2025-12-15", "whisper-1").forEach {
            add(Retirement(OPENAI_HOST, VoiceCapability.STT, it, "gpt-transcribe"))
        }
        // 2027-01-20 Down线
        listOf("gpt-realtime", "gpt-realtime-2025-08-28").forEach {
            add(Retirement(OPENAI_HOST, VoiceCapability.REALTIME, it, "gpt-realtime-2.1"))
        }
        listOf("gpt-realtime-mini", "gpt-realtime-mini-2025-12-15", "gpt-realtime-mini-2025-10-06").forEach {
            add(Retirement(OPENAI_HOST, VoiceCapability.REALTIME, it, "gpt-realtime-2.1-mini"))
        }
        // 2027-01-06 Down线;官方替代 gpt-realtime-2.1-mini Not supported /v1/audio/speech,Read aloudChange走 Realtime
        listOf("gpt-4o-mini-tts", "gpt-4o-mini-tts-2025-03-20", "gpt-4o-mini-tts-2025-12-15", "tts-1", "tts-1-hd").forEach {
            add(Retirement(OPENAI_HOST, VoiceCapability.TTS, it, "gpt-realtime-2.1-mini", TtsProtocol.OpenAiRealtimeSpeech))
        }
    }

    /** NowNone到期停用", "又None替代的Model;以后有了往这里加。 */
    val shutdowns: List<Shutdown> = emptyList()

    /** [id] 在 [host] Up做 [capability] 到 [today] 是否Paused(None替代)。 */
    fun shutDown(
        host: String?, capability: VoiceCapability, id: String, today: LocalDate = LocalDate.now(), list: List<Shutdown> = shutdowns,
    ): Boolean {
        if (host == null) return false
        return list.any {
            it.capability == capability && id in it.ids && it.host.equals(host, ignoreCase = true) && !today.isBefore(it.date)
        }
    }

    /** [id] 在 [host] Up做 [capability] 已Down线时的那条替代;不在表里Back null。 */
    fun retirement(host: String?, capability: VoiceCapability, id: String): Retirement? {
        if (host == null) return null
        return table.firstOrNull { it.capability == capability && it.from == id && it.host.equals(host, ignoreCase = true) }
    }

    /** [id] 在 [host] Up做 [capability] 已Down线时的替代 id;不在表里Back null。 */
    fun replacement(host: String?, capability: VoiceCapability, id: String): String? = retirement(host, capability, id)?.to

    /** 表里有None这个 id(不看主机);用来省掉不相干Model的主机查询。 */
    fun listed(capability: VoiceCapability, id: String, list: List<Shutdown> = shutdowns): Boolean =
        table.any { it.capability == capability && it.from == id } || list.any { it.capability == capability && id in it.ids }

    /** Down线了Use成替代 id,否则原样。 */
    fun current(host: String?, capability: VoiceCapability, id: String): String = replacement(host, capability, id) ?: id

    /** Endpoint(https / wss 都行)的主机;解析不了Back null。 */
    fun hostOf(url: String): String? = runCatching { URI(url.trim()).host }.getOrNull()
}
