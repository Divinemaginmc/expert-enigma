package com.wangzan101.vexia_zovex.voicecall

import com.wangzan101.vexia_zovex.calls.CallRealtimeSession
import com.wangzan101.vexia_zovex.calls.VolcRealtimeProtocol
import com.wangzan101.vexia_zovex.core.frontdesk.DeskReport
import com.wangzan101.vexia_zovex.core.frontdesk.DeskSurface
import com.wangzan101.vexia_zovex.core.frontdesk.DeskToolExecutor
import com.wangzan101.vexia_zovex.core.frontdesk.DeskTools
import com.wangzan101.vexia_zovex.core.frontdesk.FrontDesk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Apply内Voice call和前台之间的一层:
 * - 通话里Model调的前台Tools交给 [executor],派单马Up回结果,任务在Background跑,通话不等;
 * - 前台的汇报按 [copy] 变成一句话,交给此刻的通话会话 [session] 排在Current这句后面Speak;会话已经不在时Back false,
 *   被插话打断时抛Cancel,两种都由前台Change交给 sink(写回会话", "发Notifications)。Speak出去的话交给 [onSpoken](回声窗口用)。
 *
 * User插话只打断通话里正在Speak的话,不碰Background任务。
 */
class VoiceDeskBridge(
    private val desk: FrontDesk,
    private val executor: DeskToolExecutor,
    private val session: () -> CallRealtimeSession?,
    private val copy: (DeskReport) -> String,
    private val onSpoken: (String) -> Unit = {},
) : DeskSurface {
    /** 接到前台Up;关掉Back的句柄后汇报都交给 sink。 */
    fun attach(): AutoCloseable = desk.attach(this)

    /**
     * 跟着Call status接前台,不看通话页藏没藏:没Until就接着;Error时松开(汇报交给Chat页or兜底),UserRetry连Up了再接;
     * 落到 Ended 就松开并Back,Chat页据此把前台接回去。被Cancel时也松开。
     */
    suspend fun attachWhileLive(state: StateFlow<VoiceCallState>) {
        var handle: AutoCloseable? = null
        try {
            state.takeWhile { it !is VoiceCallState.Ended }.collect {
                if (it is VoiceCallState.Failed) {
                    handle?.close()
                    handle = null
                } else if (handle == null) {
                    handle = attach()
                }
            }
        } finally {
            handle?.close()
        }
    }

    /** 执行一次Tool calling并把结果回给通话会话;Back结果本身。 */
    suspend fun onFunctionCall(callId: String, name: String, args: JsonObject): JsonObject {
        val result = execute(name, args)
        session()?.sendToolResult(callId, result)
        return result
    }

    /**
     * 执行一次前台Tool calling。User原话 words 超过一句话的Up限直接Refuse,绝不截断(截了就不是原话了);
     * 其余字段(note", "title", "task_id)按Tools参数Up限截断。
     */
    suspend fun execute(name: String, args: JsonObject): JsonObject {
        val words = (args["words"] as? JsonPrimitive)?.content
        if (words != null && words.length > VolcRealtimeProtocol.MAX_UTTERANCE_CHARS) return WORDS_TOO_LONG
        val bounded = JsonObject(
            args.mapValues { (key, value) ->
                if (key == "words" || value !is JsonPrimitive || !value.isString) value
                else JsonPrimitive(value.content.take(VolcRealtimeProtocol.MAX_FUNCTION_ARGUMENT_CHARS))
            },
        )
        return executor.execute(name, bounded)
    }

    /** 会话不能直接接Type时,把打的字原样派成一件任务(Title取前几个字)。 */
    suspend fun dispatchTyped(text: String): JsonObject = execute(
        DeskTools.DISPATCH,
        buildJsonObject { put("words", text) },
    )

    /**
     * 交给通话Speak,等这句Speak完才Back(前台据此一条一条送)。Speak到一半被插话打断", "or没轮到Speak通话就断了,
     * 按前台的约定抛 [CancellationException]:这条Change由前台交给 sink 写回会话,不再念第二遍。
     */
    override suspend fun deliver(report: DeskReport): Boolean {
        val live = session() ?: return false
        val text = copy(report).ifBlank { return true }
        val end = CompletableDeferred<Boolean>()
        if (!live.sendNotice(text) { end.complete(it) }) return false
        onSpoken(text)
        if (!end.await()) throw CancellationException("notice cut off")
        return true
    }

    private companion object {
        val WORDS_TOO_LONG = buildJsonObject { put("status", "rejected"); put("reason", "words_too_long") }
    }
}
