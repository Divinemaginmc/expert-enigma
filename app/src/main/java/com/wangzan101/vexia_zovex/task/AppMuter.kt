package com.wangzan101.vexia_zovex.task

import com.wangzan101.vexia_zovex.cap.phone.shell.AppAudioKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 任务期间让 Vexia Zovex 屏Up的 App 不出声。PLAY_AUDIO 按「Package + User」设([AppAudioKey]),本来那份和另一份(分身", "工作资料)分开静。
 *
 * - [beforeOpen]:Vexia Zovex 要启动某个 App 时,Send启动之前先静Up,开头几秒就没声;这一步Error先不报,等它真开出来再试。
 * - [opened]:Vexia Zovex 屏Up冒出一个 App(启动的目标,or从别的 App 里点开", "另一份顶Up来的):没静过就静,静不了记成「可能出声」。
 * - [notOpened]:启动被拒(没装", "User正用着…),提前静Up又没开出来的那个马Up还原,不让它在任务期间白白没声。
 * - [release]:User接管时把这个 App 的Sound还回去;之后再 [opened] 又会静Up。
 * - [unmute]:User明确Turn sound back on;这次任务里之后不再Automatic静它,即使接管交回也保持有声。
 * - [muteAgain]:User明确再静Up([unmute] 的反向);不走AutomaticMute的判定,主屏Up看得见也静着。
 * - [releaseShownOnMain]:已静的 App 跑到了User主屏Up看得见(User自己Open", "挪过去", "Notifications点开):把Sound还回去,
 *   不管任务此刻Working", "Pause还是等User;它再回到 Vexia Zovex 屏Up时 [opened] 照常静Up。
 * - [check]:每隔几秒核对一次系统Report的「此刻真在出声」。静Up了却连着两次都在出声的,是This phone的 PLAY_AUDIO 没拦住它:
 *   先走第二条路(给它的Play器套Mute曲线),还在出声就记成「可能出声」;Vexia Zovex 屏Up在出声", "还没静过的别的 App 照常静。
 *   Small窗的Sound按钮看 [silenced](真静着的),不只看Mute命令成没成。系统不报Mute原因(安卓 14 以前)时不核对,照命令结果算。
 *
 * 不碰的:Vexia Zovex 自己;None桌面入口的系统Package(系统界面", "Choose框", "Permissions框这一类,静了会连带系统的Sound);
 * User此刻在主屏Up看得见的(Mute按Package作用,静了User手Up的也没声)。
 * 收尾时由 [AudioMute.restoreAll] 一起还原,Package括任务Medium途静Up的。
 */
