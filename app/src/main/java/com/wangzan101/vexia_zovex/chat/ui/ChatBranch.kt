package com.wangzan101.vexia_zovex.chat.ui

import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.miniapp.PageValues
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage

/**
 * 第 [turn] 轮(0 起)此刻能不能作为分支点:轮次在范围内", "这一轮已经Until", "ConversationsNone被挡住([blocked]:有任务在跑orQueue", "
 * 正在删", "Input框正忙等,由Calls方算OK)。Menu显不Show「Branch from here」和点了之后做不做,都只看它。
 */
internal fun canBranchAt(exchanges: List<Exchange>, turn: Int, blocked: Boolean): Boolean =
    !blocked && turn in exchanges.indices && exchanges[turn].status.branchable

/** 第 [turn] 轮此刻能不能「Ask again from here」,也能不能原地Edit", "Edit后Resend:能分支([canBranchAt]),而且这一轮UserSpeak的话不是空的。Menu和动作都只看它。 */
internal fun canRetryAt(exchanges: List<Exchange>, turn: Int, blocked: Boolean): Boolean =
    canBranchAt(exchanges, turn, blocked) && exchanges[turn].goal.isNotBlank()

/** Messages键 `<prefix><轮次>` 里的轮次;不是这一类Messages时为 null。 */
private fun turnOf(key: String, prefix: String): Int? =
    if (key.startsWith(prefix)) key.removePrefix(prefix).toIntOrNull() else null

/** 只认这条Answer自己的DoneStatus，后面还有任务在跑也能读。 */
internal fun readableReply(exchanges: List<Exchange>, key: String): Boolean {
    val turn = turnOf(key, "r") ?: return false
    val done = exchanges.getOrNull(turn)?.status as? ExchangeStatus.Done ?: return false
    return done.answer.isNotBlank()
}

/**
 * Long-pressing的这条Messages能不能作为分支点:只有 Vexia Zovex 的Answer(`r<轮次>`)且 [canBranchAt] 成立时Back轮次,否则 null。
 * User的话", "插话", "Status卡", "过程行都不算。
 */
internal fun branchableTurn(exchanges: List<Exchange>, key: String, blocked: Boolean): Int? =
    turnOf(key, "r")?.takeIf { canBranchAt(exchanges, it, blocked) }

/** 这一轮已经Until(OK", "Error", "被Stop都算);在跑", "Needs you", "Queue的不算。 */
internal val ExchangeStatus.branchable: Boolean
    get() = when (this) {
        is ExchangeStatus.Done, is ExchangeStatus.Failed, is ExchangeStatus.Cancelled -> true
        else -> false
    }

/** 「Ask again from here」的结果:New chat编号", "预填的Text", "原Messages是否带了要重NewAdd的Attachments/屏幕。 */
data class BranchRetry(
    val conversationId: String,
    val prefill: String,
    val needsReattach: Boolean,
    val failures: List<com.wangzan101.vexia_zovex.chat.RetryAttachmentResult> = emptyList(),
    val screenNeedsReattach: Boolean = false,
)

/**
 * Long-pressing的是哪条User自己的话能「Ask again from here」:`u<轮次>` 且 [canRetryAt] 成立时Back轮次,否则 null。
 * 插话(`m…`)", "Answer", "Status卡都不算。
 */
internal fun retryableTurn(exchanges: List<Exchange>, key: String, blocked: Boolean): Int? =
    turnOf(key, "u")?.takeIf { canRetryAt(exchanges, it, blocked) }

/** 原来那句话里能重New问的Text:去掉WebSpeak明", "Quoted", "Attachments行和屏幕行;只发了Attachments/屏幕时为空。 */
internal fun retryText(raw: String): String =
    UserScreenMessage.parse(AttachmentMessage.parse(QuoteMessage.words(AttachedPage.words(PageValues.plain(raw)))).words).words.trim()

/** 原话带了Attachmentsor屏幕:重New问时不会Automatic带Up,界面据此Notes重NewAdd。 */
internal fun needsReattach(raw: String): Boolean {
    val attached = AttachmentMessage.parse(QuoteMessage.words(AttachedPage.words(raw)))
    return attached.hasAttachments || UserScreenMessage.parse(attached.words).hasScreen
}

/**
 * Decomposes a sent user message `goal` into its editable text + quote and any attached
 * web-page / attachment / screen metadata that must be preserved across in-place edits.
 */
internal data class EditableMessageParts(
    val page: AttachedPage.Page?,
    val quote: QuoteMessage.Quotes?,
    val files: List<Pair<String, String>>,
    val screens: List<String>,
    val words: String,
) {
    val hasNonTextPayload: Boolean
        get() = page != null || files.isNotEmpty() || screens.isNotEmpty()

    fun canSave(newWords: String): Boolean = newWords.trim().isNotEmpty() || hasNonTextPayload

    /**
     * Edit界面把Quoted放在待发列表里(可以写批注", "可以有多段):按 [QuoteMessage.compose] 的多段写法拼回,
     * 存Down的话才读得回来;只有一段", "None批注时和单条的写法逐字节一致。
     */
    fun compose(newWords: String, newQuotes: QuoteMessage.Quotes?): String {
        var body = screens.foldRight(PageValues.plain(newWords).trim()) { id, acc -> UserScreenMessage.compose(id, acc) }
        if (files.isNotEmpty()) body = com.wangzan101.vexia_zovex.core.agent.AttachmentLines.compose(body, files)
        body = if (newQuotes != null) QuoteMessage.compose(newQuotes, body) else body
        if (page != null) body = AttachedPage.compose(page, body)
        return body
    }

    /** Don’t sendAttachments行的这句话(Resend时Attachments另走带AttachmentsSend,由它把Files行接回去)。 */
    fun withoutFiles(): String = copy(files = emptyList()).compose(words, quote)

    companion object {
        fun canSave(rawGoal: String, newWords: String): Boolean = parse(rawGoal).canSave(newWords)

        fun parse(raw: String): EditableMessageParts {
            val paged = AttachedPage.parse(raw)
            val quoted = QuoteMessage.parseQuotes(paged.words)
            val attached = com.wangzan101.vexia_zovex.core.agent.AttachmentLines.parse(quoted.words)
            val screened = UserScreenMessage.parse(attached.words)
            return EditableMessageParts(
                page = paged.page,
                quote = quoted.quotes,
                files = attached.files,
                screens = screened.screens,
                words = PageValues.plain(screened.words),
            )
        }
    }
}
