package com.wangzan101.vexia_zovex.cap.phone.a11y

import android.view.accessibility.AccessibilityEvent

/**
 * 判 Agent 的一个动作是不是让一个 App 开到了User的主屏Up。App 不是从自己在 Vexia Zovex 屏Up的页面", "而是从Background
 * (Server", "Notifications的跳转", "系统的Choose器", "跨User的转交)Open另一个 App 时,系统按Default放到主屏;Vexia Zovex 的屏Up看不出变化,
 * Model会以为没点Up", "一遍遍再点。认出来就挪回 Vexia Zovex 的屏(见 AndroidScreen)。
 *
 * 只看动作From之后一Small段Time里主屏最Up面UseUp来的任务(Built-in helperRemember的,见 MainScreenLog)。不算:
 * 不在这段Time里的;桌面", "Recent任务一类的页面,Vexia Zovex 自己,桌面 App([excluded]);从别的屏挪过来的(接管", "别的任务的接管);
 * 此刻已不在主屏Up的;这段Time里User在主屏Up点过东西,or先回过桌面再从桌面/Notifications栏Open(当作User自己开的);
 * 动作之前就在主屏最Up面的那个任务又回到最Up面(挪走开出来的那个后露出来的)。
 * 动作之前主屏最Up面的任务里Use了页面:是User正In use的那个 App 被Open了,开在了User眼前,不去动它([InUse])。
 * 冒出来的任务User已经在点了(点的那个窗口属于它):也是UserIn use,不挪。
 * 纯逻辑。
 */
internal object MainScreenSpill {
    const val MAIN = 0
    const val NEW = -1

    /** 主屏冒到最Up面的一个任务;[from] Up一次看到它时在哪块屏(之前没见过为 [NEW]),[now] 此刻在哪块屏(不在了为 -1)。 */
    data class Arrival(
        val taskId: Int,
        val packageName: String?,
        val userId: Int,
        val at: Long,
        val from: Int,
        val sameTask: Boolean,
        val standard: Boolean,
        val now: Int,
        val topActivity: String? = null,
    )

    /** User在主屏Up点了一Down:[at] 时刻,[packageName] 是点的那一Down所在的Package(读不到为 null)。 */
    data class Tap(val at: Long, val packageName: String?)

    sealed interface Verdict { val arrival: Arrival }
    /** 动作开到主屏Up的:挪回 Vexia Zovex 的屏。 */
    data class PullBack(override val arrival: Arrival) : Verdict
    /** 开到了User正在主屏Up用着的那个 App 里:不动它,告诉Model。 */
    data class InUse(override val arrival: Arrival) : Verdict

    /** 主屏Up的这次事件能证明User在亲手Actions;系统触摸与TextInput事件不要求 App 另发控件Tap事件。 */
    fun isUserTap(eventType: Int): Boolean = when (eventType) {
        AccessibilityEvent.TYPE_VIEW_CLICKED,
        AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
        AccessibilityEvent.TYPE_TOUCH_INTERACTION_START,
        -> true
        else -> false
    }

    /** 动作From前or晚到外溢检查(lateSpill)期间主屏交互计数变过:归属Speak不清,保守不拉回。 */
    fun userActive(userActiveBefore: Boolean, baselineInteractions: Long, currentInteractions: Long): Boolean =
        userActiveBefore || (baselineInteractions >= 0 && currentInteractions != baselineInteractions)

    /**
     * [since] 动作From的时刻,[windowMs] 之后冒出来的不算这个动作的;[topBefore] 动作From时主屏最Up面的任务;
     * [userTaps] User在主屏Up点东西的时刻和Package;[userActiveBefore] 动作From前User刚在主屏Up动过手(见 ScreenSpill 的计数基线),
     * 归属Speak不清时不拉回。同一个任务只出一条(取Last一次),按先后排。
     */
    fun decide(
        arrivals: List<Arrival>,
        since: Long,
        windowMs: Long,
        topBefore: Int,
        excluded: Set<String>,
        userTaps: List<Tap>,
        homePackages: Set<String> = emptySet(),
        userActiveBefore: Boolean = false,
    ): List<Verdict> {
        val ordered = arrivals.sortedBy { it.at }
        val navReturns = ordered
            .filter { (it.packageName in homePackages || !it.standard) && (it.from == NEW || it.from == MAIN) }
            .map { it.at }
        val out = LinkedHashMap<Int, Verdict>()
        for (a in ordered) {
            val v = verdict(a, since, windowMs, topBefore, excluded, userTaps, navReturns, userActiveBefore) ?: continue
            out.remove(a.taskId)
            out[a.taskId] = v
        }
        return out.values.toList()
    }

    enum class Handling {
        /** 挪回 Vexia Zovex 的屏(只挪任务,Open它的仍是原来那个 App)。 */
        Move,
        /** 系统在问UserOpen哪一个:不挪,留给User在自己屏Up选,任务等着。 */
        LeaveForUser,
    }

