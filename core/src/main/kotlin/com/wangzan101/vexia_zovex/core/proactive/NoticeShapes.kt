package com.wangzan101.vexia_zovex.core.proactive

/**
 * 把一条ChatNotifications理成后面都认的Look:[NoticeRecord.title] 是会话的Name(人or群),[NoticeRecord.sender] 是群里Talk的人,
 * [NoticeRecord.text] 只剩那句话,[NoticeRecord.group] Speak这是不是群。未读条数不是Content,去掉。纯函数,在清洗
 * ([NoticeFilter.sanitize])之后", "进收件箱之前做一次,后面的判定", "提醒", "归纳", "联系人都用理OK。
 *
 * 带会话样式的Notifications(任何 App):会话名", "是不是群都Listen系统的([styled]),不看是哪家 App。
 *
 * None系统会话样式的,有几个Chat App 把「哪个会话", "谁Speak的", "第几条」都挤在Title和正文里,这里按各家的写法拆开。
 * 只拆在真机Up见过写法的那几家;别的 App 不猜——猜错了会把不是Chat的Notifications拆出一个「发言人」来。
 *
 * 各家的写法(只看结构,不看Content):
 * - QQ 群:真机Up看到的,Title「群名(13条NewMessages)」,正文「某人: 那句话」。
 * - QQ 私聊:**没在真机Up看到过**,按「Title是Other party", "正文None『某人: 』」猜的。
 * - WeChat私聊:真机Up看到的,Title是Other party,正文「[3条]某人: 那句话」,「某人」就是Title。
 * - WeChat群:**没在真机Up看到过**,按「Title是群名", "正文里的『某人』不是Title」猜的。
 * 猜的两种要在真机Up核实;核实前拆错的后果是那一条的Talk人", "群/私聊标错。
 * 带会话样式的Notifications", "别的 App 的Notifications原样不动。App Change了写法", "or遇到没见过的写法时,拆不出来就原样留着,不猜。
 *
 * 已知的误判:私聊里Other party发来的话本身是「Time: Tomorrow」这种Look(QQ 私聊正文None前缀),会被当成群里一个叫「Time」的人Speak的。
 * 只影响这一条Show成谁Speak的,不影响它算在哪个会话Up。
 */
object NoticeShapes {
    private val QQ = setOf("com.tencent.mobileqq", "com.tencent.tim", "com.tencent.qqlite", "com.tencent.mobileqqi")
    private const val WECHAT = "com.tencent.mm"

    /** WeChat正文开头的「[3条]」。 */
    private val UNREAD_PREFIX = Regex("^\\[[0-9]+条\\]\\s*")
    /** 「某人: 那句话」:Name不长", "里面None冒号。 */
    private val SAID = Regex("^([^:：]{1,40}): (.+)$")

    fun apply(r: NoticeRecord): NoticeRecord = when {
        // 带会话样式的自己就分得清谁Speak了什么;会话的NameChange成系统给的那个
        r.conversation || r.messages.isNotEmpty() -> styled(r)
        r.packageName in QQ -> chat(r, ContactIdentity.withoutUnreadCount(r.title), r.text, privateWithoutPrefix = true)
        r.packageName == WECHAT -> chat(r, r.title, UNREAD_PREFIX.replace(r.text, " "), privateWithoutPrefix = false)
        else -> r
    }

    /**
     * 会话样式的群聊:系统把NotificationsTitle写成「会话名: 发言人」(发言人取最New一条Messages的),会话名另放在一个字段里。
     * 拿Title当会话名的话,同一个群里每个人Talk都成了另一个「会话」。有会话名就用它当Title,Title里的发言人放到 [NoticeRecord.sender]
     * (提醒", "判定里的那一句带Up是谁Speak的)。
     *
     * 是不是群:系统Speak是就是;系统没Speak", "有会话名的当群(老写法里会话名只给群聊设)。系统Speak不是", "却有会话名的看不出来——
     * 老的写法只设会话名", "不另Speak是群,New的写法也可以给私聊起会话名——留给Model判断,不硬Speak是私聊。
     *
     * None会话名:私聊的Title本来就是Other party,不动。群聊(系统Speak是群)的Title是最New一条的发言人,认不了会话,记Up一笔。
     */
    private fun styled(r: NoticeRecord): NoticeRecord {
        val name = r.conversationTitle?.trim().orEmpty()
        if (name.isEmpty()) return if (r.group == true) r.copy(titleIsSpeaker = true) else r
        val rest = r.title.trim().removePrefix(name).trimStart()
        val speaker = if (rest.startsWith(":") || rest.startsWith("：")) rest.drop(1).trim() else " "
        // 发言人就是会话名的(以Other party的Name当会话名的私聊)不另记,和 [chat] 里一样
        return r.copy(title = name, sender = speaker.takeIf { it.isNotEmpty() && it != name }, group = if (r.group == false) null else true)
    }

    /**
     * [title]", "[text] 是去掉了未读条数的。正文是「某人: 那句话」时:某人就是Title的是私聊,不是的是群里的某人。
     * 正文None这个Look时:[privateWithoutPrefix] 的 App(QQ)当私聊;别的看不出来。
     */
    private fun chat(r: NoticeRecord, title: String, text: String, privateWithoutPrefix: Boolean): NoticeRecord {
        val m = if (title.isBlank()) null else SAID.matchEntire(text)
        val name = m?.groupValues?.get(1)?.trim().orEmpty()
        return when {
            m == null || name.isEmpty() -> r.copy(title = title, text = text, sender = null, group = if (privateWithoutPrefix && title.isNotBlank()) false else null)
            name == title.trim() -> r.copy(title = title, text = m.groupValues[2].trim(), sender = null, group = false)
            else -> r.copy(title = title, text = m.groupValues[2].trim(), sender = name, group = true)
        }
    }
}
