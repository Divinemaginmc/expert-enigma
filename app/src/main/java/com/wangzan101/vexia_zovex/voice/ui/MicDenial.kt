package com.wangzan101.vexia_zovex.voice.ui

import android.Manifest
import com.wangzan101.vexia_zovex.ui.components.PermissionDenial

/**
 * 录音Permissions被拒过的记号（通用How-tos见 [PermissionDenial]）。各入口记在自己的 prefs Files里([InputBar] Hold to talk", "[Call] 通话),
 * 键都是 `mic_denied`;Files名和键已经存在UserPhoneUp,不能Change。
 */
internal object MicDenial {
    val InputBar = PermissionDenial("voice_input", "mic_denied", Manifest.permission.RECORD_AUDIO)
    val Call = PermissionDenial("voice_call", "mic_denied", Manifest.permission.RECORD_AUDIO)
}
