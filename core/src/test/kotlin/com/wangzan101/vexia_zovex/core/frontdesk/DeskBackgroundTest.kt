package com.wangzan101.vexia_zovex.core.frontdesk

import com.wangzan101.vexia_zovex.core.agent.DeskTurn
import com.wangzan101.vexia_zovex.core.agent.Turn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskBackgroundTest {
    private val asked = mutableListOf<String>()
    private val background = deskBackground({ emptyList() }) { q -> asked += q; "- User不吃辣" }

    // Live callNone每轮的背景附注:开场画一次,任务板之外带Up按这条会话Recent一句User原话检索的Memory
    @Test fun theOpeningCarriesMemoryForTheLatestUserWords() = runBlocking {
        val prior = listOf(
            Turn("帮我订日料", "OK", DeskTurn.STATUS),
            Turn("Tomorrow订个川菜馆", "OK", DeskTurn.STATUS),
            Turn(" ", "订OK了", DeskTurn.REPORT_STATUS),
        )
        val opening = background.opening(prior)!!
        assertEquals(listOf("Tomorrow订个川菜馆"), asked)
        assertTrue(opening, opening.contains(DeskBackground.MEMORY_HEADING))
        assertTrue(opening.contains("- User不吃辣"))
    }

    // 前台得知道User有哪些Mini apps(E3):不然「午饭花了 32 块」只会反问记到哪,「关于账本：…」也认不出来
    @Test fun miniAppsComeAfterMemoryUnderTheirOwnHeading() = runBlocking {
        val said = mutableListOf<String>()
        val withApps = deskBackground({ emptyList() }, { "- User不吃辣" }) { q -> said += q; "账本 · 记花销时用" }
        val text = withApps.render("午饭花了 32 块")!!
        assertEquals(listOf("午饭花了 32 块"), said)
        val heading = text.indexOf(DeskBackground.miniAppsHeading())
        assertTrue(text, heading > text.indexOf(DeskBackground.MEMORY_HEADING))
        assertTrue(text, text.endsWith("${DeskBackground.miniAppsHeading()}\n账本 · 记花销时用"))
    }

    // Data source只有User能在Mini apps页里Open(真机 27e:前台派子任务去开,子任务折腾十步后叫User去系统Settings):Mini apps那一段要写明", "并Speak去哪点
    @Test fun miniAppsSectionSaysOnlyTheUserSwitchesDataSourcesOnAndWhere() {
        val heading = DeskBackground.miniAppsHeading()
        assertTrue(heading, "only be switched on by the user" in heading && "menu → Data sources" in heading && "notification access" in heading)
    }

    @Test fun noMiniAppsNoSection() = runBlocking {
        val none = deskBackground({ emptyList() }, { null }) { null }
        assertNull(none.render("YouOK"))
        // 原来的两参数写法照旧:NoneMini apps这一段
        assertNull(deskBackground({ emptyList() }) { null }.render("YouOK"))
    }

    @Test fun aNewConversationOpensWithoutMemory() = runBlocking {
        assertNull(background.opening(emptyList()))
        assertTrue(asked.isEmpty())
    }
}
