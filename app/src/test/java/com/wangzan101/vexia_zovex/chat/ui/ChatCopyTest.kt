package com.wangzan101.vexia_zovex.chat.ui

import org.junit.Rule
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.chat.BranchOrigin
import com.wangzan101.vexia_zovex.chat.ConversationSummary
import com.wangzan101.vexia_zovex.core.model.usage.TaskCost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import com.wangzan101.vexia_zovex.settings.ui.SandboxCopy
import com.wangzan101.vexia_zovex.settings.ui.models.Page

class ChatCopyTest {
    @get:Rule val texts = EnglishTexts()

    /** Recommended任务只用闹钟", "日程初始化;推广那几条写死在顶部卡片里,不进Recommended任务。 */
    @Test fun recommendationSeedsAreAlarmsAndSchedule() {
        assertEquals(listOf(ChatCopy.ExampleKind.Alarm, ChatCopy.ExampleKind.Schedule), ChatCopy.examples.map { it.kind })
        assertEquals(ChatCopy.examples.map { it.title to it.prompt }, ChatCopy.recommendationSeeds())
    }

    /** 空Conversations的推广:三条,第一条是 GitHub star,每条都有Title和Notes词。 */
    @Test fun promosStartWithGithubStar() {
        val promos = ChatCopy.promos
        assertEquals(3, promos.size)
        assertEquals(ChatCopy.ExampleKind.Web, promos.first().kind)
        assertTrue(promos.first().prompt.contains("https://github.com/wangzan101/mika"))
        promos.forEach { assertTrue(it.title.isNotBlank() && it.prompt.isNotBlank()) }
    }

    @Test fun taskCostShowsTwoDecimalPlaces() {
        assertEquals("约 ¥1.20", ChatTokensCopy.cost(TaskCost("1.2", "1.2")))
        assertEquals("约 ¥0.00", ChatTokensCopy.cost(TaskCost("0.001", "0.004")))
        assertEquals("约 ¥0.01–¥0.02", ChatTokensCopy.cost(TaskCost("0.005", "0.015")))
    }

    /** 分支Title:源Title后面加后缀,总长不超过 24 字;截的是源Title,后缀留着,emoji 不截半个。 */
    @Test fun branchTitleKeepsTheSuffixWhenTruncating() {
        val suffix = " · branch"
        val long = "一二三四五六七八九十一二三四五六七八九十一二三四五"
        val title = ChatCopy.branchTitle(long, suffix)
        assertTrue(title.endsWith(suffix))
        assertEquals(24, title.length)
        assertEquals("短Title$suffix", ChatCopy.branchTitle("短Title", suffix))
        val emoji = ChatCopy.branchTitle("😀".repeat(21), suffix)
        assertTrue(emoji.endsWith(suffix))
        assertFalse(emoji.dropLast(suffix.length).lastOrNull()?.isHighSurrogate() ?: false)
    }

    @Test fun titleIsTheFirstLineOfTheFirstMessage() {
        val first = Exchange("查车次\nAttachments:/workspace/inbox/a.pdf(1 KB)", emptyList(), ExchangeStatus.Working, live = true)
        assertEquals("查车次", ChatCopy.title(listOf(first, first.copy(goal = "再查"))))
        assertEquals(" ", ChatCopy.title(emptyList()))
        // 只发了Attachments:不拿路径当Title
        assertEquals("Photo", ChatCopy.title(listOf(first.copy(goal = "Attachments:/workspace/inbox/a.jpg(1 KB)"))))
        assertEquals("a.pdf", ChatCopy.plainTitle("Attachments:/workspace/inbox/a.pdf(1 KB)"))
        assertEquals(ScreenCopy.TAG, ChatCopy.plainTitle("[[screen:s1]]"))
        // 在Browser页Up对着一页问的:页面Speak明不当Title
        val paged = com.wangzan101.vexia_zovex.core.agent.AttachedPage.compose(com.wangzan101.vexia_zovex.core.agent.AttachedPage.Page("https://a.example/", "页"), "挑一个\n第二行")
        assertEquals("挑一个", ChatCopy.plainTitle(paged))
        // Mini apps页面派的活：页面填进来的Value是原字，前后那对看不见的MarkDon’t send进Title", "列表的那句
        val asked = "查 " + com.wangzan101.vexia_zovex.core.miniapp.PageValues.mark("牛奶") + " 的价格"
        assertEquals("查 牛奶 的价格", ChatCopy.plainTitle(asked))
        assertEquals("查 牛奶 的价格", ScreenCopy.plain(asked))
    }

