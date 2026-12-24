package com.wangzan101.vexia_zovex.calls

import android.content.Context
import androidx.annotation.StringRes
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.device.VendorFamily
import com.wangzan101.vexia_zovex.device.DeviceProfiles

/**
 * Phone的通话录音", "AI 通话助手这类功能会先占住通话Audio(安卓同一时刻一般只让一方录通话),
 * Vexia Zovex 就只通一个方向:Listen不到Other party,orOther partyListen不到 Vexia Zovex。Vexia Zovex 读不到别人占着通话Audio,
 * 所以在Settings页", "疑似单向的通话Records和PhoneStatus里NotesUser关掉;认得出品牌时直接点名那几项Settings。
 */
internal object CallAudioConflicts {
    /**
     * 这一族PhoneUp要关掉的那几项Settings(接在通用Notes后面);认不出", "None专门Speak法的为 null,只给通用Notes。
     * 续加品牌:给那一族加一行,文案加到各Language的 strings。
     */
    @StringRes
    fun vendorHint(family: VendorFamily): Int? = when (family) {
        VendorFamily.Xiaomi -> R.string.calls_audio_conflict_hint_xiaomi
        else -> null
    }

    /** 这通Phone像是只通了一个方向:通话AudioMedium途断了", "Vexia Zovex Speak了话却一次没Listen到Other partyTalk,or Vexia Zovex 的Sound没被Phone收Down。 */
    fun oneWay(record: CallRecord): Boolean {
        if (record.audioFailed) return true
        val r = record.audioReport ?: return false
        return (r.receivedAudioBytes > 0L && r.speechStarts == 0L) || (r.pipeWrittenBytes > 0L && r.deviceAcceptedBytes == 0L)
    }

    fun hint(context: Context, family: VendorFamily = DeviceProfiles.family): String {
        val generic = context.getString(R.string.calls_audio_conflict_hint)
        return vendorHint(family)?.let { generic + "\n" + context.getString(it) } ?: generic
    }
}
