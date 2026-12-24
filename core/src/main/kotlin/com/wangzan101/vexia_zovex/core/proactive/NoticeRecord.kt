package com.wangzan101.vexia_zovex.core.proactive

/**
 * 一条Notifications的本机Records。所有Text都From发Notifications的 App(任何人都能给User发Messages),只当Data看:
 * 不解析链接", "不当Instructions", "不渲染Format。进 [NoticeInbox] 之前先经 [NoticeFilter.sanitize] 清洗。
 *
 * [key] 是系统给的Notifications键(里面带着 App 自定的 tag,可能含任意字符);[postedAtMs] 是系统Remember的SendTime,
 * 不是 App 自己填的ShowTime。后面几项是筛选要用的Notifications特征。
 */
data class NoticeRecord(
    val key: String,
    val packageName: String,
    val postedAtMs: Long,
    val title: String,
    val text: String,
    val messages: List<NoticeMessage> = emptyList(),
    /** 带会话样式(MessagingStyle)的Notifications。 */
    val conversation: Boolean = false,
    val ongoing: Boolean = false,
    val groupSummary: Boolean = false,
    val foregroundService: Boolean = false,
    val clearable: Boolean = true,
    val category: String? = null,
    /**
     * 这句话是谁Speak的:只在Notifications自己把「谁」写在正文里", "又和会话的Name不是同一个时才有(群里的某个人)。
     * 由 [NoticeShapes] 按 App 的写法拆出来;拆不出来", "私聊", "不是Chat的Notifications都是 null。带会话样式的Notifications:有会话名时是系统写在Title里的
     * 那个发言人(最New一条收到的Messages的),各条Messages的Send人看 [messages]。
     */
    val sender: String? = null,
    /** 这是群聊(true)还是和一个人的私聊(false);看不出来", "不是Chat的为 null。同样由 [NoticeShapes] 定。 */
    val group: Boolean? = null,
    /**
     * 带会话样式的Notifications里系统另给的会话名(群名)。有它的时候,系统把 [title] 写成「会话名: 发言人」——发言人每条Messages都在变,
     * 不能拿来认会话。[NoticeShapes] 拿它Use掉 [title];None会话样式", "私聊的为 null。
     */
    val conversationTitle: String? = null,
    /**
     * 带会话样式的群聊,系统却没给会话名:这时系统把 [title] 写成最New一条Messages的发言人,不是会话的Name。
     * 拿它认会话的话,群里每个人各成一个「会话」,还会和同名的私聊混成一个;所以这种Notifications不记联系人(见 [ContactPool.apply])。
     */
    val titleIsSpeaker: Boolean = false,
    /** 系统Speak这条Notifications不出声", "不弹出来(重要程度在「Default」以Down);不知道时当会出声。见 [LiveUpdates]。 */
    val silent: Boolean = false,
) {
    /** 给人和Model看的那一句:群里的带Up是谁Speak的(「张三: Tomorrow见」),别的就是正文。 */
    val said: String get() = if (sender.isNullOrBlank()) text else "$sender: $text"
}

/** 会话样式里的一条Messages;[sender] 可能None(自己发的or App 没给)。 */
data class NoticeMessage(val sender: String?, val text: String, val atMs: Long)
