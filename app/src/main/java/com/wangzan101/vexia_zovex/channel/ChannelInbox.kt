package com.wangzan101.vexia_zovex.channel

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.run.ChannelCommands
import com.wangzan101.vexia_zovex.core.run.ChannelInput
import com.wangzan101.vexia_zovex.core.run.ChannelInputSink
import com.wangzan101.vexia_zovex.core.run.ChannelPeer
import com.wangzan101.vexia_zovex.core.run.Delivery
import com.wangzan101.vexia_zovex.i18n.tr
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 渠道收件箱里一条Remember了", "还没确认的Messages。各渠道的存档共用这一种Records。 */
@Serializable
data class PendingChannelMessage(
    val messageId: String,
    val peer: ChannelPeer,
    val text: String,
    val replyToAskId: String? = null,
    /**
     * 只回一条Notes([text] 就是Notes),不起任务:Images没收Down来", "Messages类型Not supported([ChannelInbox.isUnsupported])。
     * 不能让任务带着缺了的Attachments开跑。存档里沿用旧字段名。
     */
    @SerialName("imageFailure") val noticeOnly: Boolean = false,
    /** Null identifies journal records written before image replies were marked explicitly. */
    val requireMatchingAsk: Boolean? = null,
    /**
     * 起任务的那条Messages里还带着收不了的Attachments(Images和Files混在一条Messages里,Images照常起任务):交出任务之前另回这一句。
     * 跟着这条Records一起落盘,重投时和任务一起重来。
     */
    val alsoNotice: String? = null,
)

/**
 * Remote渠道收Messages的通用规则,WeChat", "Telegram", "Discord 都按这里走:
 * - 任务正在等UserAnswer时,NewMessages带Up那个提问的编号,网关才会把它当作Answer而不是New任务;
 * - 没QuotedReply的纯「Stop」Don’t send编号,让它停掉整条线;
 * - 带图的Messages在收图前后提问Use了,就只Accept it,不当Answer;
 * - Images收不Down来", "Messages类型Not supported([isUnsupported])的Messages只回一条 [Delivery.Notice] 再确认,不起任务;
 * - 一条Messages里Images和别的Attachments混在一起时,Images照常起任务,收不了的那几个另回一句Notes([PendingChannelMessage.alsoNotice])。
 *
 * 各渠道只在确认了是已绑定的主人(or群聊开关让收的群里那一方)之后才把Messages交到这里,别人的Messages照旧在渠道里Ignore。
 * 群里每个发言人各有一条线(见 ChannelPeer.group),提问编号", "Stop", "Cancel都只在自己那条线Up,碰不到别人的任务。
 */
class ChannelInbox(
    private val channelId: String,
    private val activeAsk: (String) -> Delivery.Ask?,
    private val reportNotice: suspend (ChannelPeer, Delivery.Notice) -> Unit,
) {
    /** 这条线Up正在等UserInput的提问编号;确认类提问不算(Remote渠道不做确认)。 */
    fun inputAskId(threadId: String): String? =
        activeAsk(threadId)?.takeIf { it.kind == Delivery.Ask.Kind.Input }?.askId

    /** 纯TextMessages该带的提问编号。[quotesMessage]:User是不是QuotedReply了某条Messages。 */
    fun textReplyTo(askId: String?, text: String, quotesMessage: Boolean): String? =
        askId.takeUnless { !quotesMessage && ChannelCommands.isStop(text) }

    /**
     * Vexia Zovex 收不了的Messages:带了Files", "Voice", "Video这类不是Images的Attachments,or者既没字也没图(贴纸", "Location……)。
     * [text] 是渠道拼OKNotes词正文(含Quoted);[hasImages] 带Don’t sendImages(Quoted里的图也算,只用来判断有NoneContent);
     * [otherAttachments] 带Don’t send别的Attachments。
     */
    fun isUnsupported(text: String, hasImages: Boolean, otherAttachments: Boolean): Boolean =
        otherAttachments || (text.isBlank() && !hasImages)

    /** Not supported的Messages回给主人的那句话,按 App CurrentLanguage。 */
    fun unsupportedText(): String = tr(R.string.channel_unsupported_message)

    /**
     * 一条Messages能带多个Attachments的渠道(Discord", "Slack)怎么收这一条:[unsupported] 为真时整条只回Notes", "不起任务;
     * 否则 [alsoNotice] 是交出任务之前要另回的那句:Images和别的Attachments混在一条里时,不让收不了的那几个把Images一起拖Down水,
     * Images照常起任务(同 Telegram Photos里混着Video)。
     *
     * 能放过收不了的Attachments的只有这条Messages自己带的图([ownImages]);Quoted里的图([quotedImages])只在这条Messages本来就能起任务时
     * 作为Context带进去:Reply一条带图的Messages", "自己只发了个Files,整条仍只回Notes,不拿Quoted里的图起一个User没要的任务。
     */
    fun verdict(text: String, ownImages: Boolean, otherAttachments: Boolean, quotedImages: Boolean = false): Pair<Boolean, String?> =
        if (ownImages) false to if (otherAttachments) unsupportedText() else null
        else isUnsupported(text, hasImages = quotedImages, otherAttachments) to null

    suspend fun dispatch(
        pending: PendingChannelMessage,
        sink: ChannelInputSink,
        acknowledge: () -> Unit,
        requireMatchingAsk: Boolean = pending.requireMatchingAsk ?: false,
    ) {
        if (pending.noticeOnly) {
            val notice = Delivery.Notice(
                "$channelId:notice:${pending.peer.threadId}:${pending.messageId}",
                pending.peer.threadId,
                pending.text,
            )
            reportNotice(pending.peer, notice)
            acknowledge()
        } else {
            // 先回那句Notes再交任务,和只回Notes的那条路顺序一样
            pending.alsoNotice?.let {
                reportNotice(pending.peer, Delivery.Notice(
                    "$channelId:notice:${pending.peer.threadId}:${pending.messageId}:attachments", pending.peer.threadId, it,
                ))
            }
            sink.receive(ChannelInput.Text(pending.peer, pending.messageId, pending.text, pending.replyToAskId, requireMatchingAsk))
        }
    }
}
