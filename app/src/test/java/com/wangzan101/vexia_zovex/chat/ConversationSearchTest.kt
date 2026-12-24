package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.core.agent.AttachmentLines
import com.wangzan101.vexia_zovex.core.agent.QuoteMessage
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.agent.AttachedPage
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.chat.ui.ChatCopy
import com.wangzan101.vexia_zovex.chat.ui.ChatTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConversationSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun summary(id: String, title: String, updatedAt: Long = 0L, pinnedAt: Long? = null) =
        ConversationSummary(id, title, updatedAt, pinnedAt)

    private fun hits(store: ConversationStore, query: String, candidates: List<ConversationSummary> = store.list()) =
        runBlocking { store.search.search(query, candidates) }

    private fun ids(store: ConversationStore, query: String) =
        hits(store, query).hits.map { it.id }

    @Test fun titleMatchesNeedsEveryTermInTitle() {
        val store = ConversationStore(tmp.newFolder())
        val all = listOf(summary("a", "杭州旅行计划"), summary("b", "杭州"), summary("c", "旅行"))
        assertEquals(listOf("a"), store.search.titleMatches("杭州 计划", all).map { it.id })
        assertEquals(emptyList<String>(), store.search.titleMatches("杭州 会议", all).map { it.id })
    }

    @Test fun termsOfSplitsOnWhitespaceAndDropsBlanks() {
        assertEquals(listOf("杭州", "西湖"), ConversationSearch.termsOf("  杭州\t 西湖  "))
        assertEquals(emptyList<String>(), ConversationSearch.termsOf("   "))
        assertEquals(8, ConversationSearch.termsOf((1..12).joinToString(" ")).size)
        // 全角空格和 NBSP 也算分隔;重复的词只留一个
        assertEquals(listOf("杭州", "西湖"), ConversationSearch.termsOf("杭州\u3000西湖"))
        assertEquals(listOf("a", "b"), ConversationSearch.termsOf("a\u00A0b"))
        assertEquals(listOf("foo", "bar"), ConversationSearch.termsOf("foo foo bar"))
    }

    @Test fun fullWidthSpaceAndNbspSeparateTerms() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("杭州 西湖", "很OK", "succeeded"))
        assertEquals(listOf("a"), ids(store, "杭州\u3000西湖"))
        assertEquals(listOf("a"), ids(store, "杭州\u00A0西湖"))
    }

    /** User的话只搜气泡UpShow的部分,和SidebarTitle一样:Attachments行", "WebSpeak明", "Quoted的头", "屏幕那一行不Show;判出的结局代码也不搜。 */
    @Test fun searchesOnlyWhatTheChatPageShows() {
        val store = ConversationStore(tmp.newFolder())
        val withFile = AttachmentLines.compose("Take a look这份合同", listOf("/workspace/inbox/合同.pdf" to "2 KB"))
        val onPage = AttachedPage.compose(AttachedPage.Page("https://example.com/a", "某页", "选Medium的那段"), "这页Speak的是什么")
        val quoting = QuoteMessage.compose(QuoteMessage.Quote(QuoteMessage.From.Vexia Zovex, "TomorrowDown午有雨"), "那后天呢")
        store.append("a", Turn(withFile, "OK", "succeeded", result = "done"))
        store.append("b", Turn(onPage, "讲的是天气", "succeeded"))
        store.append("c", Turn("查天气", "晴", "succeeded", steers = listOf(quoting)))
        store.append("d", Turn(UserScreenMessage.compose("s1", "屏幕Up这个按钮是干嘛的"), "是Settings", "succeeded"))
        store.append("e", Turn(AttachmentLines.compose(" ", listOf("/workspace/inbox/IMG_0001.jpg" to "2 MB")), "收到", "succeeded"))
        store.setTitle("e", "Photo")
        // 候选的Title和Sidebar一样先去掉Attachments行", "WebSpeak明(ChatDrawer)
        val shown = store.list().map { it.copy(title = ChatCopy.plainTitle(it.title)) }
        fun found(q: String) = hits(store, q, shown).hits.map { it.id }
        for (q in listOf("workspace", "inbox", "KB", "Attachments", "done", "browser", "Title", "End of page", "Quoting", "https", "screen", "IMG", "jpg")) {
            assertEquals(q, emptyList<String>(), found(q))
        }
        // Show出来的照样搜得到:话", "Files名", "网站", "选Medium的字", "引的那段
        assertEquals(listOf("a"), found("合同.pdf"))
        assertEquals(listOf("b"), found("example.com"))
        assertEquals(listOf("b"), found("选Medium的那段"))
        assertEquals(listOf("c"), found("TomorrowDown午有雨"))
        assertEquals(listOf("c"), found("后天"))
    }

    /** 第一句只发了Attachments时,Title是起的orAttachments的Nickname,后面一轮的话命Medium时照样给片段。 */
    @Test fun aFirstMessageWithoutWordsDoesNotHideLaterSnippets() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn(AttachmentLines.compose(" ", listOf("/workspace/inbox/a.jpg" to "2 MB")), "收到", "succeeded"))
        store.append("a", Turn("Photo里这是什么花", "是月季", "succeeded"))
        store.setTitle("a", "Photo")
        val hit = hits(store, "Photo").hits.single()
        assertTrue(hit.inTitle)
        assertEquals("Photo里这是什么花", hit.snippet)

        // 只发了一个Files", "Title就是Files名时,不再把Files名当片段重复一遍
        store.append("b", Turn(AttachmentLines.compose(" ", listOf("/workspace/inbox/合同.pdf" to "20 KB")), "收到", "succeeded"))
        store.setTitle("b", "合同.pdf")
        assertEquals(null, hits(store, "合同").hits.single().snippet)
    }

    @Test fun findsChineseBodyTextAcrossTurns() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("帮我订票", "CAPTCHA一直过不去", "failed"))
        store.append("b", Turn("查天气", "Tomorrow晴", "succeeded"))

        val found = hits(store, "CAPTCHA")
        assertEquals(listOf("a"), found.hits.map { it.id })
        assertFalse(found.hits.single().inTitle)
        assertNotNull(found.hits.single().snippet)
    }

    @Test fun searchesSteersAndAssistantAnswers() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("买票", "已经买OK", "succeeded", steers = listOf("Change成靠窗")))
        assertEquals(listOf("a"), ids(store, "靠窗"))
        assertEquals(listOf("a"), ids(store, "买OK"))
    }

    @Test fun everyTermMustAppearButTheyMayBeInDifferentPlaces() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("查一Down杭州", "西湖人很多", "succeeded"))
        store.append("b", Turn("查一Down杭州", "天气不错", "succeeded"))
        assertEquals(listOf("a"), ids(store, "杭州 西湖"))
        assertEquals(emptyList<String>(), ids(store, "杭州 黄山"))
    }

    @Test fun ignoresCase() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("Book a FLIGHT", "Done", "succeeded"))
        assertEquals(listOf("a"), ids(store, "flight"))
        assertEquals(listOf("a"), ids(store, "FLIGHT"))
    }

    @Test fun ranksTitleHitsBeforeBodyHits() {
        val store = ConversationStore(tmp.newFolder())
        store.append("title", Turn("别的", "别的", "succeeded"))
        store.rename("title", "苹果")
        store.append("body", Turn("别的", "苹果", "succeeded"))
        store.rename("body", "香蕉")
        val all = store.list()
        val found = hits(store, "苹果", all)
        assertEquals("title", found.hits.first().id)
        assertTrue(found.hits.first().inTitle)
    }

    @Test fun newerWinsWhenScoresTie() {
        val store = ConversationStore(tmp.newFolder())
        store.append("old", Turn("问", "都提到葡萄", "succeeded"))
        store.append("new", Turn("问", "都提到葡萄", "succeeded"))
        val all = listOf(summary("old", "问", updatedAt = 1L), summary("new", "问", updatedAt = 2L))
        assertEquals(listOf("new", "old"), hits(store, "葡萄", all).hits.map { it.id })
    }

    @Test fun pinnedBreaksTies() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("问", "苹果", "succeeded"))
        store.append("b", Turn("问", "苹果", "succeeded"))
        val plain = summary("a", "问", updatedAt = 5L)
        val pinned = summary("b", "问", updatedAt = 5L, pinnedAt = 7L)
        assertEquals(listOf("b", "a"), hits(store, "苹果", listOf(plain, pinned)).hits.map { it.id })
    }

    @Test fun snippetKeepsContextAndMarksTruncation() {
        val store = ConversationStore(tmp.newFolder())
        val text = "开头" + "Medium".repeat(200) + "目标词" + "后".repeat(200)
        store.append("a", Turn("问", text, "succeeded"))
        val snippet = hits(store, "目标词").hits.single().snippet.orEmpty()
        assertTrue(snippet.contains("目标词"))
        assertTrue(snippet.startsWith("…"))
        assertTrue(snippet.endsWith("…"))
    }

    @Test fun snippetDoesNotRepeatTheTitleWhenTitleIsTheFirstMessage() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("买牛奶", "OK", "succeeded"))
        store.rename("a", "买牛奶")
        assertNull(hits(store, "牛奶").hits.single().snippet)
    }

    /** Title是起OKorChange过的", "和第一句话不同时,第一句话照样当片段Show。 */
    @Test fun snippetShowsTheFirstMessageWhenTheTitleDiffersFromIt() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("帮我规划京都旅行路线", "OK", "succeeded"))
        store.setTitle("a", "京都旅行")
        assertEquals("帮我规划京都旅行路线", hits(store, "京都").hits.single().snippet)

        // 没起Title时SidebarTitle是第一句话的第一行,仍然不重复
        store.append("b", Turn("买牛奶\n顺便买鸡蛋", "OK", "succeeded"))
        val shown = store.list().map { it.copy(title = ChatCopy.plainTitle(it.title)) }
        assertNull(hits(store, "牛奶", shown).hits.single().snippet)
    }

    @Test fun snippetDoesNotSplitEmoji() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("问", "😀".repeat(60) + "目标词", "succeeded"))
        val snippet = hits(store, "目标词").hits.single().snippet.orEmpty()
        assertFalse(hasLoneSurrogate(snippet))
    }

    @Test fun draftWithoutFileMatchesTitleOnly() {
        val store = ConversationStore(tmp.newFolder())
        val draft = summary("draft", "还没Send去的草稿", updatedAt = 0L)
        assertEquals(listOf("draft"), hits(store, "草稿", listOf(draft)).hits.map { it.id })
        assertEquals(emptyList<String>(), hits(store, "正文", listOf(draft)).hits.map { it.id })
    }

    @Test fun corruptFileDoesNotStopTitleSearch() {
        val dir = tmp.newFolder()
        File(dir, "a.json").writeText("{ not json")
        val store = ConversationStore(dir)
        val all = listOf(summary("a", "坏掉的Conversations", updatedAt = 1L))
        assertEquals(listOf("a"), hits(store, "坏掉", all).hits.map { it.id })
        assertEquals(emptyList<String>(), hits(store, "正文", all).hits.map { it.id })
    }

    @Test fun cacheReReadsOnlyWhenUpdatedAtChanges() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("旧问题", "旧Answer", "succeeded"))
        val stale = summary("a", "旧问题", updatedAt = 1L)
        assertEquals(emptyList<String>(), hits(store, "NewContent", listOf(stale)).hits.map { it.id })

        store.append("a", Turn("NewContent", "NewAnswer", "succeeded"))
        // Time没变就还用缓存(缓存键是列表里的 updatedAt,不是Files本身)
        assertEquals(emptyList<String>(), hits(store, "NewContent", listOf(stale)).hits.map { it.id })
        val fresh = summary("a", "旧问题", updatedAt = 2L)
        assertEquals(listOf("a"), hits(store, "NewContent", listOf(fresh)).hits.map { it.id })
    }

    @Test fun clearDropsCachedBodies() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("旧问题", "旧Answer", "succeeded"))
        val stale = summary("a", "旧问题", updatedAt = 1L)
        assertEquals(emptyList<String>(), hits(store, "NewContent", listOf(stale)).hits.map { it.id })

        store.append("a", Turn("NewContent", "NewAnswer", "succeeded"))
        assertEquals(emptyList<String>(), hits(store, "NewContent", listOf(stale)).hits.map { it.id })
        store.search.clear()
        assertEquals(listOf("a"), hits(store, "NewContent", listOf(stale)).hits.map { it.id })
    }

    @Test fun emptyQueryMatchesNothing() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("问", "答", "succeeded"))
        assertTrue(hits(store, "   ").hits.isEmpty())
        assertTrue(store.search.titleMatches("   ", store.list()).isEmpty())
    }

    @Test fun bodyHitsCarryTheMessageTarget() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("买票", "已经买OK", "succeeded", steers = listOf("Change成靠窗")))
        assertEquals(ChatTarget.Message(0, null), hits(store, "买票").hits.single().target)
        assertEquals(ChatTarget.Message(0, 0), hits(store, "靠窗").hits.single().target)
        assertEquals(ChatTarget.Status(0), hits(store, "买OK").hits.single().target)
    }

    @Test fun replyHitsCarryTheSteerReplyTarget() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("买票", "Done", "succeeded", steers = listOf("Change成靠窗"), finishedReplies = listOf("正在Change")))
        store.append("b", Turn("退票", "Done", "succeeded", steers = listOf("算了"), interruptedReplies = listOf("被打断的话")))
        assertEquals(ChatTarget.Reply(0, 0, interrupted = false), hits(store, "正在Change").hits.single().target)
        assertEquals(ChatTarget.Reply(0, 0, interrupted = true), hits(store, "被打断").hits.single().target)
    }

    @Test fun targetPointsAtTheTurnThatMatched() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("第一轮", "Answer一", "succeeded"))
        store.append("a", Turn("第二轮", "Answer二", "succeeded"))
        store.append("a", Turn("第三轮", "Answer三", "succeeded"))
        assertEquals(ChatTarget.Message(2, null), hits(store, "第三轮").hits.single().target)
        assertEquals(ChatTarget.Status(1), hits(store, "Answer二").hits.single().target)
    }

    @Test fun titleOnlyHitsHaveNoTarget() {
        val store = ConversationStore(tmp.newFolder())
        store.append("a", Turn("正文里None那个词", "Answer", "succeeded"))
        store.rename("a", "苹果")
        assertNull(hits(store, "苹果").hits.single().target)
        assertNull(store.search.titleMatches("苹果", store.list()).single().target)
    }

    private fun hasLoneSurrogate(s: String): Boolean = s.withIndex().any { (i, c) ->
        (c.isHighSurrogate() && (i + 1 >= s.length || !s[i + 1].isLowSurrogate())) ||
            (c.isLowSurrogate() && (i == 0 || !s[i - 1].isHighSurrogate()))
    }
}
