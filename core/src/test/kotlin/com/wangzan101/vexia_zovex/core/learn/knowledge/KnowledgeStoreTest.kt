package com.wangzan101.vexia_zovex.core.learn.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun entry(
    name: String, display: String = name, pkgs: List<String> = emptyList(), domains: List<String> = emptyList(),
    aliases: List<String> = emptyList(), body: String? = "正文$name", surface: Surface = Surface.Android,
) = KnowledgeEntry(name, display, surface, pkgs, domains, aliases, null, " ", body)

class KnowledgeStoreTest {
    private val bundled by lazy { KnowledgeStore.loadBundled() }

    @Test fun byPackageFindsWechat() {
        val e = KnowledgeStore(bundled).byPackage("com.tencent.mm")
        assertNotNull(e); assertEquals("WeChat", e!!.display)
        assertTrue(e.body!!.contains("联系人"))
    }

    @Test fun trialComesOnlyFromLearnedDraft() {
        val bundledA = listOf(entry("a", pkgs = listOf("p.a")))
        assertTrue(!KnowledgeStore(bundledA).byPackage("p.a")!!.trial)
        val trial = KnowledgeStore(bundledA, learnedNotes = mapOf("a" to LearnedNote("- 草稿", trial = true))).byPackage("p.a")!!
        assertTrue(trial.trial)
        assertTrue(trial.body!!.contains("- 草稿") && trial.body!!.contains("on trial"))
        val verified = KnowledgeStore(bundledA, learnedNotes = mapOf("a" to LearnedNote("- 已核实的补充", trial = false))).byPackage("p.a")!!
        assertTrue(!verified.trial && verified.body!!.contains("- 已核实的补充"))
        // 自学补充的起草要看的是Built in正文本身,Don’t send补充
        assertEquals(KnowledgeStore(bundledA).byPackage("p.a")!!.body, KnowledgeStore(bundledA, learnedNotes = mapOf("a" to LearnedNote("- x", true))).builtIn("a"))
    }

    @Test fun matchTaskByAlias() {
        val hit = KnowledgeStore(bundled).matchTask("帮我在 weixin Up给Small王发Messages")
        assertEquals("wechat", hit.first().name)
    }

    @Test fun matchTaskUsesWordBoundariesForAscii() {
        assertTrue(KnowledgeStore(listOf(entry("mm", aliases = listOf("mm")))).matchTask("run command now").isEmpty())
    }

    @Test fun matchTaskByDomainAndBodyFirst() {
        val store = KnowledgeStore(listOf(
            entry("stub", "某站", domains = listOf("example.com"), body = null, surface = Surface.Web),
            entry("full", "某站", domains = listOf("example.com"), surface = Surface.Web),
        ))
        assertEquals(listOf("full", "stub"), store.matchTask("Open https://www.example.com/a", 5).map { it.name })
    }

    @Test fun appWithoutHandwrittenProfileUsesSkillBody() {
        val e = KnowledgeStore(bundled).byPackage("com.taobao.idlefish")
        assertNotNull(e); assertTrue(e!!.body!!.contains("二手"))
    }

    @Test fun handwrittenProfileBodyComesFirst() {
        val body = KnowledgeStore(bundled).byPackage("com.tencent.mm")!!.body!!
        assertTrue(body.startsWith("## 是什么"))
        assertTrue(body.contains("## 界面"))
    }

    @Test fun appAndSiteAreCrossLinked() {
        val store = KnowledgeStore(bundled)
        val app = store.byPackage("com.zhihu.android")!!
        val site = store.byDomain("www.zhihu.com")!!
        assertEquals(Surface.Android, app.surface); assertEquals(listOf("zhihu.com"), app.related)
        assertEquals(Surface.Web, site.surface); assertEquals(listOf("zhihu"), site.related)
        assertEquals("zhihu", site.service)
        // 任务开头同一Server只给一份
        assertEquals(1, store.matchTask("用知乎看Today的热榜", 5).count { it.service == "zhihu" })
    }

    @Test fun profileMergesStubAliases() {
        val e = KnowledgeStore(bundled).byPackage("com.xingin.xhs")!!
        assertNotNull(e.body); assertTrue("xhs" in e.aliases); assertEquals("android", e.surface.name.lowercase())
    }

