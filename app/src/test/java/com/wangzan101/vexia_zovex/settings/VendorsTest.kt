package com.wangzan101.vexia_zovex.settings

import com.wangzan101.vexia_zovex.core.model.VideoBackends
import com.wangzan101.vexia_zovex.voice.model.VoiceVendors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VendorsTest {
    @Test fun tablePointsAtRealPresetsVoiceAndVideo() {
        val labels = ProviderPresets.all.map { it.label }.toSet()
        for (v in Vendors.all) {
            v.presets.forEach { assertTrue("${v.id}: None预设 $it", it in labels) }
            v.voice?.let { assertNotNull("${v.id}: NoneVoice services商 $it", VoiceVendors.byId(it)) }
            v.video.forEach { assertNotNull("${v.id}: NoneVideoAPI type $it", VideoBackends.of(it)) }
            assertTrue("${v.id}: 一样都做不了", v.abilities.isNotEmpty())
        }
        assertEquals("id 不能重复", Vendors.all.size, Vendors.all.map { it.id }.toSet().size)
    }

    @Test fun everyNonCustomPresetBelongsToOneVendor() {
        val local = setOf("Ollama", "LM Studio", ProviderPresets.custom.label)
        ProviderPresets.all.filter { it.label !in local }.forEach { p ->
            assertEquals("预设 ${p.label} 应恰OK属于一家", 1, Vendors.all.count { p.label in it.presets })
        }
    }

    @Test fun eachVoiceVendorBelongsToOneVendor() {
        VoiceVendors.all.forEach { vv -> assertEquals(vv.id, 1, Vendors.all.count { it.voice == vv.id }) }
    }

    @Test fun abilitiesComeFromTheTableNotTheProtocol() {
        val deepSeek = Vendors.byPreset("DeepSeek")!!
        assertFalse(deepSeek.can(Ability.Image))
        assertTrue(deepSeek.can(Ability.Search))
        val ark = Vendors.byPreset("火山方舟")!!
        assertTrue(ark.can(Ability.Video))
        // 火山的Voice要另开Account:加了ChatProviders也不算能用
        assertFalse(ark.sharesKey(Ability.Speak))
        assertTrue(ark.sharesKey(Ability.Video))
    }
}
