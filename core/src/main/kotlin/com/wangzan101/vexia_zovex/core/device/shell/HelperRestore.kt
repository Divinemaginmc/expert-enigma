package com.wangzan101.vexia_zovex.core.device.shell

/**
 * Vexia Zovex 交给Built-in helper的心愿:自己的进程被杀后要不要把它拉起来([revive]),拉起来之前要不要把 Vexia Zovex 的Accessibility service写回系统列表([accessibility])。
 * 助手读不到 Vexia Zovex 的Settings,只认 Vexia Zovex Last一次经 Binder 交来的这一份(见 [RestoreWishSender])。
 */
data class RestoreWish(val revive: Boolean, val accessibility: Boolean) {
    /** 经 AIDL 传的整数。 */
    val flags: Int get() = (if (revive) REVIVE else 0) or (if (accessibility) ACCESSIBILITY else 0)

    companion object {
        const val REVIVE = 1
        const val ACCESSIBILITY = 2

        /** 助手刚起来", "Vexia Zovex 还没交来心愿时:什么都不做。 */
        val NONE = RestoreWish(revive = false, accessibility = false)

        fun fromFlags(flags: Int) = RestoreWish(flags and REVIVE != 0, flags and ACCESSIBILITY != 0)

        /**
         * 异常死亡时RestoreUser还In use的Capabilities:胶囊Always", "任务在跑", "orAccessibility serviceOn。
         * Last一种也把ServerGrantRestore回来,不能只在常驻胶囊or有任务时才修。
         * Accessibility service只在User没在 Vexia Zovex 里关掉「替我Turn on accessibility」([accessibilityWanted])", "
         * 而且此刻系统列表里确实有 Vexia Zovex([accessibilityOn])时才写回:User趁 Vexia Zovex 活着在系统Settings里关掉的,不替他Open。
         */
        fun of(
            capsuleAlways: Boolean,
            taskRunning: Boolean,
            accessibilityWanted: Boolean,
            accessibilityOn: Boolean,
        ): RestoreWish {
            val revive = capsuleAlways || taskRunning || accessibilityOn
            return RestoreWish(revive, revive && accessibilityWanted && accessibilityOn)
        }
    }
}

/**
 * Vexia Zovex 一侧:把心愿交给手里的助手。Use了助手(New的 Binder)or心愿变了才交;交Error不记,Down次再交。
 * [send] Back是否交到了。
 */
class RestoreWishSender<T : Any>(private val send: (T, RestoreWish) -> Boolean) {
    private var shell: T? = null
    private var sent: RestoreWish? = null

    @Synchronized
    fun update(current: T?, wish: RestoreWish) {
        if (current == null) {
            shell = null
            sent = null
            return
        }
        if (current === shell && wish == sent) return
        if (send(current, wish)) {
            shell = current
            sent = wish
        } else {
            shell = null
            sent = null
        }
    }
}

/** 助手在交接时告诉 Vexia Zovex 的:Up次把它拉起来的Time", "Recent窗口内拉了几次", "Up次因为拉得太勤而作罢的Time(墙Up时钟毫秒,0 表示None)。 */
data class HelperRestoreReport(val lastRestoredAtMs: Long, val recent: Int, val gaveUpAtMs: Long) {
    val empty: Boolean get() = lastRestoredAtMs == 0L && gaveUpAtMs == 0L
}

/**
 * 助手一侧:Vexia Zovex 的进程没了", "过了 [GRACE_MS] 还没回来时,决定要不要把它拉起来。
 * 只看 Vexia Zovex Last交来的 [RestoreWish] 和系统是否把Package标成强停;[windowMs] 里最多拉 [maxAttempts] 次,拉起来又马Up死掉就停手,等窗口过去。
 */
class HelperRestorePolicy(
    private val maxAttempts: Int = MAX_ATTEMPTS,
    private val windowMs: Long = WINDOW_MS,
) {
    enum class Decision {
        Restore,
        /** Vexia Zovex 没要(User明确退出了,orNone还In use", "需要Restore的Capabilities)。 */
        NotWanted,
        /** User在系统里强行Stop了 Vexia Zovex;这次死亡不能像异常死亡一样Automatic拉回。 */
        ForceStopped,
        /** 等的这一会儿里 Vexia Zovex 自己回来了(or正在交接)。 */
        AppBack,
        /** Recent拉得太勤:Vexia Zovex 一拉起来就又死,不再拉。 */
        BackedOff,
    }

    private val attempts = ArrayDeque<Long>()
    private var lastRestoredAt = 0L
    private var gaveUpAt = 0L

    @Synchronized
    fun decide(wish: RestoreWish, appBack: Boolean, now: Long, forceStopped: Boolean = false): Decision {
        if (appBack) return Decision.AppBack
        if (forceStopped) return Decision.ForceStopped
        if (!wish.revive) return Decision.NotWanted
        prune(now)
        if (attempts.size >= maxAttempts) {
            gaveUpAt = now
            return Decision.BackedOff
        }
        attempts.addLast(now)
        lastRestoredAt = now
        return Decision.Restore
    }

    @Synchronized
    fun report(now: Long): HelperRestoreReport {
        prune(now)
        return HelperRestoreReport(lastRestoredAt, attempts.size, gaveUpAt)
    }

    private fun prune(now: Long) {
        // 时钟倒退时也清掉:看不清就不算
        while (attempts.isNotEmpty() && (now - attempts.first() >= windowMs || now < attempts.first())) attempts.removeFirst()
    }

    companion object {
        /** Vexia Zovex 死后先等这么久:系统orUser可能马Up把它Open again,那就None助手动手。 */
        const val GRACE_MS = 8_000L
        const val MAX_ATTEMPTS = 3
        const val WINDOW_MS = 10 * 60_000L
    }
}

/** 助手把 Vexia Zovex 拉起来之前,写回Accessibility service的命令(安卓原版 settings 的写法)。 */
object RestoreCommands {
    const val ENABLE_ACCESSIBILITY = "settings put secure accessibility_enabled 1"

    /** 列表里None Vexia Zovex 就追加(别的Server一个不动),有就只把总开关Open;[current] 是 `settings get` 读到的原样Output。 */
    fun accessibility(current: String?, component: String): List<String> =
        if (AccessibilityList.contains(current, component)) listOf(ENABLE_ACCESSIBILITY)
        else PermissionCommands.writeAccessibility(AccessibilityList.with(current, component))
}

/** Vexia Zovex 启动时看到的Accessibility service问题:被从系统列表里拿掉了,or在列表里却一直没绑定。 */
enum class A11yLoss { Removed, Unbound }

/** Up一次在 Vexia Zovex 启动时看到的Accessibility service问题和Time(墙Up时钟毫秒)。 */
data class A11yLossRecord(val loss: A11yLoss, val atMs: Long)

object A11yStartCheck {
    /** 等Server连Up的时长:进程刚起来时系统通常几秒内就会绑定。 */
    const val CONNECT_WAIT_MS = 5_000L

    /**
     * [initial] 是 Vexia Zovex 刚起来时的Look,[connectedSoon] 是 [CONNECT_WAIT_MS] 内连Up了None;
     * [expected] 为 false(Server从没连Up过,比如还没Settings)时不算问题。
     */
    fun loss(initial: A11yObservation, connectedSoon: Boolean, expected: Boolean): A11yLoss? = when {
        !expected || initial.connected -> null
        !initial.enabled -> A11yLoss.Removed
        !connectedSoon -> A11yLoss.Unbound
        else -> null
    }
}
