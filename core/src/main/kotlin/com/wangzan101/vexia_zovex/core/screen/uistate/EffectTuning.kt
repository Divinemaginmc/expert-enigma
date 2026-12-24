package com.wangzan101.vexia_zovex.core.screen.uistate

/**
 * 判动作效果用的All门槛,集Medium在一处。都是先定的初Value,要按真机UpRemember的运行(动作前后的界面与结果)校准,
 * Change动时连同 ActionEffectTest", "FrameDiffTest 的样例一起看。坐标都按 0–999 归一化。
 */
object EffectTuning {
    // ---- 界面结构 ----
    /** 明显变了:至少这么多处变化…… */
    const val MAJOR_MIN = 3
    /** ……且至少占元素的这个比例。 */
    const val MAJOR_SHARE = 0.10
    /** 同一个Input框Use了字:前后Medium心相距不超过这么远。 */
    const val NEAR = 50
    /** 读回时认同一个Input框:Medium心相距不超过这么远。 */
    const val SAME_FIELD = 120
    /** 有信息量的元素少于这么多(自绘界面)时,Large面积的画面变化也算明显变了。 */
    const val FEW_ELEMENTS = 3

    // ---- 画面(旁证;格子与阈Value见 FrameTuning) ----
    /** 坐标动作看落点周围多Large一块(半宽)。 */
    const val POINT_REGION = 60

    // ---- Wait ----
    /** PortNone在动作里等过界面时,判效果前等界面稳定的Up限。 */
    const val SETTLE_MS = 1_500L
    /** 看起来没变时再等这么久重看一次(界面可能是异步Update的)。 */
    const val RECHECK_MS = 700L
    /** 动作前看一眼最多花的Time;来不及就只按Port的事实判。 */
    const val PROBE_MS = 1_000L
    /** 动作之后判效果最多多花的Time(Wait加读界面);到了就按已有的事实DownConclusion。 */
    const val BUDGET_MS = 2_500L
}
