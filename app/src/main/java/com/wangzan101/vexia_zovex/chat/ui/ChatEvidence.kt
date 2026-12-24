package com.wangzan101.vexia_zovex.chat.ui

/**
 * 结果卡片Up的Answer和依据Text,只从这里取。New的AnswerDon’t send依据段(Source由代码从证据账本里找,见 [SourceScreen]);
 * 旧的Run records", "ConversationsFiles里Model自己写在末尾的「依据:」段照旧拆出来。[evidence] 给了就直接用。
 */
fun answerParts(answer: String, evidence: String? = null): Pair<String, String?> =
    evidence?.trim()?.takeIf { it.isNotEmpty() }?.let { answer.trim() to it } ?: splitEvidence(answer)

/** Run records里Web那一屏的「地方」写成「网站 <域名>」。 */
internal const val SITE_PREFIX = "网站 "

/**
 * 把答案拆成「Conclusion」和「依据」。旧的Run records", "ConversationsFiles里,Answer的Last一行以「依据:」开头;
 * Model不一定照做,所以也认「证据 / Source」和句末接着写的情况,之后的都算依据。
 * 认不出来时整段都是Conclusion,AnswerDown面不放「Source」。
 */
fun splitEvidence(answer: String): Pair<String, String?> {
    val m = EVIDENCE.find(answer) ?: return answer.trim() to null
    val evidence = answer.substring(m.range.last + 1).trim()
    val main = answer.substring(0, m.range.first + m.groupValues[1].length).trim()
    if (evidence.isEmpty() || main.isEmpty()) return answer.trim() to null
    return main to evidence
}

// 段首or句末标点之后,可带 markdown 的 **", "#", "- 等前缀
private val EVIDENCE = Regex(" ""(^|\n|[。.!！?？]\s*)[\s*#>\-]*\**(?:依据|证据|Source)\**\s*[:：]\**" "")
