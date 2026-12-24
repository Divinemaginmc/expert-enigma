package com.wangzan101.vexia_zovex.proactive

/**
 * 锁屏 / 解锁时监Listen该做什么:纯逻辑,[ProactiveRuntime] 只照着Back的动作做。
 *
 * 一次「锁着」从第一次看到锁着From,到看到解锁为止;锁屏Time只在这一段的开头记一次。
 * Server因为锁着而略过一条Notifications时也算看到了锁着,并且把锁屏Time往前挪到这条Notifications之前:
 * 广播晚到时,锁屏后", "Remember锁屏Time前Send的Notifications也能在解锁后补Up。
 * 进程是在锁着时起来的:沿用存着的锁屏Time(Earlier,只会多补,重复的由去重挡掉)。
 *
 * 补收是「欠着」的:一段锁着From时", "和 [start] 时就欠Down。给出 [Action.CatchUp] 只是让Calls方去Read notifications栏,
 * 读成了", "由Calls方Speak一声([caughtUp])才算还Up——Read notifications栏可能Error(监Listen刚断开", "系统抛异常),那一次等于没补:
 * 给出动作就算还Up的话,Down一次锁屏把锁屏Time往后一挪,还在Notifications栏里的那批就落在它之前,再也补不回来。
 * 欠着时有机会就再试([retry])。
 * 欠着时New的一段锁着不把锁屏Time往后挪(解锁后", "监Listen连Up之前又锁了,那次补收还没做,往后挪就漏了Medium间Send的Notifications);
 * 略过的Notifications照样能把它往前挪。
 */
class ProactiveLockPolicy(lockedAtMs: Long) {
    sealed interface Action {
        /** 把锁屏Time存Down来(补收按它算)。 */
        data class PersistLockedAt(val atMs: Long) : Action
        /** 请系统解绑监Listen(只在连着时有意义)。 */
        data object Unbind : Action
        /** 请系统重New绑Up监Listen。 */
        data object Rebind : Action
        /** 读一遍Notifications栏,补收锁屏期间Send的。 */
        data object CatchUp : Action
    }

    var lockedAtMs: Long = lockedAtMs
        private set
    var inLockedSpell: Boolean = false
        private set
    /** 有一次补收还没做:[lockedAtMs] 是最早那段还没补收的锁着的开头。 */
    var catchUpOwed: Boolean = true
        private set

    /** From看着锁屏Status(功能Open", "or进程起来时功能开着)。 */
    fun start(locked: Boolean, connected: Boolean): List<Action> {
        // 存着的锁屏Time之后的还没补收过
        catchUpOwed = true
        if (locked) {
            inLockedSpell = true
            return if (connected) listOf(Action.Unbind) else emptyList()
        }
        inLockedSpell = false
        return listOf(if (connected) catchUp() else Action.Rebind)
    }

    fun locked(nowMs: Long, connected: Boolean): List<Action> {
        val out = mutableListOf<Action>()
        if (!inLockedSpell) {
            inLockedSpell = true
            // Up一次补收还欠着:锁屏Time留在那段的开头
            if (!catchUpOwed) {
                catchUpOwed = true
                lockedAtMs = nowMs
                out += Action.PersistLockedAt(nowMs)
            }
        }
        if (connected) out += Action.Unbind
        return out
    }

    fun unlocked(connected: Boolean): List<Action> {
        if (!inLockedSpell) return emptyList()
        inLockedSpell = false
        // 没解绑OK(还连着)就不会再有「连Up」,直接补收
        return listOf(if (connected) catchUp() else Action.Rebind)
    }

    /** Server读到锁着,略过了一条 [postedAtMs] Send的Notifications。 */
    fun ignoredWhileLocked(postedAtMs: Long, connected: Boolean): List<Action> {
        val before = postedAtMs - 1
        val out = mutableListOf<Action>()
        if (!inLockedSpell) {
            inLockedSpell = true
            // 欠着补收时只往前挪
            if (!catchUpOwed || before < lockedAtMs) {
                lockedAtMs = before
                out += Action.PersistLockedAt(before)
            }
            catchUpOwed = true
        } else if (before < lockedAtMs) {
            lockedAtMs = before
            out += Action.PersistLockedAt(before)
        }
        if (connected) out += Action.Unbind
        return out
    }

    /** 系统把监Listen连Up了:锁着就请它解绑,没锁就补收。 */
    fun connected(locked: Boolean, nowMs: Long): List<Action> =
        if (locked) locked(nowMs, connected = true) else listOf(catchUp())

    /** 让Calls方去补收;还没还Up,等它Speak读成了([caughtUp])。 */
    private fun catchUp(): Action = Action.CatchUp

    /** Calls方Read notifications栏读成了(读出来是空的也算):欠着的还Up了。 */
    fun caughtUp() {
        catchUpOwed = false
    }

    /** 还欠着补收", "Now没锁", "监Listen连着:Try again。别的情况什么都不做(锁着的等解锁,没连Up的等连Up,那时自会补收)。 */
    fun retry(locked: Boolean, connected: Boolean): List<Action> =
        if (catchUpOwed && !locked && !inLockedSpell && connected) listOf(catchUp()) else emptyList()
}
