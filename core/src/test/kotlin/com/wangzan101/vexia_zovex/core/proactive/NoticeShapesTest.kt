package com.wangzan101.vexia_zovex.core.proactive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeShapesTest {
    private fun rec(pkg: String, title: String, text: String) = NoticeRecord("k", pkg, 1, title, text)
    private fun shaped(pkg: String, title: String, text: String) = NoticeShapes.apply(rec(pkg, title, text))

    // 真机Up看到的 QQ 群Notifications:Title「群名(13条NewMessages)」,正文「某人: 那句话」
    @Test fun qqGroup() {
        for (title in listOf("三年2班家长群(13条NewMessages)", "三年2班家长群", "三年2班家长群 (99条以UpNewMessages)")) {
            val r = shaped("com.tencent.mobileqq", title, "王老师: TomorrowDown午三点开家长会")
            assertEquals("三年2班家长群", r.title)
            assertEquals("王老师", r.sender)
            assertEquals("TomorrowDown午三点开家长会", r.text)
            assertEquals(true, r.group)
            assertEquals("王老师: TomorrowDown午三点开家长会", r.said)
        }
        assertEquals("王老师", shaped("com.tencent.tim", "家长群(2条NewMessages)", "王老师: OK").sender)
    }

    // QQ 私聊:正文None「某人: 」,Title就是Other party
    @Test fun qqPrivate() {
        val r = shaped("com.tencent.mobileqq", "张三(2条NewMessages)", "Tomorrow来吗")
        assertEquals("张三", r.title)
        assertNull(r.sender)
        assertEquals("Tomorrow来吗", r.text)
        assertEquals(false, r.group)
        assertEquals("Tomorrow来吗", r.said)
        // 正文带着的Name就是Title的,也是私聊
        val same = shaped("com.tencent.mobileqq", "张三", "张三: Tomorrow来吗")
        assertNull(same.sender)
        assertEquals("Tomorrow来吗", same.text)
        assertEquals(false, same.group)
    }

    // WeChat:正文「[3条]某人: 那句话」;某人就是Title的是私聊,不是的是群
    @Test fun wechat() {
        val private = shaped("com.tencent.mm", "张三", "[3条]张三: Tomorrow来吗")
        assertEquals("张三", private.title)
        assertNull(private.sender)
        assertEquals("Tomorrow来吗", private.text)
        assertEquals(false, private.group)
        val group = shaped("com.tencent.mm", "家长群", "[12条]王老师: Tomorrow开会")
        assertEquals("王老师", group.sender)
        assertEquals("Tomorrow开会", group.text)
        assertEquals(true, group.group)
        // None条数的第一条", "None「某人: 」的(看不出是不是群):只去掉条数,别的不动
        assertEquals("王老师", shaped("com.tencent.mm", "家长群", "王老师: Tomorrow开会").sender)
        val plain = shaped("com.tencent.mm", "WeChat支付", "[2条]You有一笔New的收款")
        assertEquals("You有一笔New的收款", plain.text)
        assertNull(plain.sender)
        assertNull(plain.group)
    }

    // 拆不出来就原样留着:Name太长", "Name里有冒号", "冒号后面None空格", "冒号后面是空的
    @Test fun textThatIsNotSomeoneSayingSomethingIsLeftAlone() {
        val pkg = "com.tencent.mobileqq"
        for (text in listOf("x".repeat(41) + ": YouOK", "URL http://a.b: Take a look", "Time:Tomorrow", "王老师: ", "只有一句话")) {
            val r = shaped(pkg, "家长群", text)
            assertEquals(text, text.trim(), r.text.trim())
            assertNull(text, r.sender)
        }
    }

    // 别的 App 的Notifications不动;带会话样式", "None会话名的(私聊)也不动
    @Test fun otherAppsAndMessagingStyleAreUntouched() {
        val other = rec("com.shop", "订单(2条NewMessages)", "客服: 已发货")
        assertSame(other, NoticeShapes.apply(other))
        val styled = NoticeRecord("k", "com.tencent.mobileqq", 1, "群(2条NewMessages)", "甲: 乙", listOf(NoticeMessage("甲", "乙", 1)), conversation = true)
        assertSame(styled, NoticeShapes.apply(styled))
    }

    // 会话样式的群聊(任何 App):系统把Title写成「会话名: 发言人」,会话名另给。TitleUse成会话名——不然同一个群里每个人Talk都成了另一个会话
    @Test fun messagingStyleGroupsUseTheSystemsConversationName() {
        fun styled(title: String, conv: String?, group: Boolean?, sender: String) = NoticeShapes.apply(NoticeFilter.sanitize(NoticeRecord(
            "k", "org.chat.any", 1, title, "那句话", listOf(NoticeMessage(sender, "那句话", 1)), conversation = true, group = group, conversationTitle = conv)))
        val a = styled("Weekends爬山群: 张三", "Weekends爬山群", true, "张三")
        val b = styled("Weekends爬山群：李四", "Weekends爬山群", true, "李四")
        assertEquals("Weekends爬山群", a.title)
        assertEquals(a.title, b.title)
        assertEquals(true, a.group)
        assertEquals("张三", a.messages.single().sender)
        // 系统没Speak是不是群:有会话名就当群
        assertEquals(true, styled("Weekends爬山群: 张三", "Weekends爬山群", null, "张三").group)
        // Title里的发言人留着,给人和Model看的那一句带Up他
        assertEquals("张三", a.sender)
        assertEquals("李四", b.sender)
        assertEquals("张三: 那句话", a.said)
        assertNull(styled("Weekends爬山群", "Weekends爬山群", true, "张三").sender)
        // 发言人就是会话名的(以Other party的Name当会话名的私聊):不另记
        assertNull(styled("张三: 张三", "张三", false, "张三").sender)
        // 系统Speak不是群", "却有会话名:看不出来(老写法只设会话名不另Speak是群,New写法也能给私聊起会话名),不硬Speak是私聊
        val unsure = styled("备注名: 张三", "备注名", false, "张三")
        assertNull(unsure.group)
        assertEquals("备注名", unsure.title)
        assertEquals(false, unsure.titleIsSpeaker)
        // 群聊却None会话名:Title是发言人,认不了会话,记Up一笔;Title不动
        val nameless = styled("张三", null, true, "张三")
        assertEquals("张三", nameless.title)
        assertTrue(nameless.titleIsSpeaker)
        assertEquals(true, nameless.group)
        // 私聊:None会话名,Title就是Other party
        val p = styled("张三", null, false, "张三")
        assertEquals("张三", p.title)
        assertEquals(false, p.group)
        // 会话名只有空白", "控制字符的当None
        assertEquals("Weekends爬山群: 张三", styled("Weekends爬山群: 张三", " \u200B ", true, "张三").title)
    }

    // 已知的误判(写在Speak明里):QQ 私聊里Other party发来「Time: Tomorrow」这种话,会被当成群里叫「Time」的人Speak的;会话还是算在Other party头Up
    @Test fun knownMisreadKeepsTheConversation() {
        val r = shaped("com.tencent.mobileqq", "张三", "Time: Tomorrow")
        assertEquals("张三", r.title)
        assertEquals("Time", r.sender)
    }

    // 拆OK之后各处看到的:判定的Input", "提醒", "归纳的事件", "收件箱里先后的几段,群里的都带着是谁Speak的,Title是干净的会话名
    @Test fun shapedRecordIsWhatEveryConsumerSees() {
        val r = NoticeShapes.apply(NoticeRecord("k", "com.tencent.mobileqq", 10, "家长群(3条NewMessages)", "王老师: Tomorrow开会"))
        val input = NoticeTriage.buildInput(listOf(TriageItem(r)), "English")
        assertTrue(input, "家长群" in input && "王老师: Tomorrow开会" in input && "条NewMessages" !in input)
        // 群聊还是私聊写给Model看,在不可信那一块外面
        assertTrue(input, input.lines().contains("chat: group"))
        val hints = NoticeHints()
        hints.sync(listOf(r), mapOf("k" to TriageMark.Done(10, TriageVerdict(TriageDecision.Surface, "why"))), true)
        assertEquals("家长群" to "王老师: Tomorrow开会", hints.state.value.list.single().let { it.title to it.text })
        val buffer = LearnBuffer()
        buffer.capture(r)
        val event = buffer.begin("com.tencent.mobileqq").single()
        assertEquals("家长群" to "王老师: Tomorrow开会", event.title to event.text)
        assertEquals(true, event.group)
        assertTrue(NoticeLearn.buildInput("com.tencent.mobileqq", listOf(event), emptyList(), "English").lines().contains("chat: group"))
        val inbox = NoticeInbox()
        inbox.add(r)
        inbox.add(NoticeShapes.apply(NoticeRecord("k", "com.tencent.mobileqq", 20, "家长群(4条NewMessages)", "李老师: 收到")))
        assertEquals(listOf("王老师: Tomorrow开会", "李老师: 收到"), inbox.snapshot().history.getValue("k").map { it.text })
        assertEquals(listOf("家长群", "家长群"), inbox.snapshot().history.getValue("k").map { it.title })
        // 同一个群不同条数的Title算出同一个联系人
        assertEquals(
            ContactIdentity.of("com.tencent.mobileqq", "k", "家长群(3条NewMessages)")!!.id,
            ContactIdentity.of(r.packageName, r.key, r.title)!!.id,
        )
    }
}