    private val zone = ZoneId.of("Asia/Shanghai")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test fun drawerListsRunningThenRecent() {
        val now = at(2026, 10, 27, 15)
        val all = listOf(
            ConversationSummary("a", "附近的川菜", at(2026, 10, 27, 14)),
            ConversationSummary("b", "Tomorrow的High铁票", at(2026, 10, 26)),
            ConversationSummary("c", "PDF 要点Edit", at(2026, 10, 26)),
        )
        val current = CurrentConversation("a", running = true, title = "附近的川菜", subtitle = "正在Actions外卖")
        val s = drawerSections(
            all, current, others = listOf("c", "d"), otherTitle = { if (it == "d") "第二个任务" else null },
            now = now, zone = zone,
        )
        assertEquals(listOf("a", "c", "d"), s.running.map { it.id })
        assertEquals(listOf("附近的川菜", "PDF 要点Edit", "第二个任务"), s.running.map { it.title })
        assertEquals("正在Actions外卖", s.running.first().subtitle)
        assertTrue(s.running.first().current)
        assertEquals(listOf("b"), s.recent.map { it.id })
        assertEquals(" ", s.recent.single().subtitle)
    }

    /** Pin的Conversations在「Pin」一段,RecentPin的在前,不在「Recent」里重复;有任务在跑的只列在Running(带图钉)。 */
    @Test fun drawerListsPinnedAboveRecent() {
        val all = listOf(
            ConversationSummary("a", "一", 40L),
            ConversationSummary("b", "二", 30L, pinnedAt = 100L),
            ConversationSummary("c", "三", 20L),
            ConversationSummary("d", "四", 10L, pinnedAt = 200L),
            ConversationSummary("e", "五", 5L, pinnedAt = 300L),
        )
        val s = drawerSections(all, CurrentConversation("a", false, "一", " "), others = listOf("e"), { null }, now = 0L, zone = zone)
        assertEquals(listOf("e"), s.running.map { it.id })
        assertTrue(s.running.single().pinned)
        assertEquals(listOf("d", "b"), s.pinned.map { it.id })
        assertTrue(s.pinned.all { it.pinned })
        assertEquals(listOf("a", "c"), s.recent.map { it.id })
        assertTrue(s.recent.none { it.pinned })
        // Unpin:回到「Recent」里按Change动Time排的Location
        val unpinned = drawerSections(all.map { if (it.id == "b") it.copy(pinnedAt = null) else it }, CurrentConversation("a", false, "一", " "), emptyList(), { null }, 0L, zone)
        assertEquals(listOf("e", "d"), unpinned.pinned.map { it.id })
        assertEquals(listOf("a", "b", "c"), unpinned.recent.map { it.id })
    }

    /** 在Browser页Up对着一页From的Conversations:Sidebar那一条带着网站(画成「Web」Small标签和网站名),Running", "Recent两段都是。 */
    @Test fun drawerMarksConversationsStartedFromAPage() {
        val page = com.wangzan101.vexia_zovex.chat.PageOrigin("https://shop.example.com/s?k=1", "shop.example.com", "Search")
        val all = listOf(ConversationSummary("a", "一", 0L, page = page), ConversationSummary("b", "二", 0L), ConversationSummary("c", "三", 0L, page = page))
        val s = drawerSections(all, CurrentConversation("x", false, " ", " "), others = listOf("c"), { null }, now = 0L, zone = zone)
        assertEquals(listOf("shop.example.com", null), s.recent.map { it.site })
        assertEquals("shop.example.com", s.running.single().site)
    }

    /** 分支出来的Conversations在Sidebar带分支Mark;普通ConversationsDon’t send。 */
    @Test fun drawerMarksBranchedConversations() {
        val origin = BranchOrigin("parent", 1, afterTurn = true, at = 5L)
        val all = listOf(ConversationSummary("a", "一", 0L, branchOf = origin), ConversationSummary("b", "二", 0L))
        val s = drawerSections(all, CurrentConversation("x", false, " ", " "), emptyList(), { null }, now = 0L, zone = zone)
        assertEquals(listOf(true, false), s.recent.map { it.branch })
    }

