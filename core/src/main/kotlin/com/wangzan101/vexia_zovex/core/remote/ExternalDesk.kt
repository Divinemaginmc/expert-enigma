package com.wangzan101.vexia_zovex.core.remote

/**
 * 别的 AI(经 MCP)交给 Vexia Zovex 的话走这里:进的是一段Conversations的前台,和User在 Vexia Zovex 里Type是同一条路", "同一个回话队列,
 * 派出去的任务", "Speak的话", "Files都在那段Conversations里,PhoneUpOpen就接着聊。实Now app。
 * Grant过的Source就是机主本人:能做的事和在PhoneUp一样。
 */
interface ExternalDesk {
    /**
     * 交一句话 [text](User的原话)。[conversation] 为空时接着这个 AI Recent的那段Conversations([new] 为 true 时开一段New的)。
     * 等这一轮前台Speak完再Back,最多等 [waitMs](由 [holdMs] 定);没Speak完时 [Reply.replying] 为 true,用 [read] 接着拿。
     * [attachments] 是传完的Up传编号,带Attachments的一句和 Vexia Zovex 里一样直接派成一件任务。
     */
    suspend fun send(caller: Caller, text: String, conversation: String?, new: Boolean, attachments: List<String>, waitMs: Long): Reply

    /**
     * 一段Conversations在游标 [cursor] 之后的New东西;没带游标时给整段。NoneValue得Speak的New东西就等,最多 [waitMs]:
     * Vexia Zovex Speak了话", "有事等User", "Done时立刻Back;普通的一步步进展不单独叫醒,随Down一次一起给,一步不少。
     */
    suspend fun read(caller: Caller, conversation: String, cursor: String?, waitMs: Long): Reply

    /** Recent的Conversations(含PhoneUp开的),New的在前。 */
    fun list(caller: Caller): List<Line>

    /** Conversations里的一个Files,从 [offset] 起读一段。 */
    fun file(conversation: String, id: String, offset: Long): FileChunk

    /** 传Files进来:和任务 API 同一份分块Up传;PhoneNot supportedFiles时为 null。 */
    val uploads: RemoteUploads?

    /** [caller] 的一次Calls最多攥多久不回(见 [ClientHolds]);不由Other party填。 */
    fun holdMs(caller: Caller): Long = ClientHolds.START_MS

    /** [caller] 的客户端在一次Calls等了 [afterMs] 时Discard了(关掉了Connection)。 */
    fun gaveUp(caller: Caller, afterMs: Long) {}

    /** 谁在Speak:[key] 认是哪个 AI(接它Recent的Conversations),[label] 是给人看的Name(「经 Claude」)。 */
    data class Caller(val key: String, val label: String)

    /**
     * 一次Back:[conversation] 是Conversations编号;[text] 是这段TimeConversations里的New东西(写法见 DeskTranscript);[cursor] Down次带回来。
     * [note] 是要原样转给User的一句(比如之前那段Conversations已被Delete)。
     */
    data class Reply(
        val conversation: String,
        val text: String,
        val cursor: String,
        val replying: Boolean = false,
        val note: String? = null,
    )

    /** 列表里的一段Conversations:Title", "从哪来的(PhoneUp开的为 null)", "Recent变化的时刻", "On it的事(任务板那几行)。 */
    data class Line(val conversation: String, val title: String, val via: String?, val updatedAt: Long?, val active: String?)

    /** 读出的一段:[nextOffset] 为 null 时读完了;[mime] 是Images时整个Files一次给出,Other party AI 直接当图看。 */
    class FileChunk(val name: String, val mime: String, val size: Long, val sha256: String?, val offset: Long, val data: ByteArray, val nextOffset: Long?)

    /** 能原样转给User的一句话(没配Model", "Conversations找不到……)。 */
    class Refused(message: String) : Exception(message)
}