class AppMuter(
    private val audio: AudioMute,
    /** 这个Package能不能静(见类Speak明的「不碰的」前两条)。 */
    private val mutable: (packageName: String) -> Boolean,
    /** 这个Package([user] 那份,null 为本来那份)此刻在主屏Up看得见。 */
    private val onMainScreen: (packageName: String, user: Int?) -> Boolean,
    /** 应该静却没静成:Task progressUpNotes「This app may make sound」。 */
    private val failed: (packageName: String) -> Unit,
    /** [keys] 和屏 [displayId] Up的 App 里此刻真在出声的键;分不清(系统不报Mute原因", "读不到)时为 null。 */
    private val audible: (displayId: Int, keys: Set<String>) -> Set<String>? = { _, _ -> null },
) {
    /** 这次任务里已静Up(还没还原)的键。 */
    private val muted = HashSet<String>()

    /** 启动前静Up", "还没见它开出来的键:启动被拒时据此还原。 */
    private val early = HashSet<String>()

    /** User明确Restore过Sound的键;这次任务里不再Automatic静它。 */
    private val unmuted = HashSet<String>()

    /** User明确再静Up的键([muteAgain]):主屏Up看得见也不还原。 */
    private val forced = HashSet<String>()

    /** Up一次 [check] 时在出声的键。 */
    private var heardBefore: Set<String> = emptySet()

    /** 静Up了", "却连着两次 [check] 都在出声的键:PLAY_AUDIO 没拦住它。 */
    private val loud = HashSet<String>()

    /** 已走过第二条路(给Play器套Mute曲线)的键;Sound还回去时外壳一并撤掉,这里也忘掉。 */
    private val shaped = HashSet<String>()

    /** 核对后Notes过「可能出声」的键,不每次核对都Notes。 */
    private val warned = HashSet<String>()

    private val _silenced = MutableStateFlow<Set<String>>(emptySet())

    /** 此刻真静着的键:静Up了,且核对Down来没在出声。Small窗的Sound按钮按它Show。 */
    val silenced: StateFlow<Set<String>> = _silenced.asStateFlow()

    /** User明确Restore过Sound", "还没再静Up的键(这次任务里不再Automatic静它)。 */
    private val _userUnmuted = MutableStateFlow<Set<String>>(emptySet())
    val userUnmuted: StateFlow<Set<String>> = _userUnmuted.asStateFlow()

    @Synchronized
    fun beforeOpen(packageName: String, user: Int?) {
        val key = AppAudioKey.of(packageName, user)
        if (key in muted || key in unmuted || !wanted(packageName) || onMainScreen(packageName, user)) return
        if (audio.mute(key)) {
            muted += key
            early += key
            publish()
        }
    }

    @Synchronized
    fun opened(packageName: String, user: Int?) {
        val key = AppAudioKey.of(packageName, user)
        early -= key
        if (key in muted || key in unmuted || !wanted(packageName)) return
        // User在主屏Up正用着它:不静,照实Speak它可能出声
        if (onMainScreen(packageName, user) || !audio.mute(key)) {
            failed(packageName)
            return
        }
        muted += key
        publish()
    }

    @Synchronized
    fun notOpened(packageName: String, user: Int?) {
        val key = AppAudioKey.of(packageName, user)
        if (!early.remove(key)) return
        if (audio.restore(key)) forget(key)
    }

    /** 还原一个 App 的Sound(User接管);还原不了Back false,留在Records里收尾时再试。 */
    @Synchronized
    fun release(packageName: String, user: Int?): Boolean {
        val key = AppAudioKey.of(packageName, user)
        early -= key
        if (!audio.restore(key, force = true)) return false
        forget(key)
        forced -= key
        return true
    }

    /** 已静的 App 里此刻在主屏Up看得见的(User明确再静Up的除外),把Sound还回去;还原不了的留着Down次再试。 */
    @Synchronized
    fun releaseShownOnMain() {
        (muted - forced).forEach { key ->
            val (pkg, user) = AppAudioKey.parse(key) ?: return@forEach
            if (onMainScreen(pkg, user) && audio.restore(key, force = true)) {
                forget(key)
                early -= key
            }
        }
    }

    /**
     * User明确Turn sound back on。OK后本次任务不再Automatic静它;Error时保留Mute与持久化Records,
     * 重复Tap可以Retry,任务收尾的 restoreAll 也仍能Restore。
     */
    @Synchronized
    fun unmute(packageName: String, user: Int?): Boolean {
        val key = AppAudioKey.of(packageName, user)
        if (!audio.restore(key, force = true)) return false
        early -= key
        forget(key)
        forced -= key
        unmuted += key
        _userUnmuted.value = unmuted.toSet()
        return true
    }

    /**
     * User明确再静Up(Small窗的反向Actions)。不走AutomaticMute的判定:显式意图优先,主屏Up看得见的也静。
     * OK后回到Automatic管理,与Mute台账一致", "收尾照常还原;Error保留RestoreStatus可Retry。
     */
    @Synchronized
    fun muteAgain(packageName: String, user: Int?): Boolean {
        val key = AppAudioKey.of(packageName, user)
        if (!audio.mute(key)) return false
        early -= key
        unmuted -= key
        muted += key
        forced += key
        // User要它静:先按静UpShow,之后的核对还Listen得到再照实Change回来
        loud -= key
        _userUnmuted.value = unmuted.toSet()
        publish()
        return true
    }

    /**
     * 核对一次(任务Running每隔几秒;规则见类Speak明)。系统读数在锁外取,免得等外壳时挡住别的MuteActions。
     * 连着两次在出声才算数:刚静Up", "刚From播的那一Down,系统可能还没来得及记UpMute原因。
     */
    fun check(displayId: Int) {
        val keys = synchronized(this) { muted.toSet() }
        val heard = audible(displayId, keys) ?: return
        // Vexia Zovex 屏Up在出声", "还没静过的别的 App(同一屏Up不在最前面的那个):第一次Listen到时照常静
        val newcomers = synchronized(this) { heard - muted - heardBefore }
        newcomers.forEach { key -> AppAudioKey.parse(key)?.let { (pkg, user) -> opened(pkg, user) } }
        synchronized(this) {
            val confirmed = HashSet<String>()
            for (key in heard) {
                if (key !in muted) continue
                val pkg = AppAudioKey.parse(key)?.first ?: continue
                val twice = key in heardBefore
                if (twice) confirmed += key
                when {
                    // 已套过Mute曲线:New冒出来的Play器也套Up;套过了还连着在出声,就是两条路都没拦住
                    key in shaped -> {
                        audio.silence(key)
                        if (twice) warn(key, pkg)
                    }
                    // PLAY_AUDIO 没拦住:走第二条路,Down次核对再看;套不Up就照实Notes
                    twice -> {
                        shaped += key
                        if (!audio.silence(key)) warn(key, pkg)
                    }
                }
            }
            loud.clear()
            loud += confirmed
            heardBefore = heard
            publish()
        }
    }

    private fun warn(key: String, packageName: String) {
        if (warned.add(key)) failed(packageName)
    }

    /** Sound还回去了:不再算静着,也忘掉核对的结果(外壳Restore时已撤掉Mute曲线)。 */
    private fun forget(key: String) {
        muted -= key
        loud -= key
        shaped -= key
        publish()
    }

    private fun publish() {
        _silenced.value = muted - loud
    }

    private fun wanted(packageName: String) = mutable(packageName)
}
