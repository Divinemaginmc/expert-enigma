package com.wangzan101.vexia_zovex.core.tool

import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.screen.observation.Observation
import com.wangzan101.vexia_zovex.core.screen.observation.Place
import com.wangzan101.vexia_zovex.core.safety.gate.IrrevAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 终止/Interrupt类Tools给 Agent 循环的信号。Works办完不经Tools:Don’t sendCalls的Reply就是给User的Answer。 */
sealed interface Outcome {
    data class Failure(val message: String, val subtype: String = "interaction_failed", val recoverable: Boolean = false) : Outcome
    /** Pay时 [item]/[amount]/[address] 在接管卡片Up单独列出,卡片就是Pay的确认。 */
    data class Takeover(
        val reason: String, val message: String,
        val item: String? = null, val amount: String? = null, val address: String? = null,
    ) : Outcome
    data class Input(val prompt: String, val options: List<String>? = null) : Outcome
    /**
     * 要UserApprove的一步;[foregroundApp] 是申报时读到的前台Package名,读不到为 null。
     * [taskWide]:卡片多给「这次任务内同类都Allow」(见 [com.wangzan101.vexia_zovex.core.action.Risk.taskWide])。
     * [payment]:Model申报的花钱的一步(只在PhoneUp问);为 false 时是Tools声明要问的一步(拨号", "ResetClear),渠道里也能问。
     */
    data class Confirm(val request: ConfirmationRequest, val foregroundApp: String?, val taskWide: Boolean = false, val payment: Boolean = true) : Outcome
}

/**
 * [changed]:Port核实到的动作前后界面是否变化;没核Realtime为 null。
 * [frame]:只给Run records的Reading the screen画面(不发给Model);[image] 不为空时就用它。
 * [images]:随结果发给Model的图(回看历史Screenshot时可有多张);[image] 是其Medium第一张。
 * [record]:只进Run records", "不发给Model的字段(例如稳定编号对应的Port编号)。
 * [screenElements]:写Operation result带的屏幕(只发了差异)此刻的完整元素列表;防卡住守卫按它比较画面。
 * [imageIds]:与 [images] 一一对应的画面编号(界面画面才有;读到的ImagesFiles为 null,不足的按 null)。
 * [observations]:这次Calls读到的东西(Capabilities给出,见 [Observation]);分发器记进证据账本后Use成账本里那几条(带编号)。
 * [place]:这次Calls之后任务在哪(由Capabilities一侧按结果给出);没Speak为 null(沿用之前的)。
 * [waitMs]:这次Calls里Capabilities为了节奏有意Stop的Time(Web一页没看够就Use页时补的停留);Run records把它算作Wait。
 * [followUpTools]: actions made useful by this result; expose their tools for the next model turn.
 * [committed]:这次Calls本身把Change动落定在User的Data里了(存OKMini apps", "记进orUndo一批", "存orChange了Memory", "建orChange了Scheduled task", "Change了 Vexia Zovex 自己的Settings);由Tools在OK的结果Up自己声明。
 *   跑成了不等于Change成了:命令退出码 0", "点按OK", "派出子任务都不算。Agent 循环据此判断「刚Change成了又SpeakCould not finish it」(见 AgentLoop 里的 end_not_done)。
 */
