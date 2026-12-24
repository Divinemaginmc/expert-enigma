package com.wangzan101.vexia_zovex.cap.phone

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import com.wangzan101.vexia_zovex.core.screen.uistate.ActionResult

/**
 * 音量", "媒体键(见 [com.wangzan101.vexia_zovex.core.screen.uistate.PressKeys.DEVICE]):交给系统AudioServer处理,整机Worked,
 * 不需要Open哪个 App,也不需要Built-in helper的注入Permissions。安卓通用API type:音量按系统Current该调的Sound(正在放的", "Incoming铃声……)调,
 * 并Show系统的音量条;媒体键发给正在放的那个Play器。
 */
class DeviceKeys(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    fun press(keyCode: Int): ActionResult {
        val am = audio ?: return ActionResult.Failed("unsupported")
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> volume(am, AudioManager.ADJUST_RAISE)
            KeyEvent.KEYCODE_VOLUME_DOWN -> volume(am, AudioManager.ADJUST_LOWER)
            KeyEvent.KEYCODE_VOLUME_MUTE -> volume(am, AudioManager.ADJUST_TOGGLE_MUTE)
            else -> {
                val now = SystemClock.uptimeMillis()
                val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
                am.dispatchMediaKeyEvent(down)
                am.dispatchMediaKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
            }
        }
        return ActionResult.Ok(changed = true)
    }

    private fun volume(am: AudioManager, direction: Int) =
        am.adjustSuggestedStreamVolume(direction, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
}
