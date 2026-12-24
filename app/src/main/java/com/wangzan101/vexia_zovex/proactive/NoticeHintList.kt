package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.diag.VexiaZovexLog
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.wangzan101.vexia_zovex.VexiaZovexApp
import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.core.proactive.NoticeHints
import com.wangzan101.vexia_zovex.settings.FeatureFlags
import com.wangzan101.vexia_zovex.task.TaskService
import com.wangzan101.vexia_zovex.ui.components.GroupCard
import com.wangzan101.vexia_zovex.ui.components.ListRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 「Worth a look」的入口:胶囊Up的条数从这里取;点胶囊Up的数字", "or主动Capabilities页那一行,就把那几条写成Conversations里 Vexia Zovex 的一条Messages([openTalk])。
 * 不调Model", "不触发Notifications自带的TaporReply;写进Conversations之后的事(User回一句", "任务From)和别的Conversations一样。
 */
object NoticeHintList {
    /** 还没看的条数;主动Capabilities开关关着时是 0,也不去建主动Capabilities(见 [FeatureFlags.proactiveChanges])。不计时,只跟着变化。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun unseenCount(context: Context): Flow<Int> = FeatureFlags.get(context).proactiveChanges().flatMapLatest { on ->
        if (on) (context.applicationContext as VexiaZovexApp).proactive.hints.map { it.unseen } else flowOf(0)
    }.distinctUntilChanged()

    /**
     * User点开了提醒:见 [ProactiveRuntime.openHintTalk]。Back提醒Conversations的 id(已设为CurrentConversations);None可开的", "出了错为 null。
     * 只在看得到提醒的地方调(那时主动Capabilities开着)。
     */
    suspend fun openTalk(context: Context): String? = try {
        (context.applicationContext as VexiaZovexApp).proactive.openHintTalk()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        VexiaZovexLog.w(TAG, "could not open the notice talk: ${e.javaClass.simpleName}")
        null
    }

    private const val TAG = "VexiaZovexNoticeHint"
}

/**
 * 主动Capabilities页Up的那一行(胶囊Show不了提醒时的入口:开关不是「Always」", "or人在 Vexia Zovex 里):「Worth a look (N)」,
 * Down面两个数是看过的和没看就处理了的条数;点开是同一个提醒Conversations,在 Vexia Zovex 里Open。
 */
@Composable
internal fun NoticeHintEntry(state: NoticeHints.State) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    GroupCard {
        ListRow(
            null, stringResource(R.string.notice_hint_entry, state.unseen),
            stringResource(R.string.notice_hint_feedback, state.seenTotal, state.dismissedUnseenTotal),
            first = true,
            onClick = {
                scope.launch {
                    val id = NoticeHintList.openTalk(context) ?: return@launch
                    runCatching { context.startActivity(TaskService.openAppIntent(context, id)) }
                }
            },
        )
    }
}
