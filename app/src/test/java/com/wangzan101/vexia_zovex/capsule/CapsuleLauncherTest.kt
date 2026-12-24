package com.wangzan101.vexia_zovex.capsule

import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.i18n.EnglishTexts
import com.wangzan101.vexia_zovex.settings.RecommendedTask
import com.wangzan101.vexia_zovex.settings.TaskTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * 点开胶囊后的扇形入口:固定四格怎么存", "读坏了怎么兜底,此刻该拼出哪几个按钮,固定四格发给哪个Conversations。纯逻辑,不读盘。
 */
class CapsuleLauncherTest {
    @get:Rule val texts = EnglishTexts()

    private val idle = CapsuleView.Shown(CapsuleKind.Idle, " ")
    private val lastChat = CardView.Chat("c-old", title = "订票")

    private fun slots(items: List<ArcItem>) = items.filterIsInstance<ArcItem.Slot>().map { it.slot }

    @Test fun defaultsAreTheFixedFour() {
        val four = listOf(LaunchEntry.AskScreen, LaunchEntry.Talk, LaunchEntry.Type, LaunchEntry.Favorites).map { LaunchSlot(it) }
        assertEquals(four, CapsuleLauncher.DEFAULT)
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse(null))
    }

    @Test fun formatRoundTrips() {
        val mine = listOf(LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.OpenVexiaZovex))
        assertEquals("NewChat,Talk,Saved:t1,OpenVexiaZovex", CapsuleLauncher.format(mine))
        assertEquals(mine, CapsuleLauncher.parse(CapsuleLauncher.format(mine)))
    }

    @Test fun miniAppSlotRoundTrips() {
        // Mini apps那格和Saved tasks一样带编号:`MiniApp:<编号>`
        val mine = listOf(LaunchSlot(LaunchEntry.MiniApp, "ledger-3f9a"), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.Type))
        assertEquals("MiniApp:ledger-3f9a,Talk,Saved:t1,Type", CapsuleLauncher.format(mine))
        assertEquals(mine, CapsuleLauncher.parse(CapsuleLauncher.format(mine)))
        assertEquals("MiniApp:ledger-3f9a", CapsuleLauncher.key(LaunchSlot(LaunchEntry.MiniApp, "ledger-3f9a")))
        // 没带编号认不出;旧的写法照旧读
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("AskScreen,Talk,Type,MiniApp:"))
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("AskScreen,Talk,Type,MiniApp"))
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("AskScreen,Talk,Type,Ledger:x"))
        val old = listOf(LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.OpenVexiaZovex))
        assertEquals(old, CapsuleLauncher.parse("NewChat,Talk,Saved:t1,OpenVexiaZovex"))
    }

    @Test fun miniAppSlotShowsItsName() {
        val mine = listOf(LaunchSlot(LaunchEntry.MiniApp, "ledger-3f9a"), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites))
        // Name读到了:Use mini app的Name
        val named = CapsuleLauncher.items(idle, null, mine, emptyList(), canTalk = true, miniApps = mapOf("ledger-3f9a" to "记账"))
        assertEquals(ArcItem.Slot(LaunchSlot(LaunchEntry.MiniApp, "ledger-3f9a"), "记账"), named[0])
        // 还没读到(null):格子照留,用「Mini apps」兜底,不当成删了
        val unknown = CapsuleLauncher.items(idle, null, mine, emptyList(), canTalk = true)
        assertEquals(ArcItem.Slot(LaunchSlot(LaunchEntry.MiniApp, "ledger-3f9a"), "Mini apps"), unknown[0])
        // 读到了但None这个Mini apps(删了):和删掉的Saved tasks一样Use成还不在四格里的Default入口
        val gone = CapsuleLauncher.resolve(mine, emptyList(), canTalk = true, miniApps = emptyMap())
        assertEquals(LaunchSlot(LaunchEntry.AskScreen), gone[0])
    }

    @Test fun brokenStringFallsBackToDefault() {
        // 不是四个", "有重复", "认不出:整份回Default,不拼半份
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("AskScreen,Talk"))
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("Talk,Talk,Type,Favorites"))
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("x,y,z,w"))
        // Saved tasks没带编号也认不出
        assertEquals(CapsuleLauncher.DEFAULT, CapsuleLauncher.parse("AskScreen,Talk,Type,Saved:"))
    }

    @Test fun urgentDoesNotOpenTheArc() {
        listOf(CapsuleKind.NeedConfirm, CapsuleKind.NeedTakeover, CapsuleKind.NeedAnswer, CapsuleKind.NeedStep, CapsuleKind.HandedOver)
            .forEach { assertFalse(it.name, CapsuleLauncher.opensArc(it)) }
        listOf(CapsuleKind.Running, CapsuleKind.Done, CapsuleKind.Notice, CapsuleKind.KeptPage, CapsuleKind.Idle)
            .forEach { assertTrue(it.name, CapsuleLauncher.opensArc(it)) }
    }

    @Test fun urgentClosesTheArc() {
        // 扇形开着时变成急事:Collapse;不是急事", "or扇形本来就没开:不动
        assertTrue(CapsuleLauncher.closesOnChange(true, CapsuleKind.NeedConfirm))
        assertFalse(CapsuleLauncher.closesOnChange(true, CapsuleKind.Running))
        assertFalse(CapsuleLauncher.closesOnChange(false, CapsuleKind.NeedConfirm))
    }

    @Test fun idleHasNoStatusItem() {
        val items = CapsuleLauncher.items(idle, null, CapsuleLauncher.DEFAULT, emptyList(), canTalk = true)
        assertEquals(5, items.size)
        assertEquals(CapsuleLauncher.DEFAULT, slots(items))
        assertEquals(ArcItem.Hide, items.last())
        // 标签是给人看的字
        assertEquals(listOf("Ask about this screen", "Talk", "Type", "Saved tasks"), items.filterIsInstance<ArcItem.Slot>().map { it.label })
    }

    @Test fun runningAddsStatusOnTop() {
        val view = CapsuleView.Shown(CapsuleKind.Running, "正在做", count = 1)
        val items = CapsuleLauncher.items(view, "订周六的票", CapsuleLauncher.DEFAULT, emptyList(), canTalk = true)
        assertEquals(ArcItem.Status(CapsuleKind.Running, "订周六的票"), items[0])
        assertEquals(6, items.size)
        assertEquals(ArcItem.Hide, items.last())
    }

    @Test fun unseenResultStaysInTheArcAfterIdle() {
        val done = CardRun(CapsuleRun("a", "c-a", TaskState.Succeeded("OK了"), goal = "订周六的票\n两张"), CapsuleKind.Done, " ")
        val items = CapsuleLauncher.items(idle, null, CapsuleLauncher.DEFAULT, emptyList(), canTalk = true, unseen = listOf(done))
        assertEquals(ArcItem.Result(CapsuleKind.Done, "订周六的票 两张", "c-a"), items[0])
        assertEquals("看结果 · 订周六的票 两张 · Done", CapsuleLauncher.statusLabel((items[0] as ArcItem.Result).status))
        assertEquals(CapsuleLauncher.DEFAULT, slots(items))
        // 有New的一件在跑:进度在Up,结果跟着
        val running = CapsuleView.Shown(CapsuleKind.Running, "正在做", count = 1, runKey = "b")
        val busy = CapsuleLauncher.items(running, "买牙膏", CapsuleLauncher.DEFAULT, emptyList(), canTalk = true, unseen = listOf(done))
        assertEquals(listOf(ArcItem.Status(CapsuleKind.Running, "买牙膏"), ArcItem.Result(CapsuleKind.Done, "订周六的票 两张", "c-a")), busy.take(2))
        // 胶囊此刻Speak的就是那件(还没停完):只有Status入口,不重复
        val lingering = CapsuleView.Shown(CapsuleKind.Done, "Done", runKey = "a")
        val once = CapsuleLauncher.items(lingering, "订周六的票", CapsuleLauncher.DEFAULT, emptyList(), canTalk = true, unseen = listOf(done))
        assertTrue(once.none { it is ArcItem.Result })
    }

    @Test fun noticeStatusCarriesCount() {
        val view = CapsuleView.Shown(CapsuleKind.Notice, " ", count = 3)
        val items = CapsuleLauncher.items(view, null, CapsuleLauncher.DEFAULT, emptyList(), canTalk = true)
        assertEquals(ArcItem.Status(CapsuleKind.Notice, null, 3), items[0])
    }

    @Test fun deletedSavedTaskFallsBackToDefault() {
        val mine = listOf(LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.Saved, "gone"), LaunchSlot(LaunchEntry.OpenVexiaZovex))
        val saved = listOf(RecommendedTask("t1", "查Delivery", "帮我查Delivery"))
        val items = CapsuleLauncher.items(idle, null, mine, saved, canTalk = true)
        val got = items.filterIsInstance<ArcItem.Slot>()
        // 删了的那格:第一个还不在四格里的Default入口
        assertEquals(LaunchSlot(LaunchEntry.AskScreen), got[2].slot)
        // 还在的那条用任务Title
        assertEquals(ArcItem.Slot(LaunchSlot(LaunchEntry.Saved, "t1"), "查Delivery"), got[1])
        assertEquals(4, got.size)
    }

    @Test fun deletedSavedTaskNeverDropsAnEntry() {
        // 这个Location的Default入口(Type)已经在别格:不撞", "不少一格,Use成还没用Up的Ask about this screen
        val mine = listOf(LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Saved, "gone"), LaunchSlot(LaunchEntry.Favorites))
        assertEquals(
            listOf(LaunchEntry.Type, LaunchEntry.Talk, LaunchEntry.AskScreen, LaunchEntry.Favorites),
            slots(CapsuleLauncher.items(idle, null, mine, emptyList(), canTalk = true)).map { it.entry },
        )
        // 删了两条:各自New code,彼此也不撞
        val two = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Saved, "a"), LaunchSlot(LaunchEntry.Saved, "b"), LaunchSlot(LaunchEntry.Type))
        assertEquals(
            listOf(LaunchEntry.AskScreen, LaunchEntry.Talk, LaunchEntry.Favorites, LaunchEntry.Type),
            slots(CapsuleLauncher.items(idle, null, two, emptyList(), canTalk = true)).map { it.entry },
        )
    }

    @Test fun deletedSavedTaskUsesAnExtraOnceEveryDefaultIsTaken() {
        // 没开Voice时Talk用不了:另外三个Default入口都在别格,Use成第一个还没用Up的Other入口(New chat)
        val mine = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites), LaunchSlot(LaunchEntry.Saved, "gone"))
        assertEquals(listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites), LaunchSlot(LaunchEntry.NewChat)),
            CapsuleLauncher.resolve(mine, emptyList(), canTalk = false))
        assertEquals(4, slots(CapsuleLauncher.items(idle, null, mine, emptyList(), canTalk = false)).size)
        // Default入口都占了", "New chat也在别格:接着往后找(Voice call)
        val more = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Saved, "gone"))
        val noTalk = listOf(LaunchSlot(LaunchEntry.Favorites)) + more.drop(1)
        assertEquals(LaunchSlot(LaunchEntry.Talk), CapsuleLauncher.resolve(more, emptyList(), canTalk = true)[3])
        assertEquals(LaunchSlot(LaunchEntry.Favorites), CapsuleLauncher.resolve(more, emptyList(), canTalk = false)[3])
        assertEquals(LaunchSlot(LaunchEntry.AskScreen), CapsuleLauncher.resolve(noTalk, emptyList(), canTalk = false)[3])
        val full = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Favorites), LaunchSlot(LaunchEntry.Saved, "gone"))
        assertEquals(LaunchSlot(LaunchEntry.Type), CapsuleLauncher.resolve(full, emptyList(), canTalk = false)[3])
        val extras = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites), LaunchSlot(LaunchEntry.Saved, "gone"))
        val withNewChat = listOf(LaunchSlot(LaunchEntry.Saved, "gone"), LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites))
        assertEquals(LaunchSlot(LaunchEntry.NewChat), CapsuleLauncher.resolve(extras, emptyList(), canTalk = false)[3])
        assertEquals(LaunchSlot(LaunchEntry.NewChat), CapsuleLauncher.resolve(withNewChat, emptyList(), canTalk = false)[0])
    }

    @Test fun talkIsDroppedWhenVoiceIsOff() {
        val items = CapsuleLauncher.items(idle, null, CapsuleLauncher.DEFAULT, emptyList(), canTalk = false)
        assertTrue(slots(items).none { it.entry == LaunchEntry.Talk })
        assertEquals(4, items.size)
        // 删了的那格不Use成用不了的Talk
        val mine = listOf(LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Saved, "gone"), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.OpenVexiaZovex))
        val swapped = CapsuleLauncher.items(idle, null, mine, emptyList(), canTalk = false)
        assertEquals(listOf(LaunchEntry.NewChat, LaunchEntry.AskScreen, LaunchEntry.Type, LaunchEntry.OpenVexiaZovex), slots(swapped).map { it.entry })
        val noAsk = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Saved, "gone"), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.OpenVexiaZovex))
        assertEquals(listOf(LaunchEntry.AskScreen, LaunchEntry.Favorites, LaunchEntry.Type, LaunchEntry.OpenVexiaZovex),
            slots(CapsuleLauncher.items(idle, null, noAsk, emptyList(), canTalk = false)).map { it.entry })
    }

    @Test fun unpinningADeletedMiniAppFillsTheSlotWithAFreeEntry() {
        val mine = listOf(LaunchSlot(LaunchEntry.MiniApp, "ledger-3f9a"), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites))
        // 删Mini apps时那一格存成还不在四格里的Default入口,和Settings页", "扇形按「删了」算出来的一样
        assertEquals(CapsuleLauncher.resolve(mine, emptyList(), canTalk = true, miniApps = emptyMap()), CapsuleLauncher.unpin(mine, "ledger-3f9a", canTalk = true))
        assertEquals(LaunchSlot(LaunchEntry.AskScreen), CapsuleLauncher.unpin(mine, "ledger-3f9a", canTalk = true)[0])
        // 别的Mini apps", "Saved tasks那格不动;没钉着时原样Back
        val two = listOf(LaunchSlot(LaunchEntry.MiniApp, "a-0001"), LaunchSlot(LaunchEntry.MiniApp, "b-0002"), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.Type))
        assertEquals(listOf(LaunchSlot(LaunchEntry.MiniApp, "a-0001"), LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.Type)),
            CapsuleLauncher.unpin(two, "b-0002", canTalk = true))
        assertEquals(two, CapsuleLauncher.unpin(two, "c-0003", canTalk = true))
        // 没开Voice时不Use成「Talk」
        val noAsk = listOf(LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.MiniApp, "a-0001"), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.OpenVexiaZovex))
        assertEquals(LaunchSlot(LaunchEntry.Favorites), CapsuleLauncher.unpin(noAsk, "a-0001", canTalk = false)[1])
    }

    @Test fun tapLabelSaysTheCapsuleOpensShortcuts() {
        // 点了出扇形的Look:Reading the screenSpeak「Open shortcuts」,不Speak「Expand this task」
        for (kind in listOf(CapsuleKind.Idle, CapsuleKind.Running, CapsuleKind.Held, CapsuleKind.Done, CapsuleKind.Failed, CapsuleKind.KeptPage, CapsuleKind.Notice)) {
            assertEquals(kind.name, "Open shortcuts", CapsuleLauncher.tapLabel(kind, noteOpensVexiaZovex = false))
        }
        // 急事", "交到You手Up时照旧直接Expand卡片,Speak法不变
        for (kind in listOf(CapsuleKind.NeedConfirm, CapsuleKind.NeedAnswer, CapsuleKind.NeedTakeover, CapsuleKind.NeedStep, CapsuleKind.HandedOver)) {
            assertEquals(kind.name, "Expand this task", CapsuleLauncher.tapLabel(kind, noteOpensVexiaZovex = false))
        }
        // 胶囊Up闪着一句", "点它Open Vexia Zovex 时照旧
        assertEquals("Open Vexia Zovex", CapsuleLauncher.tapLabel(CapsuleKind.Idle, noteOpensVexiaZovex = true))
    }

    @Test fun statusLabelReadsTheState() {
        assertEquals("See progress · 订周六的票", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Running, "订周六的票")))
        assertEquals("看结果 · 订周六的票 · Done", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Done, "订周六的票")))
        assertEquals("See background page", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.KeptPage, null)))
        assertEquals("看提醒 · 3 条", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Notice, null, 3)))
        assertEquals("看结果 · 订周六的票 · Could not finish it", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Failed, "订周六的票")))
        assertEquals("看结果 · 订周六的票 · Stopped", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Cancelled, "订周六的票")))
        assertEquals("See progress · 订周六的票", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Held, "订周六的票")))
    }

    @Test fun statusLabelWithoutTitleDropsTheTitle() {
        // 拿不到任务名(or只有空白)时不留一个空着的「 · 」
        assertEquals("See progress", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Running, null)))
        assertEquals("See progress", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Held, "  ")))
        assertEquals("看结果 · Done", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Done, null)))
        assertEquals("看结果 · Could not finish it", CapsuleLauncher.statusLabel(ArcItem.Status(CapsuleKind.Failed, " ")))
    }

    @Test fun targetIsFreshWhileATaskIsActive() {
        val run = CapsuleRun(key = "r1", conversationId = "c1", state = TaskState.Idle)
        val running = CardRun(run, CapsuleKind.Running, "正在做")
        val done = CardRun(run, CapsuleKind.Done, "Done")
        assertEquals(CardView.Chat(null, fresh = true), CapsuleLauncher.target(listOf(done, running), lastChat))
        assertEquals(lastChat, CapsuleLauncher.target(listOf(done), lastChat))
        assertEquals(lastChat, CapsuleLauncher.target(emptyList(), lastChat))
    }

    @Test fun savedTaskWithoutBlanksIsSentStraightAway() {
        assertEquals(SavedAction.Send, CapsuleLauncher.savedAction(RecommendedTask("t", "查Delivery", "查Delivery", fillIn = false)))
        // 标了要填", "Notes词里却None待填的空:None可填的,照样Send now(和Conversations页一样)
        assertEquals(SavedAction.Send, CapsuleLauncher.savedAction(RecommendedTask("t", "查Delivery", "查Delivery", fillIn = true)))
    }

    @Test fun savedTaskWithBlanksOpensTheCardToFill() {
        assertEquals(SavedAction.Fill, CapsuleLauncher.savedAction(RecommendedTask("t", "查Delivery", "查Delivery {{单号}}", fillIn = true)))
    }

    @Test fun aRunningTaskSkipsTheIdleLoad() {
        val running = CardRun(CapsuleRun(key = "r1", conversationId = "c1", state = TaskState.Idle), CapsuleKind.Running, "正在做")
        val done = CardRun(CapsuleRun(key = "r2", conversationId = "c2", state = TaskState.Idle), CapsuleKind.Done, "Done")
        // 有任务在进行:None读盘就知道是New chat,点了马Up开
        assertEquals(CardView.Chat(null, fresh = true), CapsuleLauncher.busyTarget(listOf(done, running)))
        // None在进行的:得先读空闲卡片接着的那个
        assertEquals(null, CapsuleLauncher.busyTarget(listOf(done)))
        assertEquals(null, CapsuleLauncher.busyTarget(emptyList()))
    }

    @Test fun launchIsDroppedWhenTheCapsuleTurnsUrgentOrGoes() {
        // 读盘那一Down胶囊变成了急事", "交到You手Up,or者没了:这一Down不算了
        listOf(CapsuleKind.NeedConfirm, CapsuleKind.NeedAnswer, CapsuleKind.NeedStep, CapsuleKind.NeedTakeover, CapsuleKind.HandedOver)
            .forEach { assertFalse(it.name, CapsuleLauncher.keepsLaunch(it)) }
        assertFalse(CapsuleLauncher.keepsLaunch(null))
        listOf(CapsuleKind.Idle, CapsuleKind.Running, CapsuleKind.Done, CapsuleKind.Notice, CapsuleKind.KeptPage)
            .forEach { assertTrue(it.name, CapsuleLauncher.keepsLaunch(it)) }
    }

    @Test fun savedFillCannotSendUntilEveryBlankIsFilled() {
        val fill = SavedFill(RecommendedTask("t", "寄东西", "把 {{物品}} 寄到 {{Address}}", fillIn = true))
        assertEquals(listOf("物品", "Address"), fill.fields)
        assertEquals(null, fill.text)
        assertEquals(null, fill.with(0, "书").text)
        // 只有空格不算填了
        assertEquals(null, fill.with(0, "书").with(1, "  ").text)
        val text = fill.with(0, "书").with(1, "Beijing").text
        assertEquals("把 书 寄到 Beijing", text)
        assertFalse(text!!.contains("{{"))
    }

    @Test fun savedFillWithTooManyBlanksNeverSends() {
        val prompt = (1..TaskTemplate.MAX_FIELDS + 1).joinToString(" ") { "{{项$it}}" }
        var fill = SavedFill(RecommendedTask("t", "太多", prompt, fillIn = true))
        assertTrue(fill.tooMany)
        assertEquals(TaskTemplate.MAX_FIELDS, fill.fields.size)
        fill.fields.indices.forEach { fill = fill.with(it, "x") }
        assertEquals(null, fill.text)
    }

    @Test fun candidatesSkipWhatIsAlreadyInTheFour() {
        val saved = listOf(RecommendedTask("t1", "查Delivery", "查Delivery"), RecommendedTask("t2", "订外卖", "订外卖"))
        val mine = listOf(LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Saved, "t2"), LaunchSlot(LaunchEntry.Favorites))
        // New chat", "Voice call", "教 Vexia Zovex", "Open Vexia Zovex", "每条Saved tasks", "Default四个里不在四格的;已在四格里的都不列
        assertEquals(
            listOf(
                LaunchSlot(LaunchEntry.VoiceCall), LaunchSlot(LaunchEntry.Teach), LaunchSlot(LaunchEntry.OpenVexiaZovex),
                LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.AskScreen), LaunchSlot(LaunchEntry.Talk),
            ),
            CapsuleLauncher.candidates(mine, saved),
        )
    }

    @Test fun replacingASlotNeverMakesADuplicate() {
        val four = CapsuleLauncher.DEFAULT
        assertEquals(
            listOf(LaunchSlot(LaunchEntry.NewChat), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Favorites)),
            CapsuleLauncher.replace(four, 0, LaunchSlot(LaunchEntry.NewChat)),
        )
        // Use成别格已有的", "越界:原样不动,存Down的总是四个不重复的
        assertEquals(four, CapsuleLauncher.replace(four, 0, LaunchSlot(LaunchEntry.Talk)))
        assertEquals(four, CapsuleLauncher.replace(four, 4, LaunchSlot(LaunchEntry.NewChat)))
        assertEquals(four, CapsuleLauncher.replace(four, -1, LaunchSlot(LaunchEntry.NewChat)))
    }

    @Test fun reorderFollowsTheDraggedKeys() {
        val four = listOf(LaunchSlot(LaunchEntry.Type), LaunchSlot(LaunchEntry.Saved, "t1"), LaunchSlot(LaunchEntry.Talk), LaunchSlot(LaunchEntry.Favorites))
        val keys = four.map(CapsuleLauncher::key)
        assertEquals(listOf("Type", "Saved:t1", "Talk", "Favorites"), keys)
        assertEquals(listOf(four[1], four[0], four[2], four[3]), CapsuleLauncher.reorder(four, listOf(keys[1], keys[0], keys[2], keys[3])))
        // 不是这四格的一种排法(少了", "多了", "认不出):原样不动
        assertEquals(four, CapsuleLauncher.reorder(four, keys.take(3)))
        assertEquals(four, CapsuleLauncher.reorder(four, listOf(keys[0], keys[0], keys[2], keys[3])))
        assertEquals(four, CapsuleLauncher.reorder(four, listOf("NewChat", keys[1], keys[2], keys[3])))
    }

    @Test fun holdToTalkOffMakesLongPressDoNothing() {
        assertEquals(CapsuleLongPress.Talk, CapsuleLauncher.longPress(canTalk = true, holdToTalk = true))
        // 关了「Hold capsule to talk」:Long-pressing什么都不做(不Talk,也不当成点了一DownExpand扇形)
        assertEquals(CapsuleLongPress.Ignore, CapsuleLauncher.longPress(canTalk = true, holdToTalk = false))
        // 本来就Speak不了话(Voice inputNone", "那一条", "藏在边Up):照旧是点按
        assertEquals(CapsuleLongPress.Tap, CapsuleLauncher.longPress(canTalk = false, holdToTalk = true))
        assertEquals(CapsuleLongPress.Tap, CapsuleLauncher.longPress(canTalk = false, holdToTalk = false))
    }
}
