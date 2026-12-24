package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * 装在另一份User(分身", "工作资料一类的资料)里的那份 App:[packageName] Package名,[userId] 那份User的编号(Open时用它指定),
 * [userName] 系统给那份User起的Name(随系统Language,不写死;读不到为空)。
 */
data class AppCopy(val packageName: String, val userId: Int, val userName: String) {
    /** 列给Model看的Name:「App 名 (another copy: 那份User的Name)」。 */
    fun label(appLabel: String): String = "$appLabel (another copy: ${userName.ifBlank { "user $userId" }})"
}

/**
 * 哪几份别的User里的 App 能给 Vexia Zovex Open,以及列出来的那几项。纯逻辑,Built-in helper(判哪几份UserReady)和 Vexia Zovex(列出", "核对)共用。
 *
 * 判一份User能不能用(按安卓的多User概念,读 UserManager 给的 UserInfo", "UserProperties 和系统自己给Mark起的Name,不看UserName):
 * 1. 先排除,不管别的怎样:User类型带 private;系统的Mark名里带 HIDDEN or PRIVATE;系统标明对别的 App Hide
 *    (UserProperties 的 profileApiVisibility);访客", "演示", "临时", "Paused(Mark名 GUEST / DEMO / EPHEMERAL / DISABLED,
 *    读不到Mark名时按原版的这几个Mark位)。私密空间一类的一律不列也不Open,哪怕它Running now", "和CurrentUser连在一起。
 * 2. Running now且已解锁;不在安静模式(工作资料Pause时是安静模式)。
 * 3. 和CurrentUser连在一起:资料组(profileGroupId)和CurrentUser的那一组相同,or系统报的Up级User(parentId)就是CurrentUser。
 * 4. 而且看得出是分身or工作资料:User类型带 clone,or系统的Mark名里带 CLONE,or UserProperties Speak它和Up级User共用媒体,
 *    or是原版的工作资料类型 android.os.usertype.profile.MANAGED。
 * 任何一项读不到都按不满足算:宁可漏列一份,不碰User没打算给别人看的资料。
 */
object AppCopies {
    // UserInfo.FLAG_*(原版的Value);只在读不到系统的Mark名时用
    const val FLAG_GUEST = 0x4
    const val FLAG_DISABLED = 0x40
    const val FLAG_QUIET_MODE = 0x80
    const val FLAG_EPHEMERAL = 0x100
    const val FLAG_DEMO = 0x200
    private const val EXCLUDED_FLAGS = FLAG_GUEST or FLAG_DISABLED or FLAG_EPHEMERAL or FLAG_DEMO
    private val EXCLUDED_NAMES = setOf("GUEST", "DEMO", "EPHEMERAL", "DISABLED")

    /** UserInfo.NO_PROFILE_GROUP_ID(即 UserHandle.USER_NULL):不在任何资料组里。 */
    const val NO_PROFILE_GROUP = -10000
    const val TYPE_MANAGED = "android.os.usertype.profile.MANAGED"

    /**
     * Built-in helper读到的一份User:[flags] UserInfo 的Mark,[flagNames] 系统给这些Mark起的Name(UserInfo.flagsToString,含系统Custom的;
     * 读不到为 null),[type] User类型(读不到为 null),[profileGroupId] 资料组,[parentId] 系统报的Up级User(None为 null),
     * [running] Running now,[unlocked] 已解锁,[quiet] 处于安静模式,[mediaShared] UserProperties.isMediaSharedWithParent,
     * [hidden] UserProperties 标明对别的 App Hide;这两项读不到为 null。
     */
    data class User(
        val id: Int,
        val flags: Int,
        val type: String?,
        val profileGroupId: Int,
        val running: Boolean,
        val unlocked: Boolean = running,
        val quiet: Boolean = false,
        val mediaShared: Boolean? = null,
        val hidden: Boolean? = null,
        val flagNames: List<String>? = null,
        val parentId: Int? = null,
    )

    /** 一份User为什么能用or不能用;只有 [Copy] 能用。 */
    enum class Verdict { Copy, Self, Private, Flags, Stopped, Locked, Quiet, NotLinked, NotCopy }

