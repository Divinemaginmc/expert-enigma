package com.wangzan101.vexia_zovex.cap.phone.a11y

/** 前台Use成了别的Package,算不算「被切走」。 */
internal object AppSwitch {
    /** [byTarget]:New前台在目标 App 自己的任务里,是它Open的(如Share到另一个 App),措辞Up不当成打断。 */
    data class Switch(val packageName: String, val byTarget: Boolean)

    /**
     * 不算被切走:系统的Choose器", "Files/PhotoChoose器", "Permissions框([partOfTask]),以及目标 App 在自己的任务里
     * Open的系统Settings页面([settingsPage],如由系统Settings提供的城市Choose页)。目标任务里的Other App
     * (Package括预装的Browser", "Apply商店)仍报,但标 byTarget。
     * [sameTask] 只在Package名不同", "又不是Choose器时才查。
     * Package名相同时只看 [otherCopy]:同一个 App 装了两份(分身", "工作资料),最Up面Use成了不是目标的那一份,也算被切走。
     */
    fun switchedTo(
        target: String?,
        current: String?,
        sameTask: () -> Boolean,
        partOfTask: Set<String>,
        settingsPage: (String) -> Boolean,
        otherCopy: () -> Boolean = { false },
    ): Switch? {
        if (target != null && current == target) return if (otherCopy()) Switch(current, byTarget = false) else null
        if (target == null || current == null || current in partOfTask) return null
        if (!sameTask()) return Switch(current, byTarget = false)
        return if (settingsPage(current)) null else Switch(current, byTarget = true)
    }
}
