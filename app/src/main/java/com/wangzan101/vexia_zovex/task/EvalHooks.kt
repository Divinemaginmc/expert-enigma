package com.wangzan101.vexia_zovex.task

import androidx.webkit.WebViewAssetLoader
import com.wangzan101.vexia_zovex.core.agent.TaskState
import com.wangzan101.vexia_zovex.core.safety.gate.ConfirmationRequest
import com.wangzan101.vexia_zovex.core.cap.phone.OperatingPace

/**
 * 评测跑器用的钩子。只在Test里Settings;产品代码里全是DefaultValue,行为不变。
 * 进程里一份(见 [TaskEnvironment]),同时跑的几个任务共用(AutomaticAnswer只看提问本身,对哪个任务都一样)。
 */
class EvalHooks {
    /** 追问(ask_user)的AutomaticAnswer;Back null or空白表示不答,任务一直等到评测超时。 */
    @Volatile var autoAnswer: ((prompt: String, options: List<String>?) -> String?)? = null

    /** 遇到接管时评测跑器怎么做:cancel(Cancel task,记为 takeover)or wait(等人处理)。由跑器Read。 */
    @Volatile var onTakeover: String = "cancel"

    /** 单题StepsUp限;null 用 Agent 的DefaultValue。 */
    @Volatile var maxSteps: Int? = null

    /** 不照学过的路线回放(题目强制Web渠道时:路线只记PhoneUp的How-tos);产品里恒为 false。 */
    @Volatile var skipReplay: Boolean = false

    /**
     * 确认关卡的AutomaticAnswer;非空时不等User,直接用它的结果(评测里恒为 false:绝不真的Send", "Delete", "Place order)。
     * 关卡照常记事件,卡片Content留给评测核对。
     */
    @Volatile var autoDecideConfirmation: ((ConfirmationRequest) -> Boolean)? = null


    /** 覆盖「从办成的任务里学Skills」开关;null 用Settings里的。评测Default关(EvalRunTest 设 false),只有训练轮Open。 */
    @Volatile var learnSkills: Boolean? = null

    /** 覆盖「Automatic记住我Speak过的事」开关;null 用Settings里的。评测Default关,只有Memory题集Open。 */
    @Volatile var rememberMemory: Boolean? = null

    /** 覆盖Settings里的Operating pace;null 用Settings里的。评测和真机验收Default用「Fast」,按参数才Use成别的。 */
    @Volatile var operatingPace: OperatingPace? = null

    /** 任务的BackgroundBrowser额外能Open的本地网站(评测的模拟网站,打进TestPackage);产品里为空。 */
    @Volatile var webAssetLoaders: List<WebViewAssetLoader> = emptyList()

    fun reset() {
        webAssetLoaders = emptyList()
        operatingPace = null
        learnSkills = null
        rememberMemory = null
        autoAnswer = null
        onTakeover = "cancel"
        maxSteps = null
        skipReplay = false
        autoDecideConfirmation = null
    }

    internal fun answerFor(state: TaskState): String? {
        val s = state as? TaskState.WaitingInput ?: return null
        return autoAnswer?.invoke(s.prompt, s.options)?.trim()?.takeIf { it.isNotEmpty() }
    }

    internal fun decisionFor(state: TaskState): Boolean? {
        val s = state as? TaskState.WaitingConfirmation ?: return null
        return autoDecideConfirmation?.invoke(s.request)
    }
}
