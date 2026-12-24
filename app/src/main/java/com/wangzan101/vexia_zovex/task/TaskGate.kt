package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.R
import com.wangzan101.vexia_zovex.i18n.tr
import com.wangzan101.vexia_zovex.core.agent.GateReason
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.run.Attendance
import com.wangzan101.vexia_zovex.core.safety.gate.TargetAppRestoreFailed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * AgentLoop 在每个会Change动屏幕的Tools之前Calls [pass]。按先后检查:
 * 1. Phone control助手Unavailable → Pause,等它Restore且User点「Resume」;
 * 2. 任务被挪到主屏(User在主屏Open了这个 App)→ Pause,User点「Resume」后才把它挪回Virtual display;
 *    Vexia Zovex 不自己判断User是否用完,避免在User眼前把 App 抽走。Scheduled task这类None人在场的运行None人在等「Resume」:
 *    最多等 [resumeTimeoutMs](见 [resumeTimeoutFor]),到点以 [UnattendedPauseException] 收尾;
 * 3. 屏幕熄灭or锁屏 → Scheduled task及另行Grant的WeChat任务尝试唤醒/解锁，Other任务Waiting for unlock；亮屏并解锁后AutomaticResume。
 * 这三条只在这一步用的是Phone(phone 为 true)时才查:Web", "SandboxUp的步骤不需要助手,不会被挪到主屏,
 * 也不碰主屏(Web在 App 自己的私有Virtual displayUp),熄屏", "锁屏时照常From和Resume。
 * 另外,User在Browser页Up亲手摸了借给任务的页面([onUserOnPage])→ 不论哪种屏都先Stop,User点「Resume」再接着做。
 * 不碰界面的步骤(ModelReasoning", "Reading the screen)不经过这里,照常进行。
 */
