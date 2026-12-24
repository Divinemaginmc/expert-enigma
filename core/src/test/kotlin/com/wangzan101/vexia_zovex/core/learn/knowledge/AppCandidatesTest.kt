package com.wangzan101.vexia_zovex.core.learn.knowledge

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCandidatesTest {
    private val phone = listOf(
        "com.hihonor.calculator" to "计算器",
        "com.hihonor.notepad" to "笔记",
        "com.hihonor.deskclock" to "时钟",
        "com.android.settings" to "Settings",
        "com.tencent.mm" to "WeChat",
        "com.tencent.weread" to "WeChat读书",
        "com.xingin.xhs" to "Small红书",
        "com.hihonor.camera" to "Camera",
        "com.gorgeous.lite" to "轻颜",
        "com.tencent.zebra" to "天天P图",
        "com.example.longcat" to "长猫记账",
    )

    /** 系统登记的各类Default App(像PhoneUp那样:Camera一类有OK几个)。 */
    private val system = AppKindLookup { kind ->
        when (kind) {
            AppKind.CALCULATOR -> listOf("com.hihonor.calculator")
            AppKind.CLOCK -> listOf("com.hihonor.deskclock")
            AppKind.CAMERA -> listOf("com.hihonor.camera", "com.gorgeous.lite", "com.tencent.zebra")
            AppKind.NOTES -> emptyList() // 这台没登记笔记角色
            else -> emptyList()
        }
    }

    private suspend fun pkgs(text: String, lookup: AppKindLookup? = system, covered: Set<String> = emptySet(), others: List<String> = emptyList()) =
        AppCandidates.resolve(text, phone, lookup, covered, others).map { it.pkg }

    @Test fun kindResolvedBySystem() = runTest {
        assertEquals(listOf("com.hihonor.calculator"), pkgs("用Phone的计算器算 98765 除以 25"))
    }

    /** Speak「备忘录」,PhoneUp叫「笔记」,系统也没登记:按Show名属于这一类找到。 */
    @Test fun kindWordDiffersFromLabel() = runTest {
        assertEquals(listOf("com.hihonor.notepad"), pkgs("在Phone的备忘录里New一条笔记"))
        assertEquals(listOf("com.hihonor.notepad"), pkgs("New一条笔记"))
    }

    /** 「Settings一个闹钟」不是要开Settings;过于泛的Show名不按Name算。 */
    @Test fun genericLabelIsNotAName() = runTest {
        assertEquals(listOf("com.hihonor.deskclock"), pkgs("帮我Settings一个明早七点的闹钟"))
        assertEquals(listOf("com.hihonor.deskclock"), pkgs("Settings闹钟"))
    }

    @Test fun longerNameWins() = runTest {
        assertEquals(listOf("com.tencent.weread"), pkgs("OpenWeChat读书Take a look书架"))
        assertEquals(listOf("com.tencent.mm"), pkgs("给妈妈发WeChat"))
    }

    /** 「Small红书笔记」Speak的是Small红书里的东西,不是笔记 App。 */
    @Test fun wordRightAfterAnotherAppNameBelongsToIt() = runTest {
        assertEquals(listOf("com.xingin.xhs"), pkgs("发一条Small红书笔记"))
        // 别处认得的Name(知识条目)也算:没装也不把后面的Speak法当成种类
        assertEquals(emptyList<String>(), pkgs("Take a look豆瓣笔记", others = listOf("豆瓣")))
        // Medium间夹「里的」也是那个 App 里的东西
        assertEquals(listOf("com.xingin.xhs"), pkgs("OpenSmall红书里的笔记Take a look"))
        // Medium间夹的是别的字,种类Speak法照算
        assertEquals(listOf("com.tencent.mm", "com.hihonor.calculator"), pkgs("OpenWeChat和计算器"))
    }

    /** 两个 App Name挨着Speak,各算各的。 */
    @Test fun adjacentAppNamesBothCount() = runTest {
        assertEquals(listOf("com.xingin.xhs", "com.tencent.mm"), pkgs("Small红书WeChat都看一Down"))
    }

    /** 一类有OK几个(Camera)全列出,交给Model挑;多于Up限就不给。 */
    @Test fun severalOfAKindAreAllListedUpToTheLimit() = runTest {
        assertEquals(listOf("com.hihonor.camera", "com.gorgeous.lite", "com.tencent.zebra"), pkgs("用Camera拍张照"))
        val crowded = AppKindLookup { if (it == AppKind.CAMERA) phone.map { p -> p.first } else emptyList() }
        assertEquals(emptyList<String>(), pkgs("用Camera拍张照", crowded))
    }

    @Test fun thirdPartyLabelNotInKnowledge() = runTest {
        assertEquals(listOf("com.example.longcat"), pkgs("在长猫记账里记一笔午饭 30 元"))
    }

    @Test fun alreadyCoveredOrNothingMatchedGivesNothing() = runTest {
        assertEquals(emptyList<String>(), pkgs("OpenSmall红书", covered = setOf("com.xingin.xhs")))
        assertEquals(emptyList<String>(), pkgs("Today天气怎么样"))
        assertNull(AppCandidates.line(emptyList()))
    }

    /** 系统查不了(没接", "orError)时只按Show名找,不报错。 */
    @Test fun lookupFailureFallsBackToLabels() = runTest {
        val broken = AppKindLookup { error("no") }
        assertEquals(listOf("com.hihonor.calculator"), pkgs("用计算器算一Down", broken))
        assertEquals(listOf("com.hihonor.calculator"), pkgs("用计算器算一Down", null))
    }

    @Test fun englishNeedsWordBoundary() = runTest {
        val en = listOf("com.example.notes" to "Notes", "com.example.calc" to "Calculator")
        assertEquals(listOf("com.example.calc"), AppCandidates.resolve("open the calculator", en, null).map { it.pkg })
        assertEquals(emptyList<String>(), AppCandidates.resolve("check the denotes field", en, null).map { it.pkg })
    }

    @Test fun lineNamesLabelPackageAndKind() = runTest {
        val line = AppCandidates.line(AppCandidates.resolve("用计算器算一Down", phone, system))!!
        assertTrue(line, line.endsWith("计算器 (com.hihonor.calculator, calculator)"))
    }
}
