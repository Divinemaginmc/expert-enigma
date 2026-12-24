package com.wangzan101.vexia_zovex.task

import android.content.Context
import android.os.PowerManager
import com.wangzan101.vexia_zovex.core.agent.TaskState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

interface WakeLockPort {
    fun acquire()
    fun release()
}

/**
 * 任务在跑时屏幕不熄灭:持有屏幕 wake lock,不Change任何系统Settings", "不Change亮度。
 * 熄屏后系统会丢弃注入的触摸并随后Up锁,所以 Agent 干活期间不能让屏幕Automatic熄灭;
 * 但User没在Actions时屏幕不必全亮,到了系统的超时照常变暗(见 [ScreenWakeLock])。
 *
 * 只在 Running(含等另一个任务用完某个 App)和排在别的任务后面等Virtual display时持有。Wait接管/Answer/Resume/解锁时屏幕不需要为 Agent 亮着,
 * 再保持 [GRACE_MS](User多半正要处理,别让屏幕在他眼前熄掉)后释放,任务Resume跑时重New持有。
 * Until", "Error", "Cancel立即释放。锁随进程走:Vexia Zovex 异常退出时系统Automatic收回,不需要持久化Restore。
 * User按电源键照样能熄屏(没带 ACQUIRE_CAUSES_WAKEUP),这时 gate 会让任务Waiting for unlock。
 *
 * 任务的 CPU 锁([CpuWakeLock])用同一套规则,只是 keepThroughEnd:从开跑一直撑到任务收尾(结果送达", "账本记OK),
 * Needs you时同样过了宽限就放开,不让一个等Answer的任务整晚撑着 CPU。
 */
class KeepAwake(
    private val lock: WakeLockPort,
    private val scope: CoroutineScope,
    /** 到了终态(和开跑前的 Idle)也接着持有", "直到 [close]:CPU 锁要撑到结果送达", "Scheduled账本记OK;屏幕锁None。 */
    private val keepThroughEnd: Boolean = false,
) {
    private var held = false
    private var pendingRelease: Job? = null
    private var closed = false

    @Synchronized
    fun onState(state: TaskState) {
        if (closed) return
        when (state) {
            is TaskState.Running -> hold()
            // 排在别的任务后面等Virtual display:还Working", "NoneYou处理,照样持有;
            // 宽限后放开的话,那个任务一Until", "放开它那份,屏幕就可能当场熄掉,接着建屏开干时只能等解锁。
            // 等Phone座位不算:等多久没准(占座的可能正等You回话),不替别的任务撑着屏幕;拿到座位后熄屏走Works的解锁
            is TaskState.Held -> if (state.reason.queued) hold() else releaseLater()
            TaskState.Idle, is TaskState.Succeeded, is TaskState.Failed, TaskState.Cancelled -> if (keepThroughEnd) hold() else release()
            else -> releaseLater()
        }
    }

    private fun hold() {
        pendingRelease?.cancel()
        pendingRelease = null
        if (!held) {
            lock.acquire()
            held = true
        }
    }

    private fun releaseLater() {
        if (held && pendingRelease == null) {
            pendingRelease = scope.launch {
                delay(GRACE_MS)
                synchronized(this@KeepAwake) {
                    // delay 已Back时Cancel协程不能Block它进入同步块，只AllowCurrent计时器放锁。
                    if (pendingRelease !== coroutineContext[Job]) return@synchronized
                    pendingRelease = null
                    release()
                }
            }
        }
    }

    @Synchronized
    fun release() {
        pendingRelease?.cancel()
        pendingRelease = null
        if (held) {
            lock.release()
            held = false
        }
    }

    /** 任务Until:释放并Ignore之后到达的任何Status(旁路协程里迟到的发布不能重New拿锁)。 */
    @Synchronized
    fun close() {
        closed = true
        release()
    }

    companion object {
        const val GRACE_MS = 30_000L
    }
}