    /** CurrentConversations还没存进列表时(刚Send第一句)也列在Running,能点。 */
    @Test fun drawerListsUnsavedCurrentConversationAsRunning() {
        val fresh = drawerSections(emptyList(), CurrentConversation(null, true, " ", "Working on it"), emptyList(), { null }, 0L, zone)
        assertEquals("New chat", fresh.running.single().title)
        assertTrue(fresh.running.single().enabled)
    }

    /** Archive的Conversations不进Pin和Recent;Current正在看的那个留着(带ArchiveMark),还在跑任务的仍列在Running。 */
    @Test fun drawerHidesArchivedExceptCurrentAndRunning() {
        val all = listOf(
            ConversationSummary("a", "一", 30L),
            ConversationSummary("b", "二", 20L, archivedAt = 5L),
            ConversationSummary("c", "三", 10L, archivedAt = 6L),
            ConversationSummary("d", "四", 5L, archivedAt = 7L),
        )
        val s = drawerSections(all, CurrentConversation("a", false, "一", " "), others = listOf("d"), { null }, now = 0L, zone = zone)
        assertEquals(listOf("d"), s.running.map { it.id })
        assertTrue(s.running.single().archived)
        assertEquals(listOf("a"), s.recent.map { it.id })
        assertTrue(s.recent.none { it.archived })
        // Current看的就是Archive的那个:留着,不然不知道自己在哪
        val cur = drawerSections(all, CurrentConversation("b", false, "二", " "), emptyList(), { null }, now = 0L, zone = zone)
        assertEquals(listOf("a", "b"), cur.recent.map { it.id })
        assertTrue(cur.recent.last().archived)
        assertTrue(cur.recent.last().current)
        // 没Archive时一条不少
        val plain = drawerSections(all.map { it.copy(archivedAt = null) }, CurrentConversation("a", false, "一", " "), emptyList(), { null }, 0L, zone)
        assertEquals(listOf("a", "b", "c", "d"), plain.recent.map { it.id })
    }

    /** Select的勾选范围跟着视图走:普通Sidebar是列出来的Conversations,Archive视图里是Archive的那些;草稿None编号,勾不了。 */
    @Test fun drawerSelectableIdsFollowTheView() {
        val sections = DrawerSections(
            running = listOf(DrawerConversation("a", "一", " ", running = true, current = true, enabled = true)),
            recent = listOf(
                DrawerConversation("b", "二", " ", running = false, current = false, enabled = true),
                DrawerConversation(null, "New chat", " ", running = false, current = false, enabled = true),
            ),
        )
        val archived = listOf(DrawerConversation("c", "三", " ", running = false, current = false, enabled = true, archived = true))
        assertEquals(setOf("a", "b"), drawerSelectableIds(sections, archived, archivedView = false))
        assertEquals(setOf("c"), drawerSelectableIds(sections, archived, archivedView = true))
    }

    @Test fun searchSelectionUsesOnlyHitsAndOffersTheMatchingArchiveAction() {
        val current = CurrentConversation("recent-1", false, "CurrentConversations", " ")
        val recent = (1..51).map { ConversationSummary("recent-$it", "历史 $it", 100L - it) }
        val archived = ConversationSummary("archived", "旧Archive", 1L, archivedAt = 2L)
        val sections = drawerSections(recent + archived, current, emptyList(), { null }, now = 100L)
        val archivedRow = drawerEntry(archived, current.id, running = false, time = " ")
        val oldest = drawerEntry(recent.last(), current.id, running = false, time = " ")
        val results = DrawerSearch(listOf(archivedRow, oldest), searching = false)

        val normalIds = drawerSelectableIds(sections, listOf(archivedRow), archivedView = false)
        assertTrue(current.id in normalIds)
        assertFalse(archived.id in normalIds)
        assertFalse(recent.last().id in normalIds)
        assertEquals(setOf(archived.id), drawerSelectableIds(sections, listOf(archivedRow), archivedView = true))
        val searchIds = drawerSelectableIds(sections, listOf(archivedRow), archivedView = false, search = results)
        assertEquals(setOf(archived.id, recent.last().id), searchIds)
        assertEquals(true, results.selectedArchiveState(setOf(archived.id), SearchArchiveFilter.All))
        assertEquals(false, results.selectedArchiveState(setOf(recent.last().id), SearchArchiveFilter.All))
        assertNull(results.selectedArchiveState(searchIds, SearchArchiveFilter.All))
        assertTrue(drawerSelectableIds(sections, listOf(archivedRow), false, results.copy(hits = emptyList())).isEmpty())
    }

