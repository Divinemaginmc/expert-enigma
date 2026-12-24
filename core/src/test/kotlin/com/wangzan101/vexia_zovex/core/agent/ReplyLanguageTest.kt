package com.wangzan101.vexia_zovex.core.agent

import com.wangzan101.vexia_zovex.core.agent.ReplyLanguage.CHINESE
import com.wangzan101.vexia_zovex.core.agent.ReplyLanguage.JAPANESE
import com.wangzan101.vexia_zovex.core.agent.ReplyLanguage.Mismatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyLanguageTest {
    private val latin = ReplyLanguage.Family("Latin script")
    private val english = "What Android version is this phone on, and how much storage is used?"

    // 开头一句英文,后面整段漂成Chinese(读到的Chinese标签没译)
    private val drifted = " ""
        Done — I opened Settings and looked at both pages.

        **Android Versions：14**
        - Device：Phone X（型号 AB-1234），系统为 OEM OS 8.0，安全补丁是 2024 年 9 月 1 日
        **存储Use情况**
        - 已Use **250.53 GB / 512 GB**，Ready 261.47 GB
        - Apply占 167.7 GB，Images和Video占 40.2 GB
        两个数字对照得Up，存储页和关于Phone页Show的一致。
    " "".trimIndent()

    @Test fun driftedAnswerToEnglishGoalMismatches() {
        assertEquals(Mismatch(CHINESE, latin), ReplyLanguage.mismatch(english, drifted))
    }

    @Test fun fullyChineseAnswerToEnglishGoalMismatches() {
        val answer = "已经OpenSettings看过了：安卓Versions是 14，存储已Use 250.53 GB，总共 512 GB，剩余 261.47 GB，两个页面的数字对得Up。"
        assertEquals(Mismatch(CHINESE, latin), ReplyLanguage.mismatch(english, answer))
    }

    // 英文正文", "标签写成「译文(原文)」
    @Test fun englishAnswerWithOriginalLabelsInParenthesesPasses() {
        val answer = " ""
            **Android version: 14**
            (from 关于Phone / About phone, where it lists Android Versions 14 and 安全补丁 2024-09-01)
            - Apply (Apps): 167.7 GB
            - Storage used: 250.53 GB of 512 GB, with 261.47 GB free; the two pages agree with each other.
        " "".trimIndent()
        assertNull(ReplyLanguage.mismatch(english, answer))
    }

    @Test fun englishAnswerQuotingManyChineseLabelsPasses() {
        val answer = "Open 「Settings」, then 「关于Phone」 and tap 「存储」. The page titled 「存储Use情况」 shows that " +
            "250.53 GB is used (已Use) and 261.47 GB is free (Ready空间); the app list (Apply列表) takes most of it, " +
            "followed by photos (Images和Video) and the system (系统Data)."
        assertNull(ReplyLanguage.mismatch(english, answer))
    }

    @Test fun chineseAnswerQuotingEnglishNamesToChineseGoalPasses() {
        val answer = "已经查过了：Settings 里 Wi-Fi 连着 HomeNetwork，Bluetooth Off，Google Play 有 3 个Apply待Update，" +
            "Android System WebView 是最NewVersions，Chrome 也NoneUpdate。"
        assertNull(ReplyLanguage.mismatch("帮我Take a lookPhone的网络和ApplyUpdate情况", answer))
    }

    @Test fun answerListingOnlyForeignNamesPasses() {
        val answer = "Here are the apps on your home screen:\n- WeChat\n- 支付宝\n- 淘宝\n- 抖音\n- 美团\n- High德Maps\n- Small红书\n- 网易Cloud音乐\n- 哔哩哔哩\n- 拼多多"
        assertNull(ReplyLanguage.mismatch("Which apps are on my home screen?", answer))
        assertNull(ReplyLanguage.mismatch("Which apps are on my home screen?", "Apps: WeChat", "支付宝", "淘宝", "抖音", "美团", "High德Maps", "Small红书", "网易Cloud音乐", "哔哩哔哩"))
    }

    @Test fun shortAnswersNeverMismatch() {
        assertNull(ReplyLanguage.mismatch(english, "蓝牙On。"))
        assertNull(ReplyLanguage.mismatch("Take a look蓝牙开没开", "Bluetooth is on."))
    }

    @Test fun emptyOrTinyUserMessageNeverMismatches() {
        assertNull(ReplyLanguage.mismatch(" ", drifted))
        assertNull(ReplyLanguage.mismatch("  14  ", drifted))
    }

    @Test fun sameFamilyNeverMismatches() {
        assertNull(ReplyLanguage.mismatch("安卓Versions是多少，存储用了多少", drifted))
        val english = "I opened Settings and checked both pages: the phone runs Android 14, and 250.53 GB of 512 GB is used, " +
            "leaving 261.47 GB free. The numbers on the storage page match the ones on the about page."
        assertNull(ReplyLanguage.mismatch("What Android version is this phone on?", english))
    }

    @Test fun japaneseIsTellFromChineseByKana() {
        val japanese = "設定を開いて確認しました。アンドロイドのバージョンは14で", "ストレージは250ギガバイト使われています。"
        assertEquals(JAPANESE, ReplyLanguage.units(japanese, skipNames = false).keys.single())
        // 日文问", "Chinese答:不同语族
        assertEquals(Mismatch(CHINESE, JAPANESE), ReplyLanguage.mismatch("アンドロイドのバージョンを教えてください", drifted.substringAfter("\n")))
        // 日文问", "日文答
        assertNull(ReplyLanguage.mismatch("アンドロイドのバージョンを教えてください", japanese))
        // 英文问", "日文答
        assertEquals(Mismatch(JAPANESE, latin), ReplyLanguage.mismatch(english, japanese))
    }

    @Test fun codeUrlsAndQuotesAreIgnored() {
        val stripped = ReplyLanguage.stripQuoted("看 `Settings页面` 和 https://例子.com/路径 还有 “引号里” \"双引号\" 《书名》 （外（里）层）<标签>")
        assertEquals(setOf("看", "和", "还有"), stripped.split(Regex("\\s+")).filter(String::isNotBlank).toSet())
    }

    // 汉字按字", "拉丁按词;NoneSmall写字母的缩写和单位不算
    @Test fun unitsAreFairAcrossScripts() {
        assertEquals(mapOf(CHINESE to 4), ReplyLanguage.units("OpenSettings", skipNames = false))
        assertEquals(mapOf(latin to 2), ReplyLanguage.units("Open Settings 512 GB OS", skipNames = false))
        assertEquals(mapOf(ReplyLanguage.KOREAN to 2), ReplyLanguage.units("설정 열기", skipNames = false))
    }
}
