package com.wangzan101.vexia_zovex.core.safety.verify

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/**
 * Answer的一处Source:指回证据账本里的一条观察([obsId],见 [com.wangzan101.vexia_zovex.core.screen.observation.Observation.id]),
 * 不论它是什么(一个界面", "一页", "一个Files", "一段命令Output", "一段Reply)。
 * [kind] 是观察的种类([com.wangzan101.vexia_zovex.core.screen.observation.ObsKind.wire];旧Records里是 screen / web / app_ai / output / fact);
 * [source] 是给出它的Capabilities(旧RecordsNone);[place] 是在哪里读的(App Package名", "「网站 域名」orURL", "命令orFiles),[title] 是那一页自己的Title;
 * [step] 是第几步读的;[mediaIds] 是那一步存Down的画面编号(None为空)。
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class AnswerSource(
    @JsonNames("entryId") val obsId: Int, val kind: String, val place: String?, val title: String?, val step: Int,
    val mediaIds: List<Int> = emptyList(), val source: String? = null,
)

/** Answer的Source由代码找,不靠Model写:证据账本里Answer的事实对得Up的那几条观察。 */
object AnswerSources {
    /** 至多列这么多处。 */
    const val MAX = 6

    /**
     * [media] 是每一步存Down的画面编号(步 → 编号)。Answer里有对得Up的事Realtime列出这些观察;
     * Answer里None可对的事实(「On蓝牙」)时用Last一条观察,那是AnswerSpeak的那个结果所在的地方。什么也没读过时为空。
     */
    fun of(ledger: EvidenceLedger, goal: String, answer: String, media: Map<Int, List<Int>>): List<AnswerSource> {
        val hits = ledger.supporting(goal, answer).ifEmpty { listOfNotNull(ledger.all.lastOrNull()) }
        return hits.map { AnswerSource(it.id, it.kind.wire, it.where, it.title, it.step, media[it.step].orEmpty(), it.source) }
            .takeLast(MAX)
    }
}
