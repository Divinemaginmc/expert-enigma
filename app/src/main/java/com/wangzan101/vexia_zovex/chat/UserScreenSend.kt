package com.wangzan101.vexia_zovex.chat

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import android.widget.Toast
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.screen.user.CapturedScreen
import com.wangzan101.vexia_zovex.core.screen.user.UserScreenMessage
import com.wangzan101.vexia_zovex.i18n.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * User截Down的屏幕连同附言Send,Floating capsule和Default数字助理共用:先看this screen的 App 还让不让Share,存进这句话要去的那个Conversations
 * ([conversationId] 这时才取,New chat这时就定Down编号),存完再看一次,写成带屏幕的一句话([UserScreenMessage])交给 [submit]。
 * 不让Share了就Notes", "调 [onExpired];存不Down就不发。在主线程调,[scope] 也在主线程。
 */
object UserScreenSend {
    private const val TAG = "VexiaZovexUserScreenSend"

    fun send(
        context: Context,
        scope: CoroutineScope,
        shot: CapturedScreen,
        words: String,
        conversationId: () -> String,
        onExpired: () -> Unit,
        submit: (text: String, conversationId: String) -> Unit,
    ) {
        val app = context.applicationContext as VexiaZovexApp
        val access = app.appAccess.current()
        if (shot.sourcePackages.any { !access.canShare(it) }) {
            expired(context, onExpired)
            return
        }
        val id = conversationId()
        scope.launch {
            val saved = runCatching { app.userScreens.save(id, shot) }
                .onFailure { VexiaZovexLog.w(TAG, "could not save the screen", it) }.getOrNull() ?: return@launch
            val latest = app.appAccess.current()
            if (shot.sourcePackages.any { !latest.canShare(it) }) {
                expired(context, onExpired)
                return@launch
            }
            submit(UserScreenMessage.compose(saved.id, words), id)
        }
    }

    private fun expired(context: Context, onExpired: () -> Unit) {
        onExpired()
        Toast.makeText(context, tr(R.string.appaccess_share_expired), Toast.LENGTH_SHORT).show()
    }
}