    /** Search筛选:All含Archive,Unarchived/Archived各取一边;删掉的不搜。 */
    @Test fun drawerSearchCandidatesFilterByArchiveState() {
        val all = listOf(
            ConversationSummary("a", "Attachments:/workspace/inbox/a.pdf(1 KB)", 3L),
            ConversationSummary("b", "二", 2L, archivedAt = 1L),
            ConversationSummary("c", "三", 1L),
        )
        val deleted = setOf("c")
        assertEquals(listOf("a", "b"), drawerSearchCandidates(all, deleted, SearchArchiveFilter.All).map { it.id })
        assertEquals(listOf("a"), drawerSearchCandidates(all, deleted, SearchArchiveFilter.Active).map { it.id })
        assertEquals(listOf("b"), drawerSearchCandidates(all, deleted, SearchArchiveFilter.Archived).map { it.id })
        // Title还是Sidebar里Show的Look(去掉Attachments行)
        assertEquals("a.pdf", drawerSearchCandidates(all, deleted, SearchArchiveFilter.All).first().title)
    }

    private fun archivedRow(id: String, archivedAt: Long) =
        DrawerConversation(id, id, " ", running = false, current = false, enabled = true, archived = true, archivedAt = archivedAt)

    /** Archive视图按ArchiveTime分段:This week(周一起算)", "This month", "Earlier;没记ArchiveTime的归到Earlier,不会漏。 */
    @Test fun archiveViewGroupsByWeekMonthAndOlder() {
        val now = at(2026, 11, 12, 15) // 周四
        val rows = listOf(
            archivedRow("a", at(2026, 11, 12, 9)),
            archivedRow("b", at(2026, 11, 9, 20)),
            archivedRow("c", at(2026, 11, 2)),
            archivedRow("d", at(2026, 9, 30)),
        )
        val groups = archiveGroups(rows, now, zone)
        assertEquals(listOf(ArchivePeriod.ThisWeek, ArchivePeriod.ThisMonth, ArchivePeriod.Earlier), groups.map { it.period })
        assertEquals(listOf("a", "b"), groups[0].rows.map { it.id })
        assertEquals(listOf("c"), groups[1].rows.map { it.id })
        assertEquals(listOf("d"), groups[2].rows.map { it.id })
        val unknown = archiveGroups(
            listOf(DrawerConversation("e", "五", " ", running = false, current = false, enabled = true, archived = true)),
            now, zone,
        )
        assertEquals(listOf(ArchivePeriod.Earlier), unknown.map { it.period })
    }

    /** 一行写清Archive了多久:当天是「Archived today」,其余是「Archive于 N 天前」。 */
    @Test fun archivedAgoSaysTodayOrDays() {
        val now = at(2026, 11, 12, 15)
        assertEquals("Archived today", archivedAgo(at(2026, 11, 12, 9), now, zone))
        assertEquals("Archive于 3 天前", archivedAgo(at(2026, 11, 9, 15), now, zone))
        assertEquals("Archive于 40 天前", archivedAgo(at(2026, 10, 3, 15), now, zone))
        assertEquals("This week", archivePeriodLabel(ArchivePeriod.ThisWeek))
        assertEquals("This month", archivePeriodLabel(ArchivePeriod.ThisMonth))
        assertEquals("Earlier", archivePeriodLabel(ArchivePeriod.Earlier))
    }

    @Test fun greetingFollowsTheTimeOfDay() {
        assertEquals("Good morning", ChatCopy.greeting(7))
        assertEquals("Good afternoon", ChatCopy.greeting(12))
        assertEquals("Good afternoon", ChatCopy.greeting(15))
        assertEquals("Good evening", ChatCopy.greeting(20))
        assertEquals("Up late", ChatCopy.greeting(2))
        assertEquals("Up late", ChatCopy.greeting(23))
        // one wording: every turn shows it
        assertEquals("Up late", ChatCopy.greeting(23, turn = -7))
    }

    @Test fun greetingVariantsRotateByTurn() {
        assertEquals("A", ChatCopy.greetingVariant("A|B", 0))
        assertEquals("B", ChatCopy.greetingVariant("A|B", 1))
        assertEquals("A", ChatCopy.greetingVariant("A|B", 2))
        assertEquals("B", ChatCopy.greetingVariant("A|B", -1))
        assertEquals("A", ChatCopy.greetingVariant("A", 3))
        assertEquals("B", ChatCopy.greetingVariant("|B|", 0))
        assertEquals(" ", ChatCopy.greetingVariant(" ", 0))
    }

