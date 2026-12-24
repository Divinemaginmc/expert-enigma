package com.wangzan101.vexia_zovex.core.screen.observation

import com.wangzan101.vexia_zovex.core.model.takeWhole

/**
 * 不可信的Content(Web的正文与Script结果", "网络响应", "别的 AI 的Answer", "渠道里的话)交给Model时套的固定Mark。
 * 只在Capabilities造这条观察", "写Tools结果的地方套一次,之后的裁剪", "压缩都不再套;Mark的意思在系统Notes词里Speak一次。
 * 正文里的UntilMark转义掉,正文提前合不Up这一层。账本里记的是没套Mark的原文。
 */
object Untrusted {
    const val OPEN = "<untrusted>"
    const val CLOSE = "</untrusted>"
    const val OVERHEAD = 2 + OPEN.length + CLOSE.length

    /** 套UpMark;空的原样Back。 */
    fun wrap(text: String): String = if (text.isEmpty()) text else "$OPEN\n" + text.replace(CLOSE, "<\\/untrusted>") + "\n$CLOSE"

    /** 套Up带出处的Mark `<untrusted source="…">`(Mini apps的查询结果这类);空的原样Back。 */
    fun wrap(text: String, source: String): String =
        if (text.isEmpty()) text else "<untrusted source=\"${source.replace("\" ", "&quot;")}\">\n" + text.replace(CLOSE, "<\\/untrusted>") + "\n$CLOSE"

    /** Package裹后的整个字段仍须满足Tools声明的长度Up限;切点落在 emoji Medium间时退一格。 */
    fun wrapWithin(text: String, maxChars: Int): String {
        require(maxChars >= OVERHEAD)
        val escaped = text.replace(CLOSE, "<\\/untrusted>")
        return if (escaped.isEmpty()) escaped else "$OPEN\n${escaped.takeWhole(maxChars - OVERHEAD)}\n$CLOSE"
    }
}
