package com.wangzan101.vexia_zovex.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.cap.web.WebUrlPolicy
import com.wangzan101.vexia_zovex.i18n.tr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** UserBrowser里跳 App 的链接:有 App 接就问,None就走备用URLorApply商店,都None就Speak打不开(按真机Up装的 App 解析)。 */
@RunWith(AndroidJUnit4::class)
class AppLinksTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx = instr.targetContext

    private fun plan(url: String) = AppLinks.plan(ctx, WebUrlPolicy.external(url)!!)

    @Test fun appThatCanHandleItIsAsked() {
        val p = plan("tel:10086")
        assertTrue("$p", p is AppLinks.Plan.Ask && !p.store)
    }

    @Test fun noAppAndNoFallbackIsNone() {
        assertEquals(AppLinks.Plan.None, plan("vexia_zovexnoapp://open?x=1"))
    }

    @Test fun missingAppUsesSiteFallback() {
        val p = plan("intent://item/1#Intent;scheme=vexia_zovexnoapp;package=com.example.notinstalled;S.browser_fallback_url=https%3A%2F%2Fm.example.com%2Fitem;end")
        assertEquals("https://m.example.com/item", (p as AppLinks.Plan.Fallback).url)
    }

    @Test fun missingAppWithPackageGoesToStoreWhenThereIsOne() {
        val p = plan("intent://item/1#Intent;scheme=vexia_zovexnoapp;package=com.example.notinstalled;end")
        // PhoneUp有Apply商店就问要不要去装,None就打不开
        assertTrue("$p", (p is AppLinks.Plan.Ask && p.store) || p == AppLinks.Plan.None)
    }

    @Test fun addressBarAndPageLinksTakeTheSamePath() {
        lateinit var browser: UserBrowser
        instr.runOnMainSync { browser = UserBrowser.of(ctx) }
        instr.runOnMainSync { assertNull(browser.open("vexia_zovexnoapp://open")) }
        assertEquals(tr(R.string.browser_app_link_none), browser.notice.value)
        instr.runOnMainSync { browser.noticeShown(); assertNull(browser.open("tel:10086")) }
        val ask = browser.appLink.value
        assertNotNull(ask)
        instr.runOnMainSync { browser.answerAppLink(ask!!.id, false) }
        assertNull(browser.appLink.value)
    }
}
