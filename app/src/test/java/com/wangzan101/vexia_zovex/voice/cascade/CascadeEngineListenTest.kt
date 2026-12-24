package com.wangzan101.vexia_zovex.voice.cascade

import android.content.ContextWrapper
import com.wangzan101.vexia_zovex.voice.model.MemoryVoiceCatalogBackend
import com.wangzan101.vexia_zovex.voice.model.SttSelection
import com.wangzan101.vexia_zovex.voice.model.VoiceCatalogStore
import com.wangzan101.vexia_zovex.voice.model.adapters.testPackEntry
import com.wangzan101.vexia_zovex.voice.model.voiceTestEnvironment
import com.wangzan101.vexia_zovex.voice.ondevice.OnDeviceCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Test

class CascadeEngineListenTest {
    private val families = mapOf("sense" to "sense_voice", "whisper" to "whisper")

    init { OnDeviceCatalog.familyOf = { families[it] } }

    @After fun restore() { OnDeviceCatalog.familyOf = { null } }

    @Test fun callsNeverListenWithSlowOnDevicePacks() {
        val catalog = VoiceCatalogStore(MemoryVoiceCatalogBackend(), migrated = true)
        catalog.installVoicePack(testPackEntry("whisper"))
        val pack = OnDeviceCatalog.ref("whisper")
        catalog.setSttSelection(SttSelection.Model(pack))
        catalog.setPhoneVoice(engine = null, stt = pack, tts = null, ttsVoice = " ")
        val engine = CascadeEngine(ContextWrapper(null), voiceTestEnvironment(catalog))

        // 逐字Generate的Voice packs通话None(出字太慢),和只用PhoneSpeech input一样得到「NoneListen写Model」
        assertNull(engine.listenRef(CallUse.InApp))
        assertNull(engine.listenRef(CallUse.Phone))
        assertEquals(StandardBlocker.NoListenModel, engine.blocker(CallUse.InApp))
        assertEquals(StandardBlocker.NoListenModel, engine.blocker(CallUse.Phone))
    }

    @Test fun callsListenWithWholeSentencePacks() {
        // 一次出整句的Voice packs(SenseVoice 一族)通话能用:Voice input选它,or AI calls自己选它都行
        val catalog = VoiceCatalogStore(MemoryVoiceCatalogBackend(), migrated = true)
        catalog.installVoicePack(testPackEntry("sense"))
        val pack = OnDeviceCatalog.ref("sense")
        catalog.setSttSelection(SttSelection.Model(pack))
        val engine = CascadeEngine(ContextWrapper(null), voiceTestEnvironment(catalog))
        assertEquals(pack, engine.listenRef(CallUse.InApp))
        assertEquals(pack, engine.listenRef(CallUse.Phone))
        catalog.setPhoneVoice(engine = null, stt = pack, tts = null, ttsVoice = " ")
        assertEquals(pack, engine.listenRef(CallUse.Phone))
    }
}