    @Test fun genericAndNumericAliasesDoNotOverMatch() {
        val store = KnowledgeStore(bundled)
        assertTrue(store.matchTask("帮我Settings一个闹钟", 5).none { it.name == "android-settings" })
        assertTrue(store.matchTask("付58元", 5).none { it.name == "58.com" })
        assertEquals("xiaohongshu", store.matchTask("OpenSmall红书").first().name)
        assertTrue(store.matchTask("OpenSettings,Report安卓Versions号", 5).any { it.name == "android-settings" })
    }

    @Test fun brandWordFollowedByAnotherAppNameDoesNotPickTheBrandsShopDoc() {
        val store = KnowledgeStore(bundled + listOf(
            entry("mi.com", "Small米商城", domains = listOf("mi.com"), aliases = listOf("Small米商城", "Small米官网", "Small米"), surface = Surface.Web),
            entry("market", "Apply商店", pkgs = listOf("com.example.market"), aliases = listOf("Apply商店")),
        ))
        val goal = "OpenSmall米Apply商店,Search「哔哩哔哩」,告诉我评分"
        // 品牌词后面接着另一个 App 的Name(Apply商店),Speak的是那个 App,不是品牌的商城
        assertTrue(store.matchTask(goal, 5).none { it.name == "mi.com" })
        assertTrue(store.matchTask(goal, 5, installed = listOf("com.example.market" to "Apply商店")).none { it.name == "mi.com" })
        // 直接点名商城照常命Medium
        assertTrue(store.matchTask("Small米商城Up手环多少钱", 5).any { it.name == "mi.com" })
        assertTrue(store.matchTask("Small米Phone多少钱", 5).any { it.name == "mi.com" })
    }

    @Test fun installedLabelsAlsoCountAsAnotherAppName() {
        val store = KnowledgeStore(listOf(entry("brand", "某牌商城", aliases = listOf("某牌"), surface = Surface.Web)))
        assertTrue(store.matchTask("Open某牌乐园Take a look", 5).isNotEmpty())
        assertTrue(store.matchTask("Open某牌乐园Take a look", 5, installed = listOf("com.brand.fun" to "乐园")).isEmpty())
    }

    @Test fun installedAppsDocsComeFirst() {
        val store = KnowledgeStore(listOf(
            entry("a", "甲", pkgs = listOf("p.a"), aliases = listOf("购物助手甲")),
            entry("b", "乙乙", pkgs = listOf("p.b"), aliases = listOf("乙乙")),
        ))
        val text = "用乙乙比一Down购物助手甲Up的价格"
        assertEquals("a", store.matchTask(text, 1).single().name) // 命Medium词更长
        assertEquals("b", store.matchTask(text, 1, installed = listOf("p.b" to "乙乙")).single().name)
    }

    @Test fun linksComeFromTheIndex() {
        val loader = fixtureLoader(mapOf(appMd("demo", listOf("com.example.app"),
            extra = "links: [\"扫一扫 | someapp://scan\", \"活动页 | https://m.example.com/a | com.example.app\"]\n")))
        val e = KnowledgeStore(KnowledgeStore.loadBundled(loader)).byPackage("com.example.app")!!
        assertEquals(listOf(Link("扫一扫", "someapp://scan"), Link("活动页", "https://m.example.com/a", "com.example.app")), e.links)
        assertEquals("正文demo", e.body)
    }

    @Test fun bundledProfilesKeepTheirLinks() {
        // Built inSpeak明书和Skills索引合并后,Speak明书里的链接不丢(None链接的为空列表)
        bundled.forEach { e -> e.links.forEach { assertNull(com.wangzan101.vexia_zovex.core.tool.LinkPolicy.check(null, it.uri, it.packageName)) } }
    }

    @Test fun domainMatchesRespectWordBoundaries() {
        val x = KnowledgeStore(listOf(entry("x", domains = listOf("x.com"))))
        assertTrue(x.matchTask("Open https://x.com/home").any { it.name == "x" })
        assertTrue(x.matchTask("比较 xx.com 和 xxx.com").none { it.name == "x" })
        val zhihu = KnowledgeStore(listOf(entry("zhihu", domains = listOf("zhihu.com"))))
        assertTrue(zhihu.matchTask("Take a look nzhihu.com").none { it.name == "zhihu" })
        assertTrue(zhihu.matchTask("Open https://www.zhihu.com/question/1").any { it.name == "zhihu" })
    }
}
