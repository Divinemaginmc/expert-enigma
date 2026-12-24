package com.wangzan101.vexia_zovex.core.screen.uistate

import com.wangzan101.vexia_zovex.core.prompt.Feedback

/**
 * 往树里看不到的Input框里Type(App 自己画界面,树里NoneInput框,但它可能拿着焦点):
 * 字经ClipboardPaste进去,读不回框里的字,只能比Type前后屏Up读到的Text(OCR)。
 * 不要求弹着Input法:Select all", "Paste键发到这块屏拿着焦点的窗口,拿着焦点的框不经Input法也会Paste。
 */
object UnseenField {
    private const val NO_FOCUS = "no_focus"
    /** 往一点UpType,Paste后前后一点没变:那一点Up不是能Type的框。 */
    const val POINT_NOT_TYPED = "point_not_typed"

    /**
     * Paste之后报什么。[keyboardUp]:Paste前这块屏Up弹着Input法(焦点确实在某个框Up)。
     * 没弹Input法", "前后屏Up的字一点没变(MISMATCH):多半焦点不在框Up,报 no_focus,请Model先点框,不再盲目重粘;
     * 弹着Input法时照旧交出核对结果(没打进去由InputTools报)。
     * [atPoint]:先点了Model给的一点再Paste的;前后一点没变就是那一点没接住字(不论弹没弹Input法),报 [POINT_NOT_TYPED],请Model重New找框,不AutomaticRetry。
     */
    fun typed(
        text: String, before: List<VisibleTextLine>?, after: List<VisibleTextLine>?, changed: Boolean, keyboardUp: Boolean, atPoint: Boolean = false,
    ): ActionResult {
        val v = verify(text, before, after, changed)
        if (v == Verification.MISMATCH && atPoint) return ActionResult.Failed(POINT_NOT_TYPED, Feedback["type.point_not_typed"])
        if (v == Verification.MISMATCH && !keyboardUp) return ActionResult.Failed(NO_FOCUS, Feedback["type.unseen_not_focused"])
        return ActionResult.Ok(changed = changed, verification = v, hint = Feedback["type.unseen_pasted"])
    }

    /** Select all加Delete键之后报什么:没弹Input法", "界面一点没变时同 [typed],请Model先点框;其余照原样交出,附UpClear的How-tos。[atPoint] 同 [typed]。 */
    fun cleared(r: ActionResult, keyboardUp: Boolean, atPoint: Boolean = false): ActionResult = when {
        r !is ActionResult.Ok -> r
        r.changed == false && atPoint -> ActionResult.Failed(POINT_NOT_TYPED, Feedback["clear.point_not_cleared"])
        r.changed == false && !keyboardUp -> ActionResult.Failed(NO_FOCUS, Feedback["clear.unseen_not_focused"])
        else -> r.copy(hint = Feedback["clear.unseen_cleared"])
    }

    /** 点那一点就Use到了 [pkg](点到了链接", "按钮):没Type,请Model回去重New找框。 */
    fun tapSwitched(pkg: String): ActionResult = ActionResult.Failed(POINT_NOT_TYPED, Feedback.format("type.point_switched", "pkg" to pkg))

    /** 要核对的字(去掉空白和标点后)超过这么长时,只看开头和结尾各 [PROBE] 个字:长句子 OCR 常认错Medium间几个字。 */
    private const val LONG = 16
    private const val PROBE = 6

    /**
     * 核对结果:Type后屏Up这段字比Type前多出现了一次为 [Verification.MATCH];前后都读到了字", "字一样", "界面和画面也没动为 MISMATCH(没打进去);
     * 其余(哪一次没读到字", "变了但找不到这段字)为 UNKNOWN,不猜。[changed]:Type前后界面or画面Changed a little。
     */
    fun verify(typed: String, before: List<VisibleTextLine>?, after: List<VisibleTextLine>?, changed: Boolean): Verification {
        val want = key(typed)
        if (after != null && before != null && want.isNotEmpty()) {
            val probes = if (want.length <= LONG) listOf(want) else listOf(want.take(PROBE), want.takeLast(PROBE))
            val a = joined(after); val b = joined(before)
            if (probes.all { count(a, it) > count(b, it) }) return Verification.MATCH
        }
        if (!changed && after != null && before != null && joined(after) == joined(before)) return Verification.MISMATCH
        return Verification.UNKNOWN
    }

    /** 去掉Medium心落在 [box](0–999 的 [l,t,r,b],如Input法窗口)里的行:键盘Up的字和候选词不算框里的字。 */
    fun outside(lines: List<VisibleTextLine>, box: List<Int>?): List<VisibleTextLine> {
        if (box == null || box.size != 4) return lines
        return lines.filterNot { l ->
            l.bounds.size == 4 && (l.bounds[0] + l.bounds[2]) / 2 in box[0]..box[2] && (l.bounds[1] + l.bounds[3]) / 2 in box[1]..box[3]
        }
    }

    /** 从Up到Down", "从Left到Right接起来;OCR 会把一句话拆成几行,也会认错标点和空格,只比字母", "数字和汉字。 */
    private fun joined(lines: List<VisibleTextLine>): String =
        lines.sortedWith(compareBy({ it.bounds.getOrElse(1) { 0 } }, { it.bounds.getOrElse(0) { 0 } })).joinToString(" ") { key(it.text) }

    private fun key(s: String) = s.lowercase().filter(Char::isLetterOrDigit)

    private fun count(hay: String, needle: String): Int {
        var n = 0; var i = hay.indexOf(needle)
        while (i >= 0) { n++; i = hay.indexOf(needle, i + needle.length) }
        return n
    }
}
