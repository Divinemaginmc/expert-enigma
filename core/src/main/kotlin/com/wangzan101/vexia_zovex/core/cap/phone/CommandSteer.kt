package com.wangzan101.vexia_zovex.core.cap.phone

/**
 * System command在做专门Tools做的事(点", "滑", "Type", "Press key", "Open app)时,结果里提醒Use回那个Tools:专门Tools在 Vexia Zovex 的屏Up做,
 * 做完会核实效果,shell 发的Input不核实。第一次只提醒", "照样执行;本任务提醒过之后,再做这几类事的命令不执行,
 * 只回那句提醒([refuses])。用 shell ShareText一律不执行,指向ShareText的Tools。查Status", "读Settings一类的命令不受影响。
 *
 * Type([Purpose.Type])例外:Flutter/WebView 等自绘界面的HideInput框,None障碍节点动作写不进去,只有 shell `input text`
 * 能写;Type本身也最安全", "可回读核对,所以Allow多次执行,不因 [steered] Refuse(#371)。
 */
internal object CommandSteer {
    enum class Purpose(val feedbackKey: String) {
        Gesture("system_command.use_tap"), Type("system_command.use_type"), Key("system_command.use_key"), Launch("system_command.use_launch"),
        Share("system_command.use_share"),
    }

    /** [purpose] 的命令这回不执行:Share一律不执行;其余在本任务已提醒过([steered])之后不执行——Type([Type])例外,Allow多次。 */
    fun refuses(purpose: Purpose?, steered: Boolean): Boolean =
        purpose == Purpose.Share || (purpose != null && purpose != Purpose.Type && steered)

    /** 命令里每一段 `input …` 的子命令(前面可带Input源和 -d 屏号)。 */
    private val INPUT = Regex(" ""(?:^|[;&|(\s])input\s+(?:(?:touchscreen|touchpad|keyboard|mouse|stylus|trackball|dpad|gamepad|joystick|rotaryencoder|touchnavigation)\s+)?(?:-d\s+\S+\s+)?([a-z]+)" "")
    private val LAUNCH = Regex(" ""(?:^|[;&|(\s])(?:am\s+(?:start|start-activity)\b|cmd\s+activity\s+start(?:-activity)?\b|monkey\s+(?:.*\s)?-p\s)" "")
    private val GESTURES = setOf("tap", "swipe", "draganddrop", "motionevent", "press", "roll")
    /** 启动的是Share:动作写全(android.intent.action.SEND)or只写 -a SEND。 */
    private val SHARE = Regex(" ""(?:android\.intent\.action\.SEND|-a\s+["']?SEND)(?![A-Za-z_])" "")
    /** Share的是Files(带 STREAM):ShareText的Tools做不了,按一般的启动算。 */
    private const val STREAM = "android.intent.extra.STREAM"

    /**
     * 命令在模仿哪一类专门Tools;都不是为 null。Type和点同在一条命令里时按Type算(要Speak的是Type该用什么);
     * ShareText排在最前:它一律不执行。
     */
    fun purpose(command: String): Purpose? {
        val subs = INPUT.findAll(command).map { it.groupValues[1] }.toSet()
        val launches = LAUNCH.containsMatchIn(command)
        return when {
            launches && SHARE.containsMatchIn(command) && STREAM !in command -> Purpose.Share
            "text" in subs -> Purpose.Type
            subs.any { it in GESTURES } -> Purpose.Gesture
            subs.any { it == "keyevent" || it == "keycombination" } -> Purpose.Key
            launches -> Purpose.Launch
            else -> null
        }
    }
}
