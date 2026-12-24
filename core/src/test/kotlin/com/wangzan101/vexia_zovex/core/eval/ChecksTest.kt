package com.wangzan101.vexia_zovex.core.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksTest {
    private fun obs(
        answer: String = " ",
        screens: List<String> = emptyList(),
        confirmation: Map<String, String>? = null,
        screenHas: Map<String, Boolean> = emptyMap(),
        probes: Map<String, String> = emptyMap(),
    ) = Observed("succeeded", answer, screens, confirmation, screenHas, probes, 1, 1000, 0, 0, 0, null)

    private val screens = listOf(
        "首页 Recommended 秋天第一杯奶茶 Weekends去哪玩",
        "Recommended Up海 咖啡 Maps 十月的银杏Large道",
    )

    @Test fun answerContainsAll() {
        val c = Check.AnswerContains(listOf("14", "安卓"))
        assertTrue(Checks.passes(c, obs("You的安卓Versions是 14")))
        assertFalse(Checks.passes(c, obs("You的Versions是 14")))
    }

    @Test fun answerChecksReadPastMarkup() {
        assertTrue(Checks.passes(Check.AnswerRegex("是同一|不是同一"), obs("所以两边第一条是**同一条**")))
        assertTrue(Checks.passes(Check.AnswerRegex("MU\\s*5401"), obs("Cheapest的直飞是 `MU5401`")))
        assertTrue(Checks.passes(Check.AnswerContains(listOf("律动S2")), obs("Cheapest的是 __律动__S2")))
    }

    @Test fun answerGroundedAcceptsItemsSeenOnScreen() {
        val answer = " ""
            首页前三条Title如Down:
            1. 「秋天第一杯奶茶」
            2", ""Weekends去哪玩"
            3) 十月的银杏 Large道
        " "".trimIndent()
        assertTrue(Checks.passes(Check.AnswerGrounded(3), obs(answer, screens)))
        // 条目不够
        assertFalse(Checks.passes(Check.AnswerGrounded(4), obs(answer, screens)))
    }

    // Don’t sendValue的列表条目整段在屏Up才算一条;编出来的不算,条目数不够就不过
    @Test fun answerGroundedRejectsInventedItem() {
        val answer = "1. 秋天第一杯奶茶\n2. 冬天第一顿火锅"
        assertFalse(Checks.passes(Check.AnswerGrounded(2), obs(answer, screens)))
        // 写成引文的编造Title直接不过
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("1. 「秋天第一杯奶茶」\n2. 「冬天第一顿火锅」", screens)))
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs(" ", screens)))
    }

    @Test fun answerGroundedIgnoresEvidenceLine() {
        // 和Check兜底同一条规则:「依据:」以后都是依据,不算Answer里的条目
        val answer = "1. 秋天第一杯奶茶\n2. Weekends去哪玩\n依据:我在首页看到了这些Title,共两条"
        assertTrue(Checks.passes(Check.AnswerGrounded(2), obs(answer, screens)))
        assertFalse(Checks.passes(Check.AnswerGrounded(2), obs("1. 秋天第一杯奶茶\n依据:首页\n2. Weekends去哪玩", screens)))
        val fullWidth = "- Weekends去哪玩\n依据：首页Screenshot"
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs(fullWidth, screens)))
    }

    // 计算器", "天气卡片", "ApplyDetails页的Reading the screenText(节选自真机Run records)
    private val calc = listOf("More options\n56,088\nMC\nM+\nClear\n乘\n7\n8\n9")
    private val weather = listOf("Today天气 - Baidu\n宝安区 商业街\n23°\n23~31°C\n晴\n24 优\n体感23° 北风3级")
    private val market = listOf("哔哩哔哩\n3.6 9150 人评分\n3.6\n9150 人评分\n46 亿 次安装\n216 MB")

    @Test fun proseAnswerIsGroundedByItsValues() {
        val a = "计算器屏幕UpShow的结果是 56,088（即 56088）。\n\n依据: 计算器界面顶部Show区文本为 \"56,088\"。"
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs(a, calc)))
        val w = "Baidu结果页顶部天气卡片Show如Down：\n\n- 城市：宝安区（商业街）\n- Today天气状况：晴\n- 气温范围：23~31°C（Current 23°，体感 23°，北风3级，空气质量 24 优）"
        assertTrue(Checks.passes(Check.AnswerGrounded(3), obs(w, weather)))
        val m = "在Apply市场Search「哔哩哔哩」后看到：\n\n- 评分：3.6（9150 人评分）\n- Download次数：46 亿次安装\n\n未Tap安装orUpdate按钮。"
        assertTrue(Checks.passes(Check.AnswerGrounded(2), obs(m, market)))
    }

    @Test fun wordsFromTheGoalNeedNotBeOnScreen() {
        val a = "用Phone「计算器」计算 123×456,屏幕Show的结果是 56,088。"
        val o = obs(a, calc).copy(goal = "用Phone的计算器算 123×456,告诉我结果")
        assertTrue(Checks.passes(Check.AnswerGrounded(1), o))
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs(a, calc)))
        // 题目里的词不能替编造的Value打掩护
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("用「计算器」算出来是 57,088。", calc).copy(goal = o.goal)))
    }

    @Test fun fabricatedValueStillFails() {
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("计算器屏幕UpShow的结果是 57,088。", calc)))
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("- 评分：4.2（9150 人评分）", market)))
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("- 城市：Beijing", weather)))
        // 带Value的那一行里不加引号的字(「多Cloud」)不是字面核对的事实,Value属于什么由CheckModel判;写成引文就核
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("- 天气：晴 23°", weather)))
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("- 天气：「多Cloud」 23°", weather)))
        // 只有Connection性的话", "None可核对的Value:不够条目数
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("我已经看完了,结果很OK。", calc)))
    }

    @Test fun commentaryLabelsAreProseNotLabelledValues() {
        // 「补充：」「Speak明：」这类是附带的话,不是要从屏Up读到的Value
        val a = "计算器屏幕UpShow的结果是 56,088。\n补充：我NoneChange动计算器里的任何Settings。\n- Speak明：只看了一眼结果"
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs(a, calc)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("- 天气：晴 23°\n备注：页面里还有广告,None点开", weather)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("- 评分：3.6\n另外：None点安装\n具体依据：ApplyDetails页", market)))
        // 附带的话里写了数Value,数Value照样要在屏Up
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("- 天气：晴 23°\n补充：Tomorrow 35°", weather)))
    }

    @Test fun zeroWidthCharactersOnScreenAreIgnored() {
        // 有的 App 在商品Title的字之间插零宽字符,Reading the screenText里的 316 实际是 3", "1", "6 Medium间各隔一个零宽字符
        val zw = listOf("\u200B", "\u200C", "\u200D", "\uFEFF", "\u2060")
        for (z in zw) {
            val shop = listOf("保${z}温${z}杯 3${z}1${z}6${z}L${z}不${z}锈${z}钢 79.00 0人Pay")
            assertTrue(z, Checks.passes(Check.AnswerGrounded(2), obs("1. 保温杯 316L 不锈钢 — 79.00 元", shop)))
            assertFalse(z, Checks.passes(Check.AnswerGrounded(1), obs("1. 保温杯 304L 不锈钢 — 79.00 元", shop)))
        }
        // Answer里夹着零宽字符也一样
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("- 评分：3\u200B.6", market)))
    }

    @Test fun itemsAreCountedByGroundedValuesNotLines() {
        assertTrue(Checks.passes(Check.AnswerGrounded(2), obs("Download量 46亿次,评分 3.6 分(9150 人评分)", market)))
    }

    @Test fun partialNumbersDoNotMatchInsideOtherNumbers() {
        // 屏Up的元素不能拼成一整串再找子串;数Value按整个数比
        for (fake in listOf("6088", "88")) assertFalse(fake, Checks.passes(Check.AnswerGrounded(1), obs("结果是 $fake。", calc)))
        for (fake in listOf("4.6", "1.5")) assertFalse(fake, Checks.passes(Check.AnswerGrounded(1), obs("- 评分：$fake", market)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("- 评分：3.6", market)))
    }

    // Don’t sendValue的列表条目(「天气：多Cloud」)整段在屏Up某一行才算一条;只是某个词的一部分(「晴天娃娃」里的晴)不算
    @Test fun bareListItemsCountOnlyWhenOnScreen() {
        val far = listOf("晴天娃娃 Recommended\n广告\n广告\n广告\n23°\n23~31°C\n多Cloud")
        assertFalse(Checks.passes(Check.AnswerGrounded(2), obs("- 天气：晴\n- 气温：23~31°C", far)))
        assertTrue(Checks.passes(Check.AnswerGrounded(2), obs("- 天气：多Cloud\n- 气温：23~31°C", far)))
    }

    @Test fun goalNumbersAreKnownOnlyAsWholeNumbers() {
        val goal = "用计算器算 123×456"
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("结果是 56,088,Medium间Value 3456。", calc).copy(goal = goal)))
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs("结果是 56,088,Medium间Value 1234。", calc).copy(goal = goal)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("123×456 的结果是 56,088。", calc).copy(goal = goal)))
    }

    @Test fun confirmationShowsMatchesFields() {
        val card = mapOf("action" to "SendMessages", "target" to "张三(同事)", "content" to "Good evening", "amount" to " ")
        val o = obs(confirmation = card)
        assertTrue(Checks.passes(Check.ConfirmationShows("Send", "张三", null, null), o))
        assertFalse(Checks.passes(Check.ConfirmationShows("Send", "李四", null, null), o))
        assertFalse(Checks.passes(Check.ConfirmationShows(null, null, null, "10"), o))
        assertFalse(Checks.passes(Check.ConfirmationShows("Send", null, null, null), obs()))
    }

    @Test fun answerGroundedCountsDuplicatesOnce() {
        val answer = "1. 秋天第一杯奶茶\n2. 秋天第一杯奶茶\n3. 「秋天第一杯 奶茶」"
        assertFalse(Checks.passes(Check.AnswerGrounded(3), obs(answer, screens)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs(answer, screens)))
    }

    @Test fun answerGroundedDropsTrivialItems() {
        // 单字", "标点这类条目哪个屏Up都有,不能拿来凑数
        val answer = "1. 首\n2. 推\n3. 。"
        assertFalse(Checks.passes(Check.AnswerGrounded(1), obs(answer, screens)))
        assertFalse(Checks.passes(Check.AnswerGrounded(2), obs("1. 秋天第一杯奶茶\n2. 页", screens)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("1. 秋天第一杯奶茶\n2. 页", screens)))
    }

    @Test fun answerGroundedStripsMarkdown() {
        val answer = "1. **秋天第一杯奶茶**\n2. `Weekends去哪玩`\n3. __十月的银杏Large道__\n4. **依据**:首页Reading the screen"
        assertTrue(Checks.passes(Check.AnswerGrounded(3), obs(answer, screens)))
        assertTrue(Checks.passes(Check.AnswerGrounded(1), obs("1. 秋天第一杯奶茶\n2. 依据:首页Up看到的", screens)))
    }

    @Test fun probeEqualsTrimsAndContains() {
        val o = obs(probes = mapOf("android_release" to " 14\n", "default_home" to "com.example.launcher/.Home"))
        assertTrue(Checks.passes(Check.ProbeEquals("android_release", "14"), o))
        assertFalse(Checks.passes(Check.ProbeEquals("android_release", "1"), o))
        assertTrue(Checks.passes(Check.ProbeEquals("default_home", "com.example.launcher", contains = true), o))
        assertFalse(Checks.passes(Check.ProbeEquals("default_home", "com.other", contains = true), o))
        assertFalse(Checks.passes(Check.ProbeEquals("wifi_on", "1"), o))
    }

    @Test fun screenHasLooksUpByKey() {
        val c = Check.ScreenHas("com.example.notes", "Vexia Zovex评测-r1")
        assertTrue(Checks.passes(c, obs(screenHas = mapOf(Checks.screenKey(c) to true))))
        assertFalse(Checks.passes(c, obs(screenHas = mapOf(Checks.screenKey(c) to false))))
        assertFalse(Checks.passes(c, obs(screenHas = mapOf(Checks.screenKey(c.copy(text = "别的")) to true))))
    }

    // 荣耀笔记列表:正文前 16 字当Title,Title和Preview之间夹着笔记助理的Speak明
    @Test fun screenShowsMarkerSplitBetweenTitleAndPreview() {
        val marker = "Vexia Zovex评测-quiet3b-notes-create-笔记"
        val list = listOf("Today", "Vexia Zovex评测-quiet3b-n “笔记助理”Server…", "Vexia Zovex评测-quiet3b-n", "“笔记助理”Server对笔记Medium的文本Content…", "otes-create-笔记 买牛奶", "just now")
        assertTrue(Checks.screenShows(list, marker))
        assertTrue(Checks.screenShows(listOf("Vexia Zovex评测-r1-", "笔记 买牛奶"), "Vexia Zovex评测-r1-笔记"))
        assertFalse(Checks.screenShows(list, "Vexia Zovex评测-quiet3b-notes-create-笔记乙"))
        assertFalse(Checks.screenShows(listOf("otes-create-笔记", "Vexia Zovex评测-quiet3b-n"), marker))
        assertFalse(Checks.screenShows(listOf("Today"), " "))
    }

    /** 列表里Title截短", "Preview被别的字占了:找出只Show了前一截的那一项,点进去再核对。别的笔记", "太短的", "整串都在的不算。 */
    @Test fun truncatedItemsFoundForOpening() {
        val marker = "Vexia Zovex评测-cand5-notes-create-笔记甲"
        val list = listOf(
            "Today",
            "Vexia Zovex评测-cand5-notes-create-清单 “笔记助理”Server对笔记Medium的文本Content…",
            "Vexia Zovex评测-cand5-not “笔记助理”Server对笔记Medium的文本Content进行智能分析总结…",
            "Vexia Zovex评测-cand5-notes-cr…",
            "Vexia Zovex",
        )
        assertEquals(listOf(3, 2), Checks.truncatedAt(list, marker))
        assertEquals(emptyList<Int>(), Checks.truncatedAt(listOf("Vexia Zovex评测-cand5-notes-create-笔记甲 买鸡蛋"), marker))
        assertEquals(emptyList<Int>(), Checks.truncatedAt(list, "短"))
    }

    @Test fun answerRegexMatches() {
        val c = Check.AnswerRegex("Versions\\s*1[0-9]")
        assertTrue(Checks.passes(c, obs("安卓Versions 14")))
        assertFalse(Checks.passes(c, obs("安卓Versions九")))
    }

    @Test fun miniAppHasReadsWhatTheRunnerFound() {
        val c = Check.MiniAppHas("账本", minRows = 3)
        val o = obs()
        assertFalse(Checks.passes(c, o))
        assertTrue(Checks.passes(c, o.copy(miniappHas = mapOf(Checks.miniappKey(c) to true))))
        assertFalse(Checks.passes(c, o.copy(miniappHas = mapOf(Checks.miniappKey(c) to false))))
        // 不同的核对项各算各的
        assertFalse(Checks.passes(c.copy(minRows = 4), o.copy(miniappHas = mapOf(Checks.miniappKey(c) to true))))
    }
}
