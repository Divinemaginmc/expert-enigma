package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.cap.phone.OperatingPace
import com.wangzan101.vexia_zovex.core.learn.knowledge.GuideCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按ApplyOperating pace:首次Read把Built in careful App 预置为「Human-like」,之后只看存Down的列表;删光也不再重New预置。 */
class FeatureFlagsAppPaceTest {
    private fun flags() = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs())

    @Test fun seedsBuiltInCarefulAppsOnFirstRead() {
        val f = flags()
        val overrides = f.appPaceOverrides()
        // Built in App 知识标 careful 的AllPackage名,预置为「Human-like」
        val careful = GuideCatalog.loadBundled().carefulApps()
        assertTrue(careful.isNotEmpty())
        assertEquals(careful.associateWith { OperatingPace.HUMAN }, overrides)
        // 已落盘:第二次读同一份,不再重New预置
        assertEquals(overrides, f.appPaceOverrides())
    }

    @Test fun keepsEditsAndEmptyMeansEmpty() {
        val f = flags()
        f.appPaceOverrides()
        f.setAppPaceOverrides(mapOf("com.xing" to OperatingPace.FAST))
        assertEquals(mapOf("com.xing" to OperatingPace.FAST), f.appPaceOverrides())
        // 删光 = 明确不再按Apply区分,不重New预置
        f.setAppPaceOverrides(emptyMap())
        assertEquals(emptyMap<String, OperatingPace>(), f.appPaceOverrides())
    }

    @Test fun survivesOddPackageNamesAndUnknownPaces() {
        val f = flags()
        f.setAppPaceOverrides(mapOf("com.\"we\\ird\" " to OperatingPace.HUMAN))
        assertEquals(mapOf("com.\"we\\ird\" " to OperatingPace.HUMAN), f.appPaceOverrides())
        // 手写进来的坏Value:认不出的档名Skipped(向前兼容,旧版存的档位New版Rename chat不至于整表作废)
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        prefs.edit().putString("app_pace_overrides", " ""{"com.a":"FAST","com.b":"quick"}" "").commit()
        assertEquals(mapOf("com.a" to OperatingPace.FAST), FeatureFlags(prefs).appPaceOverrides())
    }

    /** 存盘Format不变:按Package名排序的紧凑 JSON 对象,和以前手拼的一字不差。 */
    @Test fun storedFormatIsSortedCompactJson() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        FeatureFlags(prefs).setAppPaceOverrides(mapOf("com.b" to OperatingPace.HUMAN, "com.a" to OperatingPace.FAST, "com.\"q\\" to OperatingPace.HUMAN))
        assertEquals(" ""{"com.\"q\\":"HUMAN","com.a":"FAST","com.b":"HUMAN"}" "", prefs.getString("app_pace_overrides", null))
    }

    @Test fun corruptStoredJsonFallsBackToSeeding() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        prefs.edit().putString("app_pace_overrides", "{oops").commit()
        val overrides = FeatureFlags(prefs).appPaceOverrides()
        assertEquals(GuideCatalog.loadBundled().carefulApps().associateWith { OperatingPace.HUMAN }, overrides)
    }
}
