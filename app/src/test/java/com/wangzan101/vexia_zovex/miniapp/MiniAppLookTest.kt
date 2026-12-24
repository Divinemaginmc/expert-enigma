package com.wangzan101.vexia_zovex.miniapp

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.ResFileTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/**
 * Mini apps页面拿到的主题与Text", "以及页面的Content安全Strategy。
 * 组件库 vexia_zovex-ui.js 的 FALLBACK 是英文兜底：App 给的 `window.vexia_zovexStrings` 少一个键，那处就在外语界面里露英文。
 */
class MiniAppLookTest {
    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }

    @Test fun vexia_zovexStringsCoverEveryFallbackKeyOfTheLibrary() {
        val js = File("src/main/assets/miniapp-lib/1/vexia_zovex-ui.js").readText()
        val block = Regex(" ""var FALLBACK = \{(.*?)\n  \};" "", RegexOption.DOT_MATCHES_ALL).find(js)!!.groupValues[1]
        val keys = Regex(" ""^\s*(\w+):" "", RegexOption.MULTILINE).findAll(block).map { it.groupValues[1] }.toSet()
        assertEquals(23, keys.size)
        assertEquals(keys, MiniAppActivity.STRINGS.keys)
    }

    /** 组件库注册的标签和契约 [ComponentLib.TAGS]（Skills的例子按它检查）是同一套：库里加了组件，契约也要加。 */
    @Test fun libraryRegistersExactlyTheContractTags() {
        val js = File("src/main/assets/miniapp-lib/1/vexia_zovex-ui.js").readText()
        val block = Regex(" ""var defs = \{(.*?)\n  \};" "", RegexOption.DOT_MATCHES_ALL).find(js)!!.groupValues[1]
        val tags = Regex(" ""'(vexia_zovex-[a-z0-9-]+)':" "").findAll(block).map { it.groupValues[1] }.toSet()
        assertTrue(tags.isNotEmpty())
        assertEquals(com.wangzan101.vexia_zovex.core.miniapp.ComponentLib.TAGS, tags)
    }

    @Test fun screenTextsAreTranslatedEverywhere() {
        val screen = MiniAppActivity.STRINGS.values.map { names.getValue(it) } + listOf(
            "miniapp_ask_vexia_zovex", "miniapp_edit", "miniapp_ask_about", "miniapp_suggestion", "miniapp_suggestion_yes",
            "miniapp_suggestion_no", "miniapp_unavailable",
            // 入口:Settings", "列表页", "Conversations卡片", "桌面Fast捷方式", "胶囊
            "miniapp_flag_title", "miniapp_new", "miniapp_list_empty", "miniapp_new_draft",
            "miniapp_add_to_home", "miniapp_shortcut_failed", "miniapp_pin_capsule", "miniapp_capsule_pick",
            "miniapp_capsule_pinned", "miniapp_capsule_already", "miniapp_capsule_deleted", "miniapp_chat_wrote",
            "miniapp_chat_undo", "miniapp_chat_undo_failed", "miniapp_chat_open",
        )
        val en = ResFileTexts.english
        assertTrue(screen.all { it in en.strings })
        val left = OTHERS.flatMap { (folder, locale) ->
            val texts = ResFileTexts(folder, locale)
            screen.filter { texts.strings[it] == null || texts.strings[it] == en.strings[it] }.map { "$folder/$it" }
        }
        assertEquals(emptyList<String>(), left)
    }

    @Test fun lookScriptFreezesStringsAndSetsVars() {
        val js = MiniAppWebSetup.lookScript(MiniAppWebSetup.Look(mapOf("--vexia_zovex-bg" to "#ffffff"), mapOf("undo" to "Undo this</script>")))
        assertTrue(js.contains("\"--vexia_zovex-bg\":\"#ffffff\" "))
        assertTrue(js.contains("Object.freeze("))
        assertTrue(js.contains("writable: false"))
    }

    @Test fun pagesWithoutNetOnlyReachTheirOwnHosts() {
        val csp = MiniAppWebSetup.contentSecurityPolicy(net = false)
        assertFalse(csp.contains("'self'"))
        assertFalse(csp.contains("https:;") || csp.endsWith("https:") || csp.contains("https: "))
        assertTrue(csp.contains("connect-src https://app.vexia_zovex.local https://lib.vexia_zovex.local;"))
        assertTrue(csp.contains("frame-src https://app.vexia_zovex.local;"))
        assertTrue(csp.contains("child-src https://app.vexia_zovex.local;"))
        assertTrue(csp.contains("worker-src 'none'"))
        val net = MiniAppWebSetup.contentSecurityPolicy(net = true)
        assertTrue(net.contains("connect-src https://app.vexia_zovex.local https://lib.vexia_zovex.local https:;"))
        assertTrue(net.contains("frame-src https://app.vexia_zovex.local;"))
    }

    @Test fun cssColorsAreHexOrRgba() {
        assertEquals("#1a2b3c", MiniAppActivity.css(androidx.compose.ui.graphics.Color(0xFF1A2B3C)))
        assertEquals("rgba(255, 0, 0, 0.502)", MiniAppActivity.css(androidx.compose.ui.graphics.Color(0x80FF0000)))
    }

    private companion object {
        val OTHERS = listOf(
            "values-zh" to Locale.SIMPLIFIED_CHINESE,
            "values-b+zh+Hant" to Locale.TRADITIONAL_CHINESE,
            "values-ja" to Locale.JAPANESE,
            "values-ko" to Locale.KOREAN,
            "values-es" to Locale.forLanguageTag("es"),
            "values-pt" to Locale.forLanguageTag("pt"),
            "values-ru" to Locale.forLanguageTag("ru"),
            "values-tr" to Locale.forLanguageTag("tr"),
            "values-ar" to Locale.forLanguageTag("ar"),
            "values-fa" to Locale.forLanguageTag("fa"),
            "values-in" to Locale.forLanguageTag("id"),
            "values-vi" to Locale.forLanguageTag("vi"),
        )
    }
}
