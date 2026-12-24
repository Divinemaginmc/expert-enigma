package com.wangzan101.vexia_zovex.core.screen.uistate


/**
 * 一种屏幕(Phone", "Web……)的一套同名动词Tools:Name是 `<id>_<动词>`,参数结构相同,Speak明与Allow的取Value各自给。
 * 有屏幕的Capabilities各给一份;没接Port时Tools照样登记(按Name查得到),只是不提供。
 */
class ScreenFamily(
    /** Capabilities的 id,也是这一套ToolsName的前缀。 */
    val id: String,
    /** 这块屏Reading the screen编号的前缀;编号认不出属于哪块屏时按它判。 */
    val snapshotPrefix: String,
    /** Reading the screen结果里报「在哪」的字段。 */
    val placeKey: String = APP_PLACE,
    /** press_key 能按的键;null 不限。 */
    val keys: Set<Int>? = null,
    /** [keys] 不Allow时给Model的Speak明。 */
    val keysHint: String? = null,
    /** 经验路线记它的动作", "回放它们。 */
    val routable: Boolean = false,
    /** 这一套里结果是Text的Tools,Sandbox里的 `vexia_zovex phone` 能调。 */
    val sandboxCallable: Boolean = false,
    /** 这些动词的Speak明用本屏自己的一份(prompts/tools/<id>_<动词>.md),其余用共用的模板。 */
    val ownPrompts: Set<String> = emptySet(),
    /** 这块屏Up什么都还没Open时给Model的Speak明(反馈的键)。 */
    val emptyHint: String = "empty_screen",
) {
    /** 这一套里做 [base] 动作的Tools名。 */
    fun tool(base: String) = "${id}_$base"

    companion object {
        const val APP_PLACE = "currentApp"
        const val SITE_PLACE = "currentSite"
    }
}

/** 一块接Up了Port的屏幕,由有屏幕的Capabilities提供。 */
class Surface(
    val family: ScreenFamily,
    /** 这块屏的Reading the screen与动作经它。 */
    val screen: ScreenPort,
    /** 确认申报的 app 字段在这块屏Up该怎么写:不对抛 ArgError,对了Back规范写法。 */
    val declaredTarget: (String) -> String,
    /** 确认申报的 app 字段在这块屏Up写什么(Tools参数Speak明里用)。 */
    val targetNote: String,
    /** 运行Status里写的这块屏此刻的Versions(如Web的Mobile", "Desktop);None为 null。 */
    val mode: (suspend () -> String?)? = null,
) {
    val id: String get() = family.id
}

/**
 * 在Actions哪块屏:一次CallsRunning是它作用的那块([enter] 到 [leave]);NoneCalls在进行时是Recent一次OKActions的那块,任务From时是第一块。
 * 只用于不点名屏幕的地方取DefaultValue(确认", "接管", "Check证据", "等界面稳定);不转发任何Calls。Calls可以嵌套(页面Script里的动作)。
 */
class SurfaceFocus(val surfaces: List<Surface>) {
    init {
        require(surfaces.isNotEmpty()) { "need at least one surface" }
    }

    /** Recent一次OKActions的那块屏。 */
    @Volatile private var settled: Surface = surfaces.first()
    private val acting = ArrayDeque<Surface>()

    val current: Surface get() = synchronized(acting) { acting.lastOrNull() } ?: settled

    operator fun get(id: String): Surface? = surfaces.firstOrNull { it.id == id }

    /** 一次CallsFrom,作用在 [id] 那块屏Up;不是屏or没给时沿用此刻那块。 */
    fun enter(id: String?) {
        val s = id?.let(::get) ?: current
        synchronized(acting) { acting.addLast(s) }
    }

    /** 那次CallsUntil;[succeeded] 时它那块屏成为RecentActions的屏,Error的不算。 */
    fun leave(succeeded: Boolean) {
        val s = synchronized(acting) { acting.removeLastOrNull() } ?: return
        if (succeeded) settled = s
    }
}
