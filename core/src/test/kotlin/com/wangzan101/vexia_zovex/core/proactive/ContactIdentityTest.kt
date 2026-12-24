package com.wangzan101.vexia_zovex.core.proactive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactIdentityTest {
    private val pkg = "com.chat"
    private fun id(key: String, title: String, s: ContactIdStrategy) = ContactIdentity.of(pkg, key, title, s)!!.id

    // Now只看会话名:Notifications键不是一个会话一个(有的 App 的Notifications id 顺着往Up加),同一个群Use了键还是同一个联系人
    @Test fun defaultLooksAtTheConversationNameOnly() {
        assertEquals(ContactIdStrategy.Title, LearnTuning.CONTACT_ID)
        val ids = (512..521).map { ContactIdentity.of(pkg, "0|com.chat|$it|null|10234", "三年2班家长群(${it - 500}条NewMessages)")!!.id }
        assertEquals(1, ids.toSet().size)
        assertTrue(ids.first().startsWith("t"))
        // 不同的会话", "不同的 App 还是分得开
        assertNotEquals(ids.first(), ContactIdentity.of(pkg, "0|com.chat|512|null|10234", "三年3班家长群")!!.id)
        assertNotEquals(ids.first(), ContactIdentity.of("com.other", "0|com.chat|512|null|10234", "三年2班家长群")!!.id)
    }

    // 身份和Show名出自同一个字符串:存着的联系人只有Show名,从它算出来的身份要和NewNotifications的一样(很长的Name也是)
    @Test fun aStoredNameGivesTheSameIdentityAsTheLiveTitle() {
        for (title in listOf("三年2班家长群", "三年2班家长群(12条NewMessages)", "三年2班家长群（99+条NewMessages）", "  Alice\u0000  Bob  ", "很长的群名".repeat(30), "x".repeat(300) + "(3条NewMessages)")) {
            val live = ContactIdentity.of(pkg, "k1", title)!!
            val stored = ContactIdentity.conversationName(title)
            assertTrue(title, stored.length <= LearnTuning.CONTACT_NAME_MAX)
            assertEquals(title, live.id, ContactIdentity.ofStored(pkg, stored))
            assertEquals(title, live.id, ContactIdentity.ofStored(pkg, live.name!!))
        }
        // 以前的算法只有Show名算不出来
        assertNull(ContactIdentity.ofStored(pkg, "Alice", ContactIdStrategy.KeyAndTitle))
    }

    // 真机Up看到的:会话名结尾括号里的数会变(「群名（1,234）」过一会儿是「群名（1,236）」)。认会话时不看它;Show名里留着
    @Test fun aTrailingBracketedNumberDoesNotSplitTheConversation() {
        val s = ContactIdStrategy.Title
        val ids = listOf("Weekends爬山群（1,234）", "Weekends爬山群（1,236）", "Weekends爬山群 (987)", "Weekends爬山群(99+)", "Weekends爬山群").map { id("k", it, s) }
        assertEquals(1, ids.toSet().size)
        assertEquals("Weekends爬山群（1,234）", ContactIdentity.displayName("Weekends爬山群（1,234）"))
        // Name加Up那个数刚OK超过Show名的Up限(括号被截掉一半)时也一样认
        val long = "群".repeat(LearnTuning.CONTACT_NAME_MAX - 4)
        assertEquals(id("k", long, s), id("k", "$long（1,234）", s))
        assertEquals(id("k", long, s), id("k", "$long（1,301）", s))
        // Name本身就比Up限长的:只看开头那一段,后面带Don’t send数都一样
        val longer = "群".repeat(LearnTuning.CONTACT_NAME_MAX + 10)
        assertEquals(id("k", longer, s), id("k", "$longer（7）", s))
        // 存着的Show名(带着那个数)算出来的也是同一个
        assertEquals(ids.first(), ContactIdentity.ofStored(pkg, "Weekends爬山群（1,236）"))
        // 不在结尾的", "不是纯数的括号还是Name的一部分
        for (title in listOf("Weekends爬山群(第3期)", "(3)Weekends爬山群", "Weekends爬山群(3)二队")) assertNotEquals(title, ids.first(), id("k", title, s))
        // 去掉之后什么都不剩:算不出身份
        assertNull(ContactIdentity.of(pkg, "k", "(12)", s))
    }

    // 以前的算法(键 + Title)原样留着:按它算的 id 还存在「不再Records」的名单里,要认得出来
    @Test fun theOldKeyAndTitleIdsAreStillComputedTheSameWay() {
        val old = ContactIdStrategy.KeyAndTitle
        assertEquals("b" + NoticeDedup.idOf("contact\u0000com.chat\u0000k1\n" + TopicPool.normalize("三年2班家长群")), id("k1", "三年2班家长群(2条NewMessages)", old))
        // 以前不认「99+」这种写法:按以前的算法它还是Name的一部分
        assertNotEquals(id("k1", "三年2班家长群", old), id("k1", "三年2班家长群(99+条NewMessages)", old))
        assertNotEquals(id("k1", "Alice", old), id("k2", "Alice", old))
    }

    @Test fun titleStrategyIgnoresTheKey() {
        val s = ContactIdStrategy.Title
        assertEquals(id("k1", "Alice", s), id("k2", "ａｌｉｃｅ ", s))
        assertNotEquals(id("k1", "Alice", s), id("k1", "Bob", s))
        assertNull(ContactIdentity.of(pkg, "k1", " ", s))
    }

    @Test fun keyAndTitleNeedsBoth() {
        val s = ContactIdStrategy.KeyAndTitle
        assertEquals(id("k1", "Alice", s), id("k1", "Alice", s))
        assertNotEquals(id("k1", "Alice", s), id("k1", "Bob", s))
        assertNotEquals(id("k1", "Alice", s), id("k2", "Alice", s))
        assertNull(ContactIdentity.of(pkg, "k1", " ", s))
    }

    @Test fun idsAreHashesPrefixedByStrategyAndScopedToTheApp() {
        val ids = ContactIdStrategy.entries.map { id("k1", "Alice", it) }
        assertEquals(2, ids.toSet().size)
        ids.forEach { assertFalse(it.contains("Alice") || it.contains("k1")) }
        assertTrue(ids[0].startsWith("t") && ids[1].startsWith("b"))
        assertNotEquals(id("k1", "Alice", ContactIdStrategy.Title), ContactIdentity.of("com.other", "k1", "Alice", ContactIdStrategy.Title)!!.id)
    }

    @Test fun displayNameIsCleanedCappedAndFiltered() {
        assertEquals("Alice Bob", ContactIdentity.displayName(" Alice\u0000‮  Bob "))
        assertEquals(LearnTuning.CONTACT_NAME_MAX, ContactIdentity.displayName("x".repeat(100))!!.length)
        assertNull(ContactIdentity.displayName(" "))
        assertNull(ContactIdentity.displayName("CAPTCHA 482913"))
        assertNull(ContactIdentity.displayName("Sign in码 4829"))
    }

    // Title就是号码的发件人:号码就是它的Name,照样Remember
    @Test fun aPhoneNumberTitleIsKeptAsTheName() {
        assertEquals("13812345678", ContactIdentity.displayName("13812345678"))
        assertEquals("三年2班家长群", ContactIdentity.displayName("三年2班家长群"))
        assertEquals("13812345678", ContactIdentity.of(pkg, "k1", "13812345678", ContactIdStrategy.KeyAndTitle)!!.name)
    }

    // 真机Up看到:QQ 把未读条数写在Title后面(「群名(2条NewMessages)」)。不去掉的话,同一个会话每多一条就成了另一个联系人,
    // 永远攒不够天数,删掉的也会Use个Look再回来
    @Test fun unreadCountSuffixIsNotPartOfTheIdentityOrTheName() {
        val s = ContactIdStrategy.KeyAndTitle
        val base = ContactIdentity.of(pkg, "k1", "三年2班家长群", s)!!
        for (title in listOf("三年2班家长群(2条NewMessages)", "三年2班家长群 (12条NewMessages)", "三年2班家长群（3条NewMessages）", "三年2班家长群(99条以UpNewMessages)")) {
            val v = ContactIdentity.of(pkg, "k1", title, s)!!
            assertEquals(title, base.id, v.id)
            assertEquals(title, "三年2班家长群", v.name)
        }
        // 条数多了的写法(「99+」):Now的算法也认
        for (title in listOf("三年2班家长群(99+条NewMessages)", "三年2班家长群（99+ 条NewMessages）")) {
            assertEquals(title, id("k1", "三年2班家长群", ContactIdStrategy.Title), id("k7", title, ContactIdStrategy.Title))
            assertEquals(title, "三年2班家长群", ContactIdentity.displayName(title))
        }
        assertEquals(id("k9", "Alice", ContactIdStrategy.Title), id("k1", "Alice(5条NewMessages)", ContactIdStrategy.Title))
        // 只去掉结尾这一种写法:Name里本来就有的括号", "数字不动
        for (title in listOf("Project群(2)", "(2条NewMessages)Notifications", "读书会(第3期)", "3条NewMessages")) {
            assertNotEquals(title, base.id, ContactIdentity.of(pkg, "k1", title, s)!!.id)
            assertEquals(title, ContactIdentity.displayName(title))
        }
        // 去掉之后什么都不剩的:NoneName,按Title算的身份也算不出来
        assertNull(ContactIdentity.displayName("(2条NewMessages)"))
        assertNull(ContactIdentity.of(pkg, "k1", "(2条NewMessages)", s))
    }
}
