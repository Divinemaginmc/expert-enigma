package com.wangzan101.vexia_zovex.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import com.wangzan101.vexia_zovex.i18n.UiText
import com.wangzan101.vexia_zovex.i18n.ResFileTexts
import java.io.File
import com.wangzan101.vexia_zovex.about.ui.Licenses

class LicensesTest {
    @Before fun chinese() { UiText.source = ResFileTexts.english }
    @After fun reset() { UiText.source = null }

    /** 单元Test的工作Directory是 app/;仓库根Directory在Up一级。 */
    private val notices = File("../licenses/THIRD_PARTY_NOTICES.md").takeIf { it.isFile } ?: File("licenses/THIRD_PARTY_NOTICES.md")

    @Test
    fun everyNoticeEntryShown() {
        val headings = notices.readLines().filter { it.startsWith("## ") }.map { it.removePrefix("## ").trim() }
        assertTrue("notices has headings", headings.size >= 16)
        val shown = Licenses.ENTRIES.map { it.name }
        headings.forEach { assertTrue("missing on licenses screen: $it", it in shown) }
        assertEquals("Vexia Zovex", shown.first())
    }

    @Test
    fun gplSourceOfferPresent() {
        val byName = Licenses.ENTRIES.associateBy { it.name }
        assertEquals("Apache-2.0", byName.getValue("Vexia Zovex").license)
        assertEquals("GPL-2.0-or-later", byName.getValue("PRoot").license)
        assertEquals("LGPL-3.0-or-later", byName.getValue("talloc").license)
        assertEquals("Apache-2.0", byName.getValue("Apache Commons Compress").license)
        listOf("OkHttp", "Okio", "kotlinx.coroutines", "kotlinx.serialization", "Kotlin Standard库", "AndroidX(含 Jetpack Compose)")
            .forEach { assertEquals(it, "Apache-2.0", byName.getValue(it).license) }
        assertTrue(Licenses.GPL_SOURCE_OFFER.contains("gpl-sources.tar.gz"))
        assertTrue(Licenses.GPL_SOURCE_OFFER.contains("PRoot") && Licenses.GPL_SOURCE_OFFER.contains("talloc"))
        assertTrue(byName.getValue("Alpine Linux").note.contains("gpl-sources.tar.gz"))
        assertEquals("0BSD", byName.getValue("XZ for Java").license)
    }

    /** Speak明跟界面Language走,Versions号", "URL原样带Up。 */
    @Test
    fun notesFollowUiLanguage() {
        UiText.source = ResFileTexts.english
        val byName = Licenses.ENTRIES.associateBy { it.name }
        assertEquals("Version 1.9.0. https://github.com/Kotlin/kotlinx.coroutines", byName.getValue("kotlinx.coroutines").note)
        assertTrue(byName.getValue("PRoot").note.contains("5.4.0") && byName.getValue("PRoot").note.contains("gpl-sources.tar.gz"))
        assertTrue(Licenses.ENTRIES.none { e -> e.note.any { it in '\u4e00'..'\u9fff' } })
    }

    /** 「开源License」页逐个列出自带Runtime里的软件Package,每个都有License证。 */
    @Test
    fun runtimePackagesListed() {
        val manifest = File("src/main/assets/runtime/packages.json")
        val entries = Licenses.runtimePackages(manifest.readText())
        assertTrue(entries.size > 40)
        listOf("busybox", "musl", "python3", "nodejs", "py3-pillow", "py3-pypdf").forEach { n -> assertTrue(n, entries.any { it.name == n }) }
        entries.forEach { assertTrue(it.name, it.license.isNotBlank() && it.note.startsWith("Versions ")) }
    }
}