    fun verdict(u: User, current: Int, group: Int): Verdict {
        val type = u.type.orEmpty()
        val names = u.flagNames.orEmpty().map { it.uppercase() }
        return when {
            u.id == current -> Verdict.Self
            type.contains("private", ignoreCase = true) || u.hidden == true ||
                names.any { "HIDDEN" in it || "PRIVATE" in it } -> Verdict.Private
            (if (u.flagNames != null) names.any { it in EXCLUDED_NAMES } else u.flags and EXCLUDED_FLAGS != 0) -> Verdict.Flags
            !u.running -> Verdict.Stopped
            !u.unlocked -> Verdict.Locked
            u.quiet || u.flags and FLAG_QUIET_MODE != 0 || "QUIET_MODE" in names -> Verdict.Quiet
            !(u.profileGroupId == group && group != NO_PROFILE_GROUP) && u.parentId != current -> Verdict.NotLinked
            type.contains("clone", ignoreCase = true) || names.any { "CLONE" in it } || u.mediaShared == true || type == TYPE_MANAGED -> Verdict.Copy
            else -> Verdict.NotCopy
        }
    }

    /** CurrentUser [current] 所在的资料组;CurrentUser读不到or不在组里时就是它自己。 */
    fun groupOf(current: Int, users: List<User>): Int =
        users.firstOrNull { it.id == current }?.profileGroupId?.takeIf { it != NO_PROFILE_GROUP } ?: current

    /** 能Open里面 App 的那几份别的User的编号。 */
    fun usable(current: Int, users: List<User>): List<Int> {
        val group = groupOf(current, users)
        return users.filter { verdict(it, current, group) == Verdict.Copy }.map { it.id }
    }

    /** 给Diagnostics的一行:每份别的User的编号", "Mark(和系统给的Mark名)", "类型", "资料组", "Up级", "判定;不含Name和装了什么。 */
    fun summary(current: Int, users: List<User>): String {
        val group = groupOf(current, users)
        val others = users.filter { it.id != current }
        val usable = others.count { verdict(it, current, group) == Verdict.Copy }
        if (others.isEmpty()) return "no other users"
        return "${others.size} other, $usable usable: " + others.joinToString("; ") { u ->
            "${u.id} flags=0x${Integer.toHexString(u.flags)}" + (u.flagNames?.let { " (${it.joinToString("|")})" } ?: " ") +
                " type=${u.type ?: "?"} group=${u.profileGroupId}" + (u.parentId?.let { " parent=$it" } ?: " ") +
                (if (!u.running) " stopped" else if (u.unlocked) " unlocked" else " locked") +
                " -> ${verdict(u, current, group).name.lowercase()}"
        }
    }

    /** `dumpsys user` 里一份User的几项:系统给Mark起的Name(括号里的)", "Up级User(parentId)。 */
    data class Dumped(val flagNames: List<String>?, val parentId: Int?)

    private val DUMP_USER = Regex(" ""UserInfo\{(\d+):" "")
    private val DUMP_PARENT = Regex(" ""parentId=(-?\d+)" "")
    private val DUMP_FLAGS = Regex(" ""^\s*Flags:\s*-?\d+\s*\(([^)]*)\)" "")

    /** 读 `dumpsys user`:每份User(编号)的Mark名和Up级User;读不到Mark名的为 null。反射读不到Mark名时用。 */
    fun parseDumpsys(output: String): Map<Int, Dumped> {
        val out = linkedMapOf<Int, Dumped>()
        var id: Int? = null
        for (line in output.lineSequence()) {
            val user = DUMP_USER.find(line)
            if (user != null) {
                val u = user.groupValues[1].toInt()
                id = u
                out[u] = Dumped(null, DUMP_PARENT.find(line)?.groupValues?.get(1)?.toInt())
                continue
            }
            val u = id ?: continue
            val flags = DUMP_FLAGS.find(line) ?: continue
            out[u] = out.getValue(u).copy(flagNames = flags.groupValues[1].split('|').map(String::trim).filter(String::isNotEmpty))
        }
        return out
    }

    /**
     * 列出的另一份:[apps] CurrentUser能Open的 App(Package名, Show名),[users] 能用的那几份User(带Name),
     * [packages] 每份User里装的Package。只列CurrentUser也装着的(和列表里的 App 对得Up),按 [apps] 的先后排。
     */
    fun copies(apps: List<Pair<String, String>>, users: List<UserProfile>, packages: Map<Int, Set<String>>): List<AppCopy> =
        apps.flatMap { (pkg, _) ->
            users.filter { pkg in packages[it.id].orEmpty() }.map { AppCopy(pkg, it.id, it.name) }
        }
}
