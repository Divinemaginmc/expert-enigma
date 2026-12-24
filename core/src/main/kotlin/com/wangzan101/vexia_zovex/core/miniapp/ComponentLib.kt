package com.wangzan101.vexia_zovex.core.miniapp

/**
 * 随 APK 带的Mini apps组件库（设计稿 §8.2）的契约：Versions号对应 `https://lib.vexia_zovex.local/<Versions>/` Down的 vexia_zovex-ui.js", "vexia_zovex-ui.css，
 * [TAGS] 是这一版定义的AllCustom元素。Mini apps界面只该用这些标签；Built inSkills miniapp-authoring 的例子按它检查。
 */
object ComponentLib {
    const val VERSION = 1

    val TAGS: Set<String> = setOf(
        "vexia_zovex-list",
        "vexia_zovex-form",
        "vexia_zovex-stat",
        "vexia_zovex-chart",
        "vexia_zovex-checklist",
        "vexia_zovex-calendar",
        "vexia_zovex-empty",
        "vexia_zovex-ask",
        "vexia_zovex-run",
        "vexia_zovex-source-badge",
    )
}