    @Test fun clockLabel() {
        assertEquals("0:00", ChatCopy.clock(0))
        assertEquals("0:24", ChatCopy.clock(24_900))
        assertEquals("12:05", ChatCopy.clock(725_000))
        assertEquals("1:02:03", ChatCopy.clock(3_723_000))
        assertEquals("0:00", ChatCopy.clock(-5))
    }

    @Test fun subtitleSaysWhatIsGoingOn() {
        val working = Exchange("x", emptyList(), ExchangeStatus.Working, live = true)
        assertEquals("Working on it" to ChatCopy.Tone.Accent, ChatCopy.subtitle(working, null))
        assertEquals("正在ActionsSettings" to ChatCopy.Tone.Accent, ChatCopy.subtitle(working, "Settings"))
        assertEquals("Needs you" to ChatCopy.Tone.Warn, ChatCopy.subtitle(working.copy(status = ExchangeStatus.NeedsInput("?", null)), null))
        assertEquals("Needs you" to ChatCopy.Tone.Warn, ChatCopy.subtitle(working.copy(status = ExchangeStatus.Paused("why")), null))
        assertEquals("Waiting for you to unlock" to ChatCopy.Tone.Warn, ChatCopy.subtitle(working.copy(status = ExchangeStatus.WaitingUnlock), null))
        assertNull(ChatCopy.subtitle(working.copy(status = ExchangeStatus.Done("OK", null)), "Settings"))
        assertNull(ChatCopy.subtitle(null, null))
    }


    @Test fun placeholderFollowsTheComposer() {
        assertEquals(ChatCopy.EMPTY_PROMPT, ChatCopy.placeholder(ComposerMode.Idle, hasHistory = false))
        assertEquals("Say something more…", ChatCopy.placeholder(ComposerMode.Idle, hasHistory = true))
        assertEquals("Answer Vexia Zovex 的问题", ChatCopy.placeholder(ComposerMode.Answer, hasHistory = true))
        assertEquals("Add or change details…", ChatCopy.placeholder(ComposerMode.Busy, hasHistory = true))
    }

    @Test fun drawerSectionsGroupsProjectChatsAndIncludesThemInSelectableIds() {
        val p1 = com.wangzan101.vexia_zovex.chat.Project(id = "p1", name = "科研")
        val p2 = com.wangzan101.vexia_zovex.chat.Project(id = "p2", name = "空Project")
        val all = listOf(
            ConversationSummary("c-p1-recent", "普通Members", 10L, projectId = p1.id),
            ConversationSummary("c-p1-pinned", "PinMembers", 5L, pinnedAt = 99L, projectId = p1.id),
            ConversationSummary("c-solo", "独立Conversations", 20L),
            ConversationSummary("c-orphan", "已删Project的Conversations", 15L, projectId = "missing"),
        )
        val s = drawerSections(
            all,
            CurrentConversation(null, false, " ", " "),
            emptyList(),
            { null },
            now = 0L,
            zone = zone,
            projects = listOf(p1, p2),
        )
        assertEquals(2, s.projects.size)
        assertEquals(listOf("c-p1-pinned", "c-p1-recent"), s.projects[0].rows.map { it.id })
        assertEquals(listOf("科研", "科研"), s.projects[0].rows.map { it.projectName })
        assertEquals(emptyList<String>(), s.projects[1].rows.map { it.id })
        assertEquals(listOf("c-solo", "c-orphan"), s.recent.map { it.id })
        assertEquals(setOf("c-p1-pinned", "c-p1-recent", "c-solo", "c-orphan"), drawerSelectableIds(s, emptyList(), archivedView = false))
    }

    @Test fun sandboxCopyMarksProjectWorkspacesDistinctly() {
        val projectWs = com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceUsage(
            dirName = "p-proj1", conversationId = null, title = "Vexia Zovex 开发", bytes = 1024L, busy = false, projectId = "proj1",
        )
        val chatWs = com.wangzan101.vexia_zovex.cap.sandbox.WorkspaceUsage(
            dirName = "c-chat1", conversationId = "chat1", title = "闲聊", bytes = 512L, busy = false, projectId = null,
        )
        assertEquals("Project · Vexia Zovex 开发", SandboxCopy.workspaceTitle(projectWs))
        assertEquals("闲聊", SandboxCopy.workspaceTitle(chatWs))
    }
}
