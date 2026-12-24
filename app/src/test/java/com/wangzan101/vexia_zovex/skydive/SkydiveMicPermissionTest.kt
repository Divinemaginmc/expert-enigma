package com.wangzan101.vexia_zovex.skydive

import com.wangzan101.vexia_zovex.cap.phone.skydive.applySkydiveMicState
import com.wangzan101.vexia_zovex.cap.phone.skydive.prepareSkydiveMicForOpen
import com.wangzan101.vexia_zovex.skydive.SkydiveController.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Skydive live controlMicrophonePermissions与底层采集Status切Use:
 * NonePermissions建连绝不提前启 AudioRecord;连Up后Grant开麦同时拉起采集并解Mute;已有Permissions照旧进页即Listen;任务侧None麦保持Turn off。
 */
class SkydiveMicPermissionTest {
    private class FakeAdm {
        val calls = mutableListOf<String>()
        var recordEnabled = false
        var muted = true

        fun setRecord(on: Boolean) {
            recordEnabled = on
            calls += "record=$on"
        }

        fun setMute(mute: Boolean) {
            muted = mute
            calls += "mute=$mute"
        }
    }

    @Test fun connectWithoutPermissionNeverEnablesAudioRecordUntilGranted() {
        val adm = FakeAdm()
        val connectMic = skydiveMicForConnect(recordAudioGranted = false)
        assertFalse(connectMic)

        // 建连前与连Up后都保持Mute且不启底层采集
        prepareSkydiveMicForOpen(connectMic, adm::setRecord, adm::setMute)
        assertEquals(listOf("mute=true", "record=false"), adm.calls)
        assertFalse(adm.recordEnabled)
        assertTrue(adm.muted)

        adm.calls.clear()
        applySkydiveMicState(connectMic, adm::setRecord, adm::setMute)
        assertEquals(listOf("mute=true", "record=false"), adm.calls)

        // User在 Live 态Grant并开麦:先启底层 AudioRecord 再解除Mute
        adm.calls.clear()
        val afterGrant = skydiveMicAfterToggle(requested = true, phase = Phase.Live, recordAudioGranted = true)
        assertEquals(true, afterGrant)
        applySkydiveMicState(afterGrant!!, adm::setRecord, adm::setMute)
        assertEquals(listOf("record=true", "mute=false"), adm.calls)
        assertTrue(adm.recordEnabled)
        assertFalse(adm.muted)

        // 关麦:先Mute再停底层采集
        adm.calls.clear()
        val afterOff = skydiveMicAfterToggle(requested = false, phase = Phase.Live, recordAudioGranted = true)
        assertEquals(false, afterOff)
        applySkydiveMicState(afterOff!!, adm::setRecord, adm::setMute)
        assertEquals(listOf("mute=true", "record=false"), adm.calls)
        assertFalse(adm.recordEnabled)
        assertTrue(adm.muted)
    }

    @Test fun connectWithPermissionEnablesCaptureAtOpenAndUnmutesWhenLive() {
        val adm = FakeAdm()
        val connectMic = skydiveMicForConnect(recordAudioGranted = true)
        assertTrue(connectMic)

        // 建连时先保持Mute,Allow初始化 AudioRecord
        prepareSkydiveMicForOpen(connectMic, adm::setRecord, adm::setMute)
        assertEquals(listOf("mute=true", "record=true"), adm.calls)
        assertTrue(adm.recordEnabled)
        assertTrue(adm.muted)

        // 连Up后立即开麦ListenTalk
        adm.calls.clear()
        applySkydiveMicState(connectMic, adm::setRecord, adm::setMute)
        assertEquals(listOf("record=true", "mute=false"), adm.calls)
        assertTrue(adm.recordEnabled)
        assertFalse(adm.muted)
    }

    @Test fun toggleOnRequiresLivePhaseAndGrantedPermissionWhileOffAlwaysApplies() {
        assertNull(skydiveMicAfterToggle(requested = true, phase = Phase.Live, recordAudioGranted = false))
        for (phase in Phase.entries.filter { it != Phase.Live }) {
            assertNull("phase=$phase", skydiveMicAfterToggle(requested = true, phase = phase, recordAudioGranted = true))
            assertEquals("phase=$phase", false, skydiveMicAfterToggle(requested = false, phase = phase, recordAudioGranted = false))
        }
    }

    @Test fun taskModeOpenKeepsAudioRecordDisabledAndMuted() {
        val adm = FakeAdm()
        adm.recordEnabled = true
        adm.muted = false
        prepareSkydiveMicForOpen(recordEnabled = false, adm::setRecord, adm::setMute)
        assertEquals(listOf("mute=true", "record=false"), adm.calls)
        assertFalse(adm.recordEnabled)
        assertTrue(adm.muted)
    }
}
