package com.wangzan101.vexia_zovex.core.cap.phone

import com.wangzan101.vexia_zovex.core.action.OutwardPacing

/**
 * 一个任务From时解析OK「Operating pace」:全局档位 + Settings里按Apply覆盖的列表(未覆盖的 App Follow global)。
 * Built in App 知识标 careful 的 App 在列表首次初始化时预置为 [OperatingPace.HUMAN](见 app Settings侧),运行时只看这份解析。
 */
class AppPacePlan(
    /** 全局档位(Settings › 干活时 › Operating pace;评测钩子设了档位时为钩子Value且覆盖为空)。 */
    val global: OperatingPace,
    /** 按Apply覆盖:Package名 → 档位。 */
    val overrides: Map<String, OperatingPace> = emptyMap(),
) {
    /** [pkg] 的实际档位:有覆盖用覆盖,否则全局;不知道Package名( null)为全局。 */
    fun of(pkg: String?): OperatingPace = overrides[pkg] ?: global

    /** [pkg] 是否限制浏览Fast慢(计屏数", "受Up限):只看User明确设的「Human-like」,全局Human-like不连带Up限(与旧版一致:Up限只给 careful App)。 */
    fun capped(pkg: String?): Boolean = pkg != null && overrides[pkg] == OperatingPace.HUMAN

    /** All apps 都按「Fast」(全局Fast且None更慢的覆盖):停留可以整个关掉([AppPacing.Off])。 */
    val allFast: Boolean get() = global == OperatingPace.FAST && overrides.values.all { it == OperatingPace.FAST }

    /** 这个任务在 App 里一步一步Actions的节奏:有覆盖时不能按全局档位整个变形,统一两套 limits", "Fast慢按 App 分。 */
    fun appPacing(random: kotlin.random.Random = kotlin.random.Random.Default): AppPacing =
        if (allFast) AppPacing.Off else AppPacing.human(random)

    /**
     * 同一网站", "App 里连着Send", "Submit之间的Interval:只在User选了比「Fast」慢的档位的地方隔开;
     * 「Fast」的地方两次之间不另等(只等屏幕稳Down来)。网站None按Apply覆盖,Follow global档位。
     */
    fun outwardPacing(random: kotlin.random.Random = kotlin.random.Random.Default): OutwardPacing =
        if (allFast) OutwardPacing.Off else OutwardPacing.human(random, pacedAt = { of(it) != OperatingPace.FAST })
}