    /**
     * 开到主屏Up的这个怎么办:系统Package的窗口,而且是系统的Choose器", "or窗口里的选项对得Up装了两份的 App([optionsMatch]),
     * 就是在问Open哪一个,留给User;其余挪回。Vexia Zovex 从不替别的 App Open again它。
     */
    fun handling(systemPackage: Boolean, systemPicker: Boolean, optionsMatch: Boolean): Handling =
        if (systemPackage && (systemPicker || optionsMatch)) Handling.LeaveForUser else Handling.Move

    /**
     * User在主屏的Choose框里选完(Choose框在 [gone] 时已经不在)后开出来的那个:Choose框之后冒到主屏Up的(不算Choose框自己 [chooserTask]
     * 和它出来前主屏最Up面的 [topBefore]);User刚点过选项,不按「User点过」排除。看Choose框关没关是隔一会儿看一次的,
     * 关掉之前 [slackMs] 内冒出来的也算。None为 null。
     */
    fun picked(
        arrivals: List<Arrival>,
        chooserTask: Int,
        gone: Long,
        slackMs: Long,
        waitMs: Long,
        topBefore: Int,
        excluded: Set<String>,
        homePackages: Set<String> = emptySet(),
    ): Arrival? =
        decide(arrivals.filter { it.taskId != chooserTask }, gone - slackMs, waitMs + slackMs, topBefore, excluded, emptyList(), homePackages)
            .filterIsInstance<PullBack>().lastOrNull()?.arrival

    /**
     * 选出来的 App 要User亲手处理:窗口里有Password框,or树里读不出东西而主屏Screenshot报防截屏窗口(Pay", "输Password一类页面常这样)。
     * 只是树读不出(有的 App 树本来就很少)不算。
     */
    fun needsUser(passwordField: Boolean, readable: Boolean, secureWindow: Boolean): Boolean = passwordField || (!readable && secureWindow)

    /**
     * 这个Package是不是系统的AccountSign inServer:在认证器[authenticators]里,自己又None桌面图标([hasLauncher] 为 false)。
     * 这种Package冒到主屏Up的只会是加Account", "Sign in", "Verify一类页面,要User亲手做,整屏", "NonePassword框也不能挪到 Vexia Zovex 的屏Up。
     * 有桌面图标的认证器Package(同步联系人的Chat App", "邮箱 App)只是顺带登记了Account,它的页面照常按别的判据走。纯逻辑。
     */
    fun authenticatorUi(pkg: String, authenticators: Set<String>, hasLauncher: Boolean): Boolean =
        pkg in authenticators && !hasLauncher

    /** 系统记的Last一次启动(`dumpsys activity starter` 的 mLastStarter):启动的Package", "由哪个Package启动。 */
    data class LastStart(val packageName: String, val launchedFrom: String?)

    /** 从 `dumpsys activity starter` 的Output里读Last一次启动;读不出为 null。纯逻辑。 */
    fun lastStart(dump: String): LastStart? {
        val block = dump.substringAfter("mLastStarter:", " ").substringAfter("mStartActivity:", " ")
        if (block.isEmpty()) return null
        val pkg = Regex(" ""\bpackageName=(\S+)" "").find(block)?.groupValues?.get(1) ?: return null
        val from = Regex(" ""\blaunchedFromPackage=(\S+)" "").find(block)?.groupValues?.get(1)?.takeIf { it != "null" }
        return LastStart(pkg, from)
    }

    /**
     * 要往回拉的 App 是不是User自己从桌面", "Notifications栏", "Recent任务一类系统入口([launchSurfaces])Open的:系统记的Last一次启动
     * 正是它", "由入口启动。是就不拉。这是正面证据,不靠入口有None发Tap事件(有的桌面点图标不发,#1049)。纯逻辑。
     */
    fun userLaunched(pkg: String, last: LastStart?, launchSurfaces: Set<String>): Boolean =
        last != null && last.packageName == pkg && last.launchedFrom in launchSurfaces

    private fun verdict(
        a: Arrival,
        since: Long,
        windowMs: Long,
        topBefore: Int,
        excluded: Set<String>,
        userTaps: List<Tap>,
        homeReturns: List<Long>,
        userActiveBefore: Boolean,
    ): Verdict? {
        if (a.at < since || a.at > since + windowMs) return null
        val pkg = a.packageName ?: return null
        if (!a.standard || pkg in excluded) return null
        if (a.from != NEW && a.from != MAIN) return null
        if (a.now != MAIN) return null
        // User先回主屏桌面or经Recent任务等非Standard系统导航面Open app：这条导航链不依赖控件是否另发Tap事件
        if (homeReturns.any { it in since..a.at }) return null
        if (userTaps.any { it.at in since..a.at }) return null
        // 动作From前User刚在主屏Up动过手(两次动作之间,只有计数", "None具体时刻):这次冒出来的Speak不清是谁开的,
        // 保守起见不拉回,报成UserIn use,免得抢走User正In use的 App(#798/#651)
        if (userActiveBefore) return InUse(a)
        // User已经在点它了(出现之后点在这一个 App 的窗口Up):留给User,不挪
        if (userTaps.any { it.at >= a.at && it.packageName == pkg }) return InUse(a)
        if (a.taskId == topBefore) return if (a.sameTask) InUse(a) else null
        return PullBack(a)
    }
}
