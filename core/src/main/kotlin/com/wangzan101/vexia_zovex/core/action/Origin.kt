package com.wangzan101.vexia_zovex.core.action

/** 子步画面怎么存:交给Calls方(Model单步按自己的顺序存)", "界面变了才当场存", "不存。 */
enum class Frames { Caller, WhenChanged, None }

/** 被拦Down时的Speak明写给谁看:Model(ChineseSpeak明", "确认流程)", "页面Script(Script拿到的错误)", "Calls方自己按代码Speak明。 */
enum class RefusalStyle { Model, Script, Code }

/**
 * 一种Source和别的Source有意不同的地方,只在这里写;执行顺序本身对所有Source都一样。
 * [source] 是Run records里的 source。
 */
data class OriginPolicy(
    val source: String,
    /** 能用User的Approve放行Pay;其余Source碰到Pay就停,Hand backModel,从不假设UserApprove过。 */
    val usesGrant: Boolean,
    /** 没配确认关卡时也判不可逆:子步命Medium就停,不靠关卡。 */
    val judgeWithoutGate: Boolean,
    /** 找不到点在哪个元素Up:true 不执行;false 放行但留痕。 */
    val refuseUnresolved: Boolean,
    /** Calls方Reading the screen之前刚等过锁屏关卡(回放要按等完之后的一屏核对),执行前不再等一次。 */
    val gatedByCaller: Boolean,
    /** 读只在所属的那次Calls里计数,最多提醒", "不叫停任务(页面Script里的轮询读)。 */
    val isolatedReads: Boolean,
    /** 一个动作最多等这么久,到点按 action_timeout 交回(动作没做完,让Calls方先Reading the screen再接着做)。 */
    val actionCapMs: Long,
    /** 动作一旦From就做完并Remember(不可Cancel):页面Script超时", "任务Cancel都不能把它掐在半Medium间。 */
    val finishOnceStarted: Boolean = false,
    val frames: Frames,
    /** 记路线要的目标元素与前后锚点(开着回放时)。 */
    val routeTargets: Boolean,
    /** 被确认关卡拦Down的这次Calls本身就是交给Model的结果,照常记进Run records。 */
    val recordsRefusal: Boolean,
    val refusals: RefusalStyle,
)

/** 一次动作从哪来;[step] 是它所在的循环轮次。 */
sealed interface Origin {
    val step: Int
    val policy: OriginPolicy

    /** Model的一次Tool calling。 */
    data class Model(override val step: Int) : Origin {
        override val policy get() = MODEL
    }

    /** do_steps 里的一步。 */
    data class Batch(override val step: Int) : Origin {
        override val policy get() = BATCH
    }

    /** web_script 里的一个 `vexia_zovex.*` 动作。 */
    data class Script(override val step: Int) : Origin {
        override val policy get() = SCRIPT
    }

    /** 经验回放的一步(不调Model)。 */
    data object Replay : Origin {
        override val step = 0
        override val policy get() = REPLAY
    }

    /** MCP Server端的Low层Tool calling；NoneModel，但仍须经过同一执行入口。 */
    data class McpTool(override val step: Int) : Origin {
        override val policy get() = MCP_TOOL
    }

    companion object {
        /** 一个页面Script动作的Up限:Open URL最多等 20 秒加载,再留余量等页面安静。 */
        const val SCRIPT_ACTION_CAP_MS = 40_000L
        /**
         * 其余Source一个动作的总时限:只兜住卡死", "自己又None时限的动作。要比自带时限最长的Tools(Sandbox命令 timeoutSec 最多 600 秒", "
         * 等别的任务放开 App 最多 180 秒)更长,不替它们提前掐断;追问", "接管", "确认等User的Time不在动作里,不受它限。
         */
        const val ACTION_CAP_MS = 11 * 60_000L

        // 只有Model单步能经UserApprove放行Pay;其余Source碰到Pay就StopHand back
        private val MODEL = OriginPolicy(
            "model", usesGrant = true, judgeWithoutGate = false, refuseUnresolved = false,
            gatedByCaller = false, isolatedReads = false, actionCapMs = ACTION_CAP_MS, frames = Frames.Caller, routeTargets = true,
            recordsRefusal = true, refusals = RefusalStyle.Model,
        )
        private val BATCH = OriginPolicy(
            "batch", usesGrant = false, judgeWithoutGate = true, refuseUnresolved = true,
            gatedByCaller = false, isolatedReads = false, actionCapMs = ACTION_CAP_MS, frames = Frames.WhenChanged, routeTargets = true,
            recordsRefusal = false, refusals = RefusalStyle.Code,
        )
        // Script是WebUp的一段程序,不能作为路线的一步回放
        private val SCRIPT = OriginPolicy(
            "script", usesGrant = false, judgeWithoutGate = true, refuseUnresolved = true,
            gatedByCaller = false, isolatedReads = true, actionCapMs = SCRIPT_ACTION_CAP_MS, finishOnceStarted = true, frames = Frames.WhenChanged, routeTargets = false,
            recordsRefusal = false, refusals = RefusalStyle.Script,
        )
        // 回放与Model单步一致:没配确认关卡时不判
        private val REPLAY = OriginPolicy(
            "replay", usesGrant = false, judgeWithoutGate = false, refuseUnresolved = true,
            gatedByCaller = true, isolatedReads = false, actionCapMs = ACTION_CAP_MS, frames = Frames.None, routeTargets = true,
            recordsRefusal = false, refusals = RefusalStyle.Code,
        )
        private val MCP_TOOL = OriginPolicy(
            "mcp_tool", usesGrant = false, judgeWithoutGate = true, refuseUnresolved = true,
            gatedByCaller = false, isolatedReads = false, actionCapMs = ACTION_CAP_MS, frames = Frames.None, routeTargets = false,
            recordsRefusal = true, refusals = RefusalStyle.Code,
        )
    }
}
