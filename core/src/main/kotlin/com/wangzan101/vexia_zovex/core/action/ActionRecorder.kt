package com.wangzan101.vexia_zovex.core.action

import com.wangzan101.vexia_zovex.core.run.record.StepTiming
import com.wangzan101.vexia_zovex.core.safety.gate.Irreversible
import com.wangzan101.vexia_zovex.core.run.record.Redactor
import com.wangzan101.vexia_zovex.core.run.record.RunEvent
import com.wangzan101.vexia_zovex.core.run.record.RunSink
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.wangzan101.vexia_zovex.core.tool.Verb

/**
 * 动作的Run records:Tools结果", "确认关卡", "画面。Screenshot编号在这里统一发(循环自己存的画面也从这里取号)。
 * RecordsError不影响任务。[saveScreen] 为 null 时子步画面不存(编号也不发)。
 */
class ActionRecorder(
    private val sink: RunSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val saveScreen: ((Int, ByteArray) -> Unit)? = null,
) {
    private var shots = 0

    val savesScreens: Boolean get() = saveScreen != null

    fun now(): Long = clock()

    fun nextShot(): Int = ++shots

    fun event(e: RunEvent) {
        try {
            sink.event(e)
        } catch (x: CancellationException) {
            throw x
        } catch (x: Throwable) {
            // RecordsError不影响任务
        }
    }

    fun confirmation(hit: Irreversible, decision: String) =
        event(RunEvent.Confirmation(clock(), hit.action.name, RunEvent.clip(Redactor.text(hit.matched)), null, null, decision))

    /**
     * Recent一次Change了Status的动作(界面UpChange东西", "对外", "不可逆,orSandbox里的写Actions;报了Error", "也没Speak界面变了的不算)执行之前证据账本的Location;
     * 之后None重New读过,Answer交出前要另请Check(见 AnswerReview)。None yet这样的动作为 null。
     */
    var lastChangeMark: Int? = null
        private set

    fun noteChange(ledgerMark: Int) { lastChangeMark = ledgerMark }

    /** 本任务里放行了几个对外or不可逆的动作(Send", "Submit", "Place order", "Delete……);Answer交出前据此决定要不要请CheckModel。 */
    var outwardActs = 0
        private set

    fun approval(origin: Origin, tool: String, hit: Irreversible, risk: Risk, decision: String) {
        if (decision == "allowed" && risk.level.outward) outwardActs++
        event(RunEvent.Approval(clock(), origin.step, origin.policy.source, tool, hit.action.name, RunEvent.clip(Redactor.text(hit.matched)),
            risk.level.name, risk.payment, decision))
    }

    /** 一次Calls的结果;[content] 是交给Model(orCalls方)的那份,[extra] 是只进Run records的字段。 */
    fun result(
        step: Int, tool: String, verb: Verb?, content: JsonObject, extra: JsonObject, changed: Boolean?, shotId: Int?, durationMs: Long,
        source: String, callId: String, waitMs: Long = 0, timing: StepTiming? = null,
    ) {
        // User的Answer可能是CAPTCHA一类,不进Run records
        val shown = if (verb == Verb.AskUser && content.containsKey("answer")) JsonObject(content + ("answer" to JsonPrimitive(HIDDEN_ANSWER))) else content
        val recorded = Redactor.result(verb, shown).let { if (extra.isEmpty()) it else JsonObject(it + extra) }
        event(RunEvent.ToolResult(clock(), step, tool, RunEvent.clipResult(Redactor.text(recorded.toString())), changed, shotId, durationMs,
            waitMs = waitMs, source = source, callId = callId, timing = timing?.takeIf { it.any }))
    }

    /** 当场存一张子步画面,BackScreenshot编号;不存画面时为 null。 */
    fun saveFrame(png: ByteArray): Int? {
        val save = saveScreen ?: return null
        val id = nextShot()
        try {
            save(id, png)
        } catch (x: CancellationException) {
            throw x
        } catch (x: Throwable) {
            // 同Up
        }
        return id
    }

    private companion object {
        const val HIDDEN_ANSWER = "(User的Answer,不Records)"
    }
}
