package com.wangzan101.vexia_zovex.proactive

import com.wangzan101.vexia_zovex.chat.ConversationStore
import com.wangzan101.vexia_zovex.chat.CurrentChat
import com.wangzan101.vexia_zovex.core.agent.NoticeTurn
import com.wangzan101.vexia_zovex.core.agent.Turn
import com.wangzan101.vexia_zovex.core.proactive.NoticeHint
import com.wangzan101.vexia_zovex.core.proactive.NoticeHints
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 提醒Conversations:User点开提醒时,Vexia Zovex 把挑出来的几条Notifications写成自己的一条Messages放进去(Messages怎么写见
 * [com.wangzan101.vexia_zovex.core.proactive.NoticeTalk];那一轮怎么认", "怎么对待见 [NoticeTurn])。
 *
 * - 一天一个:当天再点开,接着写在同一个Conversations里;过了一天", "or那个Conversations被User删了,就New开一个。
 *   「Today是哪一个」记在 [ProactivePrefs.hintTalk] 里(只有Conversations id 和日子)。
 * - 写完把它设成「User此刻所在的Conversations」:悬浮窗的卡片接着它,User在卡片里回一句,任务就在这个Conversations里跑;
 *   回到 Vexia Zovex 里看到的也是同一个Conversations,可以接着Speak。
 * - Notifications的Title和正文到这一刻才落盘(ConversationsFiles,和别的Conversations一样不加密):没点开的提醒不写。
 */
class NoticeTalks(
    private val store: ConversationStore,
    private val prefs: ProactivePrefs,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * 要写的那条Messages,和New开Conversations时用的Title。[shown] 是Messages里真列出来的条数(交给它的那几条里的前几条):
     * 只有这几条记为看过。一条Messages列不Down的不能跟着算看过——User没见到它们,提醒的数字却清零了,就再也看不到了。
     */
    class Draft(val message: String, val title: String, val shown: Int)

    private val lock = Mutex()

    /**
     * User点开了提醒:把 [board] 里还没看的几条(New的在前)交给 [draft] 写成一条Messages,放进Today的提醒Conversations,这几条记为看过。
     * Back那个Conversations的 id。[draft] 给 null(None可写的):什么都不写,BackToday已有的提醒Conversations(None为 null)。
     *
     * 一次只做一个:连点两Down", "两个入口同时点,后一个要等前一个写完", "记为看过,所以同样几条不会写两遍。
     * 只把Messages里列出来的那几条记为看过([Draft.shown];写的过程MediumNew来的", "一条Messages列不Down的都不算——再点一次接着列)。
     * 写ConversationsFiles在 [io] Up;写不进去照常抛出,那几条不算看过。
     */
    suspend fun open(board: NoticeHints, nowMs: Long, draft: (List<NoticeHint>) -> Draft?): String? = lock.withLock {
        val fresh = board.state.value.list.filter { !it.seen }
        var shown = 0
        withContext(io) {
            val d = draft(fresh) ?: return@withContext today(nowMs)
            post(d.message, d.title, nowMs).also { shown = d.shown.coerceIn(0, fresh.size) }
        }.also { board.markSeen(fresh.take(shown)) }
    }

    /** Today的提醒Conversations;没开过", "已经是Yesterday的", "被删了的为 null。 */
    @Synchronized fun today(nowMs: Long): String? =
        prefs.hintTalk?.takeIf { (id, day) -> day == dayOf(nowMs) && store.turns(id).isNotEmpty() }?.first

    /**
     * 把 [message] 写成提醒Conversations里 Vexia Zovex 的一轮(NoneUser的话),并把这个Conversations设为CurrentConversations;[title] 只在New开Conversations时用。
     * 返Back to chat id。写不进去照常抛出,由Calls方决定(那几条提醒因此不算看过)。
     */
    @Synchronized fun post(message: String, title: String, nowMs: Long): String {
        val existing = today(nowMs)
        val id = existing ?: store.newConversation()
        store.append(id, Turn(" ", message, "succeeded", runId = NoticeTurn.RUN_PREFIX + newId()))
        if (existing == null) {
            // 第一轮NoneUser的话,起不出Title(Automatic起名也只看None yet轮次的Conversations):自己写一个
            store.setTitle(id, title)
            prefs.hintTalk = id to dayOf(nowMs)
        }
        store.setCurrent(CurrentChat.Open(id))
        return id
    }

    private fun dayOf(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(zone()).toLocalDate().toEpochDay()
}