class TaskGate(
    private val locked: StateFlow<Boolean>,
    private val shellAvailable: StateFlow<Boolean>,
    /** 写Actions前同步重读系统锁屏Status，避免熄屏广播尚未处理时放行。 */
    private val refreshLocked: (() -> Unit)? = null,
    /** None人Value守任务遇到锁屏时Calls;Back解锁Status,Back前必须按系统StatusRefresh [locked]。 */
    private val unattendedUnlock: (suspend () -> String)? = null,
    /** 解锁Error给User看的一句;参数是解锁流程的Status码(不含Credentials)。 */
    private val unlockFailureMessage: (String) -> String = { tr(R.string.device_local_unlock_failed) },
    /** 本地Grant(本机存着的解锁Grant)的任务:解锁Error后Allow转为等User手动解锁,而不是Error收尾。 */
    private val recoverUnlockFailure: () -> Boolean = { false },
    /** 转为等User手动解锁时告知一句(带不含Credentials的Status码),OK发提醒。 */
    private val onRecoveryFailure: (String) -> Unit = {},
    /** 等「Resume」最多等多久(见 [resumeTimeoutFor]);null 不限。 */
    private val resumeTimeoutMs: Long? = null,
    /**
     * 这一步虽用了Phone", "但Read only写 Vexia Zovex 的HideVirtual display", "不碰主屏时,Allow在Phone锁着时照常进行(不唤醒", "不物理解锁)。
     * 开了「Work on the virtual display while locked」开关(所有Source)才放行;Default false(锁屏仍要等解锁)。
     */
    private val allowVirtualDisplayWhileLocked: () -> Boolean = { false },
    private val moveBack: suspend () -> Boolean,
) {
    private val movedAway = MutableStateFlow(false)
    private val userOnPage = MutableStateFlow(false)
    private val resumes = MutableStateFlow(0)
    /** 任务是否已经至少做过一步(关卡放Pass一次):开局那次解锁不算「Medium途锁屏」。 */
    private var hasPassed = false
    /** 发现被挪走那一刻的Tap计数:之后点的「Resume」都算数,哪怕 Agent 还没走到 gate。 */
    @Volatile private var resumesAtMove = 0

    fun onTaskMovedAway() {
        if (!movedAway.value) resumesAtMove = resumes.value
        movedAway.value = true
    }

    /** 已发现被挪走", "还没挪回:任务Server据此立即ShowPause,不必等到Next matchChange动屏幕的Tools。 */
    val movedAwayPending: Boolean get() = movedAway.value

    /**
     * User在Browser页Up亲手摸了借给任务的页面(他在Actions,Vexia Zovex 不能同时动):Next match会Change动屏幕的Tools之前Stop,
     * 等User点「Resume」;任务Server据此立即ShowPause。
     */
    fun onUserOnPage() { userOnPage.value = true }

    /** User在借出的页面UpActions", "还没点「Resume」。 */
    val userOnPagePending: Boolean get() = userOnPage.value

    /** User点了「Resume」。只对Tap之后才From的", "or正在进行的Pause有效;User在页面UpActions的那种Pause当场解除。 */
    fun resume() {
        resumes.update { it + 1 }
        userOnPage.value = false
    }

    /**
     * Back true 表示这次Wait期间发生过锁屏周期(任务已From之后):Calls方据此作废按旧屏幕准备OK动作,
     * 先重读Now的屏幕。开局的第一次解锁不算。
     */
    suspend fun pass(phone: () -> Boolean = { true }, setWaiting: (TaskState?) -> Unit): Boolean {
        var recoveredMidRun = false
        while (true) {
            refreshLocked?.invoke()
            val onPhone = phone()
            when {
                userOnPage.value -> {
                    setWaiting(TaskState.Held(paused(USER_ON_PAGE)))
                    userOnPage.first { !it }
                }
                onPhone && !shellAvailable.value -> {
                    pauseUntilResume(SHELL_DOWN, setWaiting)
                }
                onPhone && movedAway.value -> {
                    if (!pauseUntilResume(MOVED_AWAY, setWaiting, seen = resumesAtMove)) throw UnattendedPauseException(gaveUp())
                    try {
                        while (shellAvailable.value && !moveBack()) {
                            if (!pauseUntilResume(MOVE_BACK_FAILED, setWaiting)) throw UnattendedPauseException(gaveUp())
                        }
                    } catch (e: TargetAppRestoreFailed) {
                        movedAway.value = false
                        setWaiting(null)
                        throw e
                    }
                    if (shellAvailable.value) movedAway.value = false
                }
                onPhone && locked.value && !allowVirtualDisplayWhileLocked() -> {
                    recoveredMidRun = recoveredMidRun || hasPassed
                    setWaiting(TaskState.Held(LOCKED))
                    if (unattendedUnlock == null) {
                        locked.first { !it }
                    } else {
                        val status = try { unattendedUnlock.invoke() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { refreshLocked?.invoke(); "internal_error" }
                        // None人Value守时不能None限等User来解锁；只认Refresh后的系统Status，不认流程自称OK。
                        if (locked.value) {
                            // 已From的本地Grant任务不杀", "也不重复注入Credentials:转为等User手动解锁
                            if (!hasPassed || !recoverUnlockFailure()) throw UnattendedLockException(unlockFailureMessage(status), status)
                            onRecoveryFailure(status)
                            locked.first { !it }
                        }
                    }
                }
                else -> {
                    hasPassed = true
                    setWaiting(null)
                    return recoveredMidRun
                }
            }
        }
    }

    /** 要User在PhoneUp亲手处理一步,Done点「Resume」(界面Up算「Needs you」)。 */
    suspend fun pauseForUser(why: String, setWaiting: (TaskState?) -> Unit) {
        val seen = resumes.value
        setWaiting(TaskState.Held(GateReason("paused", why, resumable = true, needsYou = true)))
        resumes.first { it != seen }
    }

    /**
     * [seen]:从这个Tap计数之后的「Resume」才算;Default取CurrentValue(先Remember再ShowPause,Show后立刻点的也算)。
     * Back false 表示等到Up限也没人点「Resume」(只有设了Up限的运行会这样,见 [resumeTimeoutFor])。
     */
    private suspend fun pauseUntilResume(why: String, setWaiting: (TaskState?) -> Unit, seen: Int = resumes.value): Boolean {
        setWaiting(TaskState.Held(paused(why)))
        suspend fun continued() = resumes.first { it != seen }
        val limit = resumeTimeoutMs ?: run { continued(); return true }
        return withTimeoutOrNull(limit) { continued() } != null
    }

    /** 等到Up限的原因,分钟数按这次的Up限算(不足一分钟按一分钟)。 */
    private fun gaveUp() = tr(R.string.gate_moved_away_gave_up, ((resumeTimeoutMs ?: 0L) + 59_999) / 60_000)

    companion object {
        /** 锁屏or熄屏:解锁后AutomaticResume(Run records里记成 waiting_unlock)。 */
        val LOCKED = GateReason("waiting_unlock")

        /** Pause,User点「Resume」后才接着做(Run records里记成 paused,带Up原因)。 */
        fun paused(why: String) = GateReason("paused", why, resumable = true)

        /** 等User在PhoneUp动一Down手(比如在系统的Choose框里Choose),动完AutomaticResume(Run records里记成 waiting_user)。 */
        fun userStep(why: String) = GateReason("waiting_user", why, needsYou = true)

        /** 系统在User屏Up问Open [app] 的哪一个时请User选的那句;Name读不到时不SpeakName。 */
        fun pickCopy(app: String?) = app?.let { tr(R.string.gate_pick_app, it) } ?: tr(R.string.gate_pick_system)

        /** 选出来的 [app] 要User亲手处理时的那句。 */
        fun finishCopy(app: String?) = app?.let { tr(R.string.gate_finish_app, it) } ?: tr(R.string.gate_finish_unknown)

        val MOVED_AWAY: String get() = tr(R.string.gate_moved_away)
        val MOVE_BACK_FAILED: String get() = tr(R.string.gate_move_back_failed)
        val SHELL_DOWN: String get() = tr(R.string.gate_shell_down)
        /** User在Browser页Up亲手Actions借给任务的页面时Pause的原因(界面据此认出这种Pause)。 */
        val USER_ON_PAGE: String get() = tr(R.string.gate_user_on_page)

        /** None人在场的运行等User点「Resume」最多这么久。 */
        const val UNATTENDED_RESUME_TIMEOUT_MS = 10 * 60_000L

        /** 只有None人在场的运行(Scheduled task", "子任务)等「Resume」有Up限;User在场", "只联系得Up的不限。 */
        fun resumeTimeoutFor(attendance: Attendance): Long? =
            if (attendance == Attendance.Unattended) UNATTENDED_RESUME_TIMEOUT_MS else null
    }
}

/** None人在场的运行Stop来等User,等到Up限也没人来;由任务Server转成有结果的Error终态。 */
internal class UnattendedPauseException(message: String) : Exception(message)

/** None人Value守任务None法Pass系统锁屏；保留不含Credentials的Status码,由任务Server转成有结果Notifications的Error终态。 */
internal class UnattendedLockException(message: String, val status: String) : Exception("$message [$status]")