class ToolExecution(
    val content: JsonObject,
    image: ByteArray? = null,
    val changed: Boolean? = null,
    val outcome: Outcome? = null,
    val frame: ByteArray? = null,
    val images: List<ByteArray> = listOfNotNull(image),
    val record: JsonObject = JsonObject(emptyMap()),
    val screenElements: JsonArray? = null,
    val imageIds: List<Int?> = emptyList(),
    val observations: List<Observation> = emptyList(),
    val place: Place? = null,
    val waitMs: Long = 0,
    val followUpTools: List<Verb> = emptyList(),
    val playback: com.wangzan101.vexia_zovex.core.run.record.PlaybackCapture? = null,
    val committed: Boolean = false,
    /** 动作后Reading the screen已经等稳时的事件计数,只给同一批的Next用,不写进Tools结果。 */
    internal val stableRevision: Long? = null,
) {
    val image: ByteArray? get() = images.firstOrNull()

    /** Use掉其Medium几样,别的(含读到的观察)照旧。 */
    fun with(
        content: JsonObject = this.content, changed: Boolean? = this.changed, frame: ByteArray? = this.frame, images: List<ByteArray> = this.images,
        record: JsonObject = this.record, screenElements: JsonArray? = this.screenElements, imageIds: List<Int?> = this.imageIds,
        observations: List<Observation> = this.observations, place: Place? = this.place, waitMs: Long = this.waitMs,
        followUpTools: List<Verb> = this.followUpTools,
        playback: com.wangzan101.vexia_zovex.core.run.record.PlaybackCapture? = this.playback,
        committed: Boolean = this.committed,
        stableRevision: Long? = this.stableRevision,
    ) = ToolExecution(content, changed = changed, outcome = outcome, frame = frame, images = images, record = record,
        screenElements = screenElements, imageIds = imageIds, observations = observations, place = place, waitMs = waitMs, followUpTools = followUpTools,
        playback = playback, committed = committed, stableRevision = stableRevision)

    /** 这次Calls把Change动落定了(见 [committed])。 */
    fun committing(): ToolExecution = with(committed = true)

    /** 另读到了 [more]。 */
    fun observing(vararg more: Observation?): ToolExecution = more.filterNotNull().let { if (it.isEmpty()) this else with(observations = observations + it) }
}

/** Android Package名:各段以点分隔,首段以字母开头。launch_app", "确认申报", "跳 App 链接共用。 */
val PACKAGE_NAME_RE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

/** 回看保留Recent几次Reading the screen;一次最多回看几张。 */
internal const val RECALL_KEEP = 20
internal const val RECALL_MAX_IDS = 5

val FAILURE_SUBTYPES = listOf("blocked", "login_incomplete", "captcha_incomplete", "route_failed", "device_unavailable", "interaction_failed")
/** request_confirmation 的 target/content 截短到这么长(Model写的,界面要原样Show)。 */
const val CONFIRM_FIELD_MAX = 200
/** request_confirmation 接受的动作;Pay走 hand_to_user。 */
val CONFIRM_ACTIONS = IrrevAction.entries.filter { it != IrrevAction.pay }.map { it.name }
val BARRIER_KINDS = listOf("popup", "login", "captcha", "access_blocked", "payment")
val TAKEOVER_REASONS = listOf("captcha", "login", "access_blocked", "payment", "decision", "other")
/** Skills文档里常见的接管原因Speak法与Rename chat前的原因,照这里Use成Up面的原因,Imported文档", "存Down的SkillsNoneChange。 */
val TAKEOVER_REASON_ALIASES = mapOf("password_required" to "login", "2fa" to "login", "manual_review" to "other", "risk_control" to "access_blocked")

/** 接管的结局。aborted 是UserCancel了整个任务。 */
enum class HandBackOutcome { complete, skipped, timeout, aborted }

/**
 * 接管的结果,作为 hand_to_user 的Tools结果交给Model。
 * [userFinished]:UserSpeak已自己办完;[durationMs] User手Up的时长;[inputCount] User在该 App 里的Actions次数;
 * [stoppedAt] 交回时该 App 的页面。不知道的为 null。
 */
data class HandBack(
    val outcome: HandBackOutcome, val userFinished: Boolean = false,
    val durationMs: Long? = null, val inputCount: Int? = null, val stoppedAt: String? = null,
    /** Web接管交回时,UserLast停在那里的Address;App 接管为 null。 */
    val url: String? = null,
    /** User交回时写的备注(User原话,可作Memory的出处)。 */
    val note: String? = null,
    /** User已交回Actions权,目标 App RestoreError时给Model的原因。 */
    val appReturnFailure: String? = null,
)

/** 交回那一刻User在主屏Up做过的事:Actions次数和停在哪个页面(取不到为 null)。[url] 是Web接管交回时的最终Address,App 接管为 null。 */
data class HandoverActivity(val inputCount: Int, val stoppedAt: String?, val url: String? = null)