/**
 * 几个任务共用一把屏幕锁:每个任务拿一份 [lease],第一份持有时Get", "Last一份放开时释放。
 * 每份自己记着拿没拿,重复Getor释放不会多算。
 */
class SharedWakeLock(private val lock: WakeLockPort) {
    private var count = 0

    fun lease(): WakeLockPort = object : WakeLockPort {
        private var held = false

        override fun acquire() {
            synchronized(this@SharedWakeLock) {
                if (held) return
                // Publish ownership only after acquisition succeeds.
                if (count == 0) lock.acquire()
                count++
                held = true
            }
        }

        override fun release() {
            synchronized(this@SharedWakeLock) {
                if (!held) return
                held = false
                if (--count == 0) lock.release()
            }
        }
    }
}

/**
 * 屏幕锁用 SCREEN_DIM_WAKE_LOCK:屏幕保持开着,User一段Time没碰Phone时由系统照常调暗,
 * User一碰又回到原来的亮度。不Change系统亮度,也不调亮。调暗时屏幕仍是开着", "可交互的Status,
 * 注入的触摸照样送达;Agent Actions的是另一块虚拟Show屏,那边的Input也不受主屏明暗影响。
 * 这类锁已标为弃用(Recommended窗口的 FLAG_KEEP_SCREEN_ON),但 Vexia Zovex 在Background跑任务时None自己的窗口,
 * 而前台Server持有的这类锁仍然有效。
 */
class ScreenWakeLock(context: Context) : WakeLockPort {
    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(LEVEL, "Vexia Zovex:task")
        .apply { setReferenceCounted(false) }

    override fun acquire() = lock.acquire(MAX_HOLD_MS)
    override fun release() { if (lock.isHeld) lock.release() }

    companion object {
        /** 保持亮屏但Allow系统按超时调暗。 */
        @Suppress("DEPRECATION")
        const val LEVEL = PowerManager.SCREEN_DIM_WAKE_LOCK

        /** 兜底Up限,防止哪条路径漏了释放;Works由任务Status释放。 */
        private const val MAX_HOLD_MS = 6 * 60 * 60 * 1000L
    }
}

/**
 * CPU 唤醒锁(PARTIAL_WAKE_LOCK):熄屏", "Doze 里也让任务的网络与Reasoning接着走,不点亮屏幕。
 * 和屏幕锁一样由 [SharedWakeLock] 分成每个任务各持一份", "按任务Status拿放(见 [KeepAwake] 的 keepThroughEnd);
 * [MAX_HOLD_MS] 只是漏了释放时的兜底。
 */
class CpuWakeLock(context: Context, tag: String) : WakeLockPort {
    private val lock = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
        .apply { setReferenceCounted(false) }

    override fun acquire() = lock.acquire(MAX_HOLD_MS)
    override fun release() { if (lock.isHeld) lock.release() }

    companion object {
        private const val MAX_HOLD_MS = 6 * 60 * 60 * 1000L
    }
}

/**
 * Scheduled派发到任务Server接手之间的 CPU 唤醒。闹钟广播Until后系统就不再替 App 撑着 CPU,
 * 而前台Server的 onStartCommand", "任务拿到自己那份 CPU 锁都在这之后:派发方([TaskService.startTrigger])先拿Up,
 * Server处理完这次启动(开跑", "Queueor因退出不开)就放开;Server没起来时到 [HANDOFF_MS] Automatic放开。
 * 只有这一个派发窗口要撑,所以整个进程一把", "不计数:连着来两次就把期限往后推。
 */
internal object TriggerHandoffWake {
    private var lock: PowerManager.WakeLock? = null

    @Synchronized fun hold(context: Context) {
        val l = lock ?: context.applicationContext.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Vexia Zovex:trigger-handoff")
            .apply { setReferenceCounted(false) }.also { lock = it }
        l.acquire(HANDOFF_MS)
    }

    @Synchronized fun release() { lock?.takeIf { it.isHeld }?.release() }

    const val HANDOFF_MS = 60_000L
}
